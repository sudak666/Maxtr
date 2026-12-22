/**
 * Scheduled push-notification sweep for Rytm.
 *
 * The client already does the same three checks (daily reminder, budget
 * exceeded, upcoming recurring payment) locally via local Notifications,
 * but those only fire while the app is open in a browser tab. This
 * function re-runs the same logic server-side on a schedule and sends a
 * real FCM push, so reminders arrive even with the app fully closed.
 *
 * Dedup state (what's already been sent) is stored on each user's
 * push_tokens/{uid} doc, separate from the client's own localStorage
 * dedup keys used for the in-app local notifications.
 *
 * The actual per-user/per-profile sweep logic lives in lib/sweep.js, split
 * out (same reasoning as lib/pure.js) so it's callable from a test with a
 * fake db/sendPush and no real Firestore/FCM credentials — this file just
 * wires up the real Firestore/Messaging clients and the scheduled trigger.
 *
 * Deploy with: firebase deploy --only functions
 * (requires the project to be on the Blaze plan and firebase-tools logged
 * in with access to the project — see ../SETUP.md).
 *
 * Redeployed 2026-07-11 with no logic change, specifically to force
 * firebase-tools past its "no changes detected" skip and re-run the Cloud
 * Scheduler trigger reconciliation step: a direct API check that day found
 * zero Cloud Scheduler jobs in us-central1 for this project, meaning this
 * function's hourly trigger had likely never been (re)created since the
 * claude-deploy@ service account lost (and only that day regained)
 * roles/cloudscheduler.admin — see docs/changelog/2026-07.md for the full
 * incident. The function itself was ACTIVE and serving the whole time;
 * only the thing that's supposed to call it hourly was missing.
 */
const { onSchedule } = require('firebase-functions/v2/scheduler');
const { onRequest, onCall, HttpsError } = require('firebase-functions/v2/https');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, Timestamp } = require('firebase-admin/firestore');
const { getMessaging } = require('firebase-admin/messaging');
const { getAuth } = require('firebase-admin/auth');
const logger = require('firebase-functions/logger');
const { mapWithConcurrency } = require('./lib/pure');
const { sweepToken } = require('./lib/sweep');
const backup = require('./lib/backup');
const { deleteAccountData } = require('./lib/account');
const premium = require('./lib/premium');
const insights = require('./lib/insights');
const scheduleFeed = require('./lib/schedule-feed');
const { defineSecret } = require('firebase-functions/params');

initializeApp();
const db = getFirestore();
const messaging = getMessaging();

// registration-token-not-registered means the token is permanently dead
// (app uninstalled, browser data cleared, push permission revoked) — FCM
// itself will never accept it again, so the caller should stop retrying it
// and delete the push_tokens doc rather than re-attempting (and re-logging
// the same failure) every hour indefinitely.
const TOKEN_INVALID_CODES = new Set([
  'messaging/registration-token-not-registered',
  'messaging/invalid-registration-token',
]);
// Per-notification-type themed icon, shown in the notification tray
// instead of the one fixed icon-192.png every push used before. Same-origin
// root-relative paths (see sw.js's STATIC_ASSETS for why these are
// precached alongside every other same-origin asset) — resolved by the
// service worker against its own scope when it calls showNotification(),
// see sw.js's onBackgroundMessage handler for the display side of this.
/** @param {unknown} err */
function errMessage(err) { return err instanceof Error ? err.message : String(err); }

/** @type {Record<string, string>} */
const NOTIF_ICONS = {
  daily: '/notif-icon-daily.png',
  budget: '/notif-icon-budget.png',
  recurring: '/notif-icon-recurring.png',
  debt: '/notif-icon-debt.png',
  weekly: '/notif-icon-daily.png',
};
/**
 * @param {string} token @param {string} title @param {string} body
 * @param {'daily'|'budget'|'recurring'|'debt'|'weekly'} type
 * @returns {Promise<{ok: boolean, invalid: boolean}>}
 */
