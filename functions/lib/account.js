// @ts-check
'use strict';

/**
 * Deletes everything this app stores for one account, server-side.
 *
 * Clients used to do this themselves, and missed most of it: only the
 * default profile's three docs (other profiles, profiles_meta, push token,
 * error log, invites stayed), all transactions in ONE batch (Firestore caps a
 * batch at 500 writes, so a bigger history made deletion impossible), and
 * the data went BEFORE the Auth account, so a failed re-login left an
 * account with its data already gone.
 *
 * The Firebase project is shared with DoRytm (users/{uid}/habits|tasks)
 * under the same sign-in. Their data is never touched; when it exists, `keepAuth` tells the
 * caller to leave the shared Auth user in place too.
 *
 * @param {any} db firebase-admin Firestore
 * @param {string} uid
 * @returns {Promise<{keepAuth: boolean}>}
 */
async function deleteAccountData(db, uid) {
  // Shared profiles this account joined: take it off the owners' member
  // lists so the owner no longer sees a ghost member.
  const meta = await db.doc(`users/${uid}/max_tracker/profiles_meta`).get();
  const list = (meta.exists && Array.isArray(meta.get('list'))) ? meta.get('list') : [];
  for (const p of list) {
    if (!p || p.kind !== 'shared' || typeof p.ownerUid !== 'string' || typeof p.id !== 'string') continue;
    // The default profile's docs have no suffix.
    const ref = db.doc(`users/${p.ownerUid}/max_tracker/${p.id === 'default' ? 'shared_members' : `shared_members@${p.id}`}`);
    const snap = await ref.get();
    if (!snap.exists) continue;
    // profiles_meta is client-written: only touch an owner's doc this
    // account really is a member of.
    const current = snap.get('members');
    if (!Array.isArray(current) || !current.includes(uid)) continue;
    const members = current.filter((/** @type {string} */ m) => m !== uid);
    const roles = { ...(snap.get('roles') || {}) };
    delete roles[uid];
    // update(), not set(merge): merge deep-merges the roles map, so the
    // removed key would survive in Firestore.
    await ref.update({ members, roles, updatedAt: Date.now() });
  }

  const otherApps = await Promise.all([
    db.collection(`users/${uid}/habits`).limit(1).get().then((/** @type {any} */ s) => !s.empty),
    db.collection(`users/${uid}/tasks`).limit(1).get().then((/** @type {any} */ s) => !s.empty),
  ]);
  const keepAuth = otherApps.some(Boolean);

  // Every profile, every subcollection (transactions, backups + chunks).
  if (keepAuth) {
    await db.recursiveDelete(db.collection(`users/${uid}/max_tracker`));
    await db.recursiveDelete(db.collection(`users/${uid}/backups`));
  } else {
    await db.recursiveDelete(db.doc(`users/${uid}`));
  }

  const invites = await db.collection('profile_invites').where('ownerUid', '==', uid).get();
  // Schedule links would keep serving an empty calendar.
  const feeds = await db.collection('schedule_feeds').where('uid', '==', uid).get();
  await Promise.all([
    ...invites.docs.map((/** @type {any} */ d) => d.ref.delete()),
    ...feeds.docs.map((/** @type {any} */ d) => d.ref.delete()),
    db.doc(`push_tokens/${uid}`).delete(),
    db.doc(`entitlements/${uid}`).delete(),
    db.doc(`error_reports/${uid}`).delete(),
    // Cached AI month summaries carry the user's amounts and category names.
    db.doc(`ai_usage/${uid}`).delete(),
  ]);
  return { keepAuth };
}

module.exports = { deleteAccountData };