async function sendPush(token, title, body, type) {
  try {
    const icon = NOTIF_ICONS[type] || '/icon-192.png';
    await messaging.send({ token, notification: { title, body }, webpush: { fcmOptions: { link: '/' }, notification: { icon } } });
    return { ok: true, invalid: false };
  } catch (e) {
    const err = /** @type {{code?: string, message?: string}} */ (e);
    logger.warn('push send failed', { code: err.code, message: err.message });
    return { ok: false, invalid: TOKEN_INVALID_CODES.has(err.code || '') };
  }
}

// Capped rather than unbounded: an uncapped Promise.allSettled over every
// push_tokens doc fires every user's Firestore reads + FCM send at once,
// which is fine at a handful of users but an uncontrolled burst against
// Firestore/FCM once the account count grows.
const SWEEP_CONCURRENCY = 25;

exports.notificationSweep = onSchedule({ schedule: 'every 60 minutes', timeoutSeconds: 540 }, async () => {
  const tokensSnap = await db.collection('push_tokens').get();
  if (tokensSnap.empty) return;

  const now = new Date();
  // Shuffled: if a run ever hits its timeout, the same accounts at the end of
  // the list aren't the ones skipped every hour.
  const docs = [...tokensSnap.docs].sort(() => Math.random() - 0.5);
  const results = await mapWithConcurrency(docs, SWEEP_CONCURRENCY, (tokenDoc) => sweepToken(db, sendPush, tokenDoc, now, (msg, meta) => logger.info(msg, meta)));
  results.forEach((r, i) => {
    if (r.status === 'rejected') {
      logger.error('sweepToken failed', { uid: docs[i].id, error: r.reason?.message || String(r.reason) });
    }
  });
});

// Server-side proxy for PrivatBank's cash-exchange-rate API.
//
// The client used to call api.privatbank.ua directly, which always failed —
// that host never sends CORS headers for our origin. A public CORS-relay
// (api.allorigins.win) was tried as a fallback, but turned out unreliable
// for this specific endpoint too (observed intermittent 500s from the
// relay itself, likely PrivatBank rate-limiting/blocking the relay's IP —
// see CLAUDE.md). Proxying through our own Cloud Function avoids CORS
// entirely (this is a server-to-server fetch, not a browser one) and is
// under our own control instead of a third party's.
//
// Exposed to the client via a Hosting rewrite (see firebase.json:
// "/api/privat-rates" -> this function) so the browser sees it as a
// same-origin request — no CORS headers needed on the response at all.
const PRIVAT_RATES_URL = 'https://api.privatbank.ua/p24api/pubinfo?json&exchange&coursid=5';

// Fixed upstream URL, no client input, so not an open proxy; maxInstances only
// caps what a flood of anonymous calls could cost.
exports.privatRates = onRequest({ cors: true, maxInstances: 2 }, async (req, res) => {
  try {
    const upstream = await fetch(PRIVAT_RATES_URL, { signal: AbortSignal.timeout(5000) });
    if (!upstream.ok) {
      res.status(502).json({ error: `PrivatBank HTTP ${upstream.status}` });
      return;
    }
    const data = await upstream.json();
    res.set('Cache-Control', 'public, max-age=300');
    res.status(200).json(data);
  } catch (err) {
    logger.warn('privatRates proxy failed', { message: errMessage(err) });
    res.status(502).json({ error: 'PrivatBank fetch failed' });
  }
});


// ── Cloud backups (see lib/backup.js and CLAUDE.md "Cloud backups") ──
// Daily snapshot of every account's own profiles. users/{uid} parent docs
// don't exist (only subcollections do), so listDocuments() — which also
// returns "missing" parents — is the way to enumerate accounts.
const BACKUP_CONCURRENCY = 10;
exports.dailyBackup = onSchedule({ schedule: 'every day 03:30', timeZone: 'Europe/Kyiv', timeoutSeconds: 540, memory: '512MiB' }, async () => {
  const refs = await db.collection('users').listDocuments();
  const now = Date.now();
  const results = await mapWithConcurrency(refs, BACKUP_CONCURRENCY, (ref) => backup.backupAccount(db, ref.id, now));
  let failed = 0;
  results.forEach((r, i) => {
    if (r.status === 'rejected') {
      failed++;
      logger.error('backupAccount failed', { uid: refs[i].id, error: r.reason?.message || String(r.reason) });
    }
  });
  logger.info('dailyBackup done', { accounts: refs.length, failed });
});

// Client entry point (Android via the Functions SDK, PWA via fetch to the
// /api/backups Hosting rewrite — same callable protocol). Only ever acts
// on the caller's own tree, so shared-profile members can't touch the
// owner's backups by construction.
const CLIENT_REASONS = new Set(['manual', 'pre_reset', 'pre_import']);
const MIN_BACKUP_INTERVAL_MS = 20 * 1000;
exports.backups = onCall({ timeoutSeconds: 300, memory: '512MiB', maxInstances: 5 }, async (req) => {
  const uid = req.auth?.uid;
  if (!uid) throw new HttpsError('unauthenticated', 'sign in required');
  const data = req.data || {};
  const now = Date.now();
  try {
    if (data.action === 'create') {
      const profileId = String(data.profileId || 'default');
      const reason = CLIENT_REASONS.has(data.reason) ? data.reason : 'manual';
      if (!(await backup.ownProfileIds(db, uid)).includes(profileId)) throw new HttpsError('permission-denied', 'not your profile');
      const existing = await backup.listBackups(db, uid);
      // Every reason, not only 'manual': each call reads the whole history,
      // and pre_reset/pre_import were unlimited. Clients treat the pre_*
      // ones as best-effort, and a backup under 20 s old already covers them.
      if (existing.some((e) => now - e.meta.createdAt < MIN_BACKUP_INTERVAL_MS)) {
        throw new HttpsError('resource-exhausted', 'too many backups');
      }
      return await backup.createBackup(db, uid, profileId, reason, now, existing);
    }
    if (data.action === 'restore') {
      return await backup.restoreBackup(db, uid, data.backupId, now, (ms) => Timestamp.fromMillis(ms));
    }
    throw new HttpsError('invalid-argument', 'unknown action');
  } catch (err) {
    if (err instanceof HttpsError) throw err;
    if (err instanceof backup.BackupError) throw new HttpsError(/** @type {any} */ (err.code), err.message);
    logger.error('backups callable failed', { uid, action: data.action, error: errMessage(err) });
    throw new HttpsError('internal', 'backup failed');
  }
});

// Account deletion (Android via the Functions SDK, PWA via the /api/account
// rewrite). Data first, then the Auth user — both server-side, so neither a
// stale client session (requires-recent-login) nor a big history can leave
// the account half-deleted. See lib/account.js.
const RECENT_LOGIN_SECONDS = 5 * 60;
exports.account = onCall({ timeoutSeconds: 300, memory: '512MiB' }, async (req) => {
  const uid = req.auth?.uid;
  if (!uid) throw new HttpsError('unauthenticated', 'sign in required');
  if ((req.data || {}).action !== 'delete') throw new HttpsError('invalid-argument', 'unknown action');
  // Irreversible (backups go too), so the caller must have signed in again
  // within the last 5 minutes: a stolen session or an unlocked phone is not
  // enough. Clients re-authenticate and force-refresh the ID token first.
  const authTime = Number(req.auth?.token?.auth_time) || 0;
  if (Date.now() / 1000 - authTime > RECENT_LOGIN_SECONDS) throw new HttpsError('failed-precondition', 'recent-login-required');
  try {
    const { keepAuth } = await deleteAccountData(db, uid);
    // The sign-in is shared with other apps of this project; keep it while
    // one of them still holds data for this uid.
    if (!keepAuth) await getAuth().deleteUser(uid);
    logger.info('account deleted', { uid, keepAuth });
    return { ok: true };
  } catch (err) {
    logger.error('account delete failed', { uid, error: errMessage(err) });
    throw new HttpsError('internal', 'delete failed');
  }
});

// Premium (Android): {action:'verify', purchaseToken} checks a Play purchase
// with Google and stores it; {action:'status'} only answers. E-mails in the
// PREMIUM_GRANT_EMAILS secret (comma-separated; the repo is public) get
// Premium without buying — the owner's own accounts.
const PREMIUM_GRANT_EMAILS = defineSecret('PREMIUM_GRANT_EMAILS');
exports.premium = onCall({ secrets: [PREMIUM_GRANT_EMAILS], maxInstances: 5 }, async (req) => {
  const uid = req.auth?.uid;
  if (!uid) throw new HttpsError('unauthenticated', 'sign in required');
  const data = req.data || {};
  const now = Date.now();
  const email = req.auth?.token?.email_verified ? req.auth.token.email : undefined;
  const grants = String(PREMIUM_GRANT_EMAILS.value() || '').split(',').map((e) => e.trim().toLowerCase()).filter(Boolean);
  try {
    if (data.action === 'verify') {
      await premium.verifyPurchase(db, uid, data.purchaseToken, premium.fetchSubscriptionFromPlay, now);
    } else if (data.action !== 'status') {
      throw new HttpsError('invalid-argument', 'unknown action');
    }
    const doc = (await db.doc(`entitlements/${uid}`).get()).data();
    return premium.entitlementFor(doc, email, grants, now);
  } catch (err) {
    if (err instanceof HttpsError) throw err;
    if (err instanceof premium.PremiumError) throw new HttpsError(/** @type {any} */ (err.code), err.message);
    logger.error('premium callable failed', { uid, action: data.action, error: errMessage(err) });
    throw new HttpsError('internal', 'premium check failed');
  }
});

// AI month summary (Android): per-category totals in, 3–4 sentences out.
// Gemini runs on Vertex AI under the function's own service account, so no
// API key exists anywhere. See lib/insights.js for the limit and the cache.
exports.insights = onCall({ timeoutSeconds: 60, maxInstances: 5 }, async (req) => {
  const uid = req.auth?.uid;
  if (!uid) throw new HttpsError('unauthenticated', 'sign in required');
  try {
    const answer = await insights.monthInsight(db, uid, insights.parseInput(req.data), insights.generateWithGemini, Date.now());
    logger.info('insight answered', { uid, model: insights.currentModel(), cached: answer.cached, remaining: answer.remaining });
    return answer;
  } catch (err) {
    if (err instanceof insights.InsightsError) throw new HttpsError(/** @type {any} */ (err.code), err.message);
    logger.error('insights callable failed', { uid, model: insights.currentModel(), error: errMessage(err) });
    throw new HttpsError('unavailable', 'insight failed');
  }
});

// Shift schedule as a calendar feed behind a secret link (Hosting /cal/<token>.ics).
// Calendar apps poll it every few hours; shift names only, no amounts.
exports.scheduleFeed = onRequest({ maxInstances: 3 }, async (req, res) => {
  const m = /^\/cal\/([A-Za-z0-9]+)(?:\.ics)?$/.exec(req.path);
  try {
    const { status, body } = m ? await scheduleFeed.serveFeed(db, m[1], new Date()) : { status: 404, body: 'Not found' };
    if (status === 200) {
      res.set('Content-Type', 'text/calendar; charset=utf-8');
      res.set('Cache-Control', 'private, max-age=900');
    } else res.set('Content-Type', 'text/plain; charset=utf-8');
    res.status(status).send(body);
  } catch (err) {
    logger.error('scheduleFeed failed', { error: errMessage(err) });
    res.status(500).send('Error');
  }
});

// The 1st-gen auth.user().onDelete safety net (deleteBackupsOnAccountDelete)
// was removed 2026-11-15: 1st gen can't run on Node 24 (nodejs22 is
// decommissioned 2027-10-31) and 2nd gen has no auth-delete trigger. Both
// clients delete accounts through the `account` callable, which removes
// users/{uid} recursively, backups included. Only an account deleted by hand
// in the Firebase Console now leaves its backups behind.
