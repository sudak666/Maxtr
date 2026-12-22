// @ts-check
// Core notificationSweep logic, split out of index.js so it's unit-testable
// without firebase-admin/firebase-functions credentials or even a
// `node_modules` install — same "zero required install" property as
// pure.js (see that file's header) — but these two need `db`/`sendPushFn`
// passed in explicitly (rather than pure) since they do real Firestore
// reads/writes and FCM sends; index.js supplies the real Firestore/FCM
// clients and its own `firebase-functions/logger`, a test supplies fakes
// and a plain no-op/console logger.
//
// Fourth file opted into TypeScript's checkJs, after js/tx-validation.js,
// functions/lib/pure.js — see CLAUDE.md's
// TypeScript adoption section, which explicitly flagged this one as a
// bigger step than the first three: it's coupled to firebase-admin's
// Firestore snapshot/doc types and the finance/debt docs' own shape.
// Resolved that by NOT importing firebase-admin's real types at all (this
// repo's CI never runs `npm install` inside functions/, so those types
// aren't reliably resolvable there) — `db`/`sendPushFn` and every Firestore
// snapshot are instead described by small structural typedefs below that
// only capture the handful of members this file actually reads
// (`.exists`, `.data()`, `.id`, `.docs`, `.empty`, `.ref.delete()`/`.set()`),
// which is exactly the shape the fakes in tests/functions-sweep.mjs already
// implement. `db` itself stays loosely typed (see its own comment below) —
// faithfully typing Firestore's real chained builder API isn't worth it
// for a function that only ever calls `.doc(path).get()`/`.collection(path).get()`.

/** @typedef {{enabled?: boolean, timeZone?: string, time?: string, budgetAlerts?: boolean, recurringAlerts?: boolean, debtAlerts?: boolean, weeklySummary?: boolean}} NotifSettings */
/** @typedef {{inStats?: boolean, id: string, currency?: string}} WalletLike */
/** @typedef {{subcategory?: string, wallet?: string, type?: string, category?: string, date?: string, amount?: number, currency?: string, by?: string, byName?: string}} TransactionLike */
/** @typedef {{id: string, active?: boolean, nextDate?: string, amount?: number, wallet?: string, category?: string, type?: string, frequency?: string}} RecurringLike */
/** @typedef {{id: string, dueDate?: string, dueMonthly?: boolean, name?: string, direction?: string, startAmount?: number, entries?: {id?: number|string, balance?: number}[]}} DebtLike */
/** @typedef {{notifSettings?: NotifSettings, data?: TransactionLike[], wallets?: WalletLike[], budgets?: Record<string, number>, categories?: {expense?: string[], income?: string[]}, recurring?: RecurringLike[], currencyRates?: Record<string, number>}} FinanceDocData */
/** @typedef {{debts?: DebtLike[] | Record<string, DebtLike & {entries?: Record<string, {id?: number|string, balance?: number}>}>, data?: {debts?: DebtLike[]}}} DebtDocData */
/** @typedef {{id: string, name?: string, kind?: string, ownerUid?: string}} ProfileEntry */

// Profile ids and uids that may be put into a document path.
const SAFE_ID = /^[A-Za-z0-9_-]{1,128}$/;
/** @typedef {{sentDaily?: string, sentBudget?: Record<string, boolean>, sentRecurring?: Record<string, boolean>, sentDebt?: Record<string, boolean>, sentWeekly?: string}} ProfileState */

/** @typedef {{exists: boolean, data: () => FinanceDocData}} FinanceDocSnap */
/** @typedef {{exists: boolean, data: () => DebtDocData}} DebtDocSnap */
/** @typedef {{empty: boolean, docs: {data: () => TransactionLike}[]}} TransactionsQuerySnap */
/** @typedef {{list?: ProfileEntry[]}} ProfilesMetaData */
/** @typedef {{exists: boolean, data: () => ProfilesMetaData}} ProfilesMetaSnap */

/** @typedef {{ok: boolean, invalid?: boolean}} PushResult */
/** @typedef {(token: string, title: string, body: string, type: 'daily'|'budget'|'recurring'|'debt'|'weekly') => Promise<PushResult>} SendPushFn */

/** @typedef {{token?: string|null, tokens?: Record<string, {token?: string, updatedAt?: number}>, sentDaily?: string, sentBudget?: Record<string, boolean>, sentRecurring?: Record<string, boolean>, profileState?: Record<string, ProfileState>}} TokenDocData */
/**
 * @typedef {Object} TokenDocSnap
 * @property {string} id
 * @property {() => TokenDocData} data
 * @property {{delete: () => Promise<any>, set: (data: any, opts?: any) => Promise<any>, update: (data: any) => Promise<any>}} ref
 */

const { toBase, zonedDateParts, todayStr, financialMonth, isOverBudget } = require('./pure');

const DCOL = 'max_tracker';

// Financial doc name for a given profile id, mirroring the client's
// userDoc() in index.html: the default profile keeps the unsuffixed name,
// any other profile reads "finance@<profileId>".
/**
 * @param {string} [profileId]
 * @returns {string}
 */
function financeDocName(profileId) {
  return profileId && profileId !== 'default' ? `finance@${profileId}` : 'finance';
}

/**
 * The date a debt's reminder is about, as yyyy-MM-dd. A one-off due date is
 * itself; a monthly one (`dueMonthly`) repeats on the due date's day of month,
 * clamped to the month's last day, starting from the due date itself. Mirrors
 * Android's `Debt.nextDueDate()` and the PWA's `nextDebtDueDate()`.
 * @param {{dueDate?: string, dueMonthly?: boolean}} d
 * @param {string} today yyyy-MM-dd
 * @returns {string}
 */
function nextDebtDueDate(d, today) {
  const due = typeof d.dueDate === 'string' ? d.dueDate : '';
  if (!d.dueMonthly || !/^\d{4}-\d{2}-\d{2}$/.test(due) || due >= today) return due;
  const anchor = Number(due.slice(8, 10));
  let y = Number(today.slice(0, 4));
  let m = Number(today.slice(5, 7));
  for (let i = 0; i < 2; i++) {
    const last = new Date(Date.UTC(y, m, 0)).getUTCDate();
    const candidate = `${y}-${String(m).padStart(2, '0')}-${String(Math.min(anchor, last)).padStart(2, '0')}`;
    if (candidate >= today) return candidate;
    m += 1; if (m > 12) { m = 1; y += 1; }
  }
  return due;
}

/**
 * Loans from a debt doc. Clients store them as `debts` keyed by id with
 * payments keyed by id; older docs as the `data.debts` array. (This read
 * only a top-level `debts` array, which no client ever wrote, so debt
 * reminders never fired.)
 * @param {DebtDocData | null | undefined} raw
 * @returns {DebtLike[]}
 */
function readDebts(raw) {
  if (!raw) return [];
  const map = raw.debts;
  if (map && typeof map === 'object' && !Array.isArray(map)) {
    return Object.values(map).filter((d) => d && d.id != null).map((d) => ({
      ...d,
      entries: Array.isArray(d.entries) ? d.entries : Object.values(d.entries || {}),
    }));
  }
  if (Array.isArray(map)) return map;
  return Array.isArray(raw.data?.debts) ? raw.data.debts : [];
}

/**
 * True when nothing is left: the newest entry's balance (entries by id), or the
 * start amount with no entries, is zero. Same rule as Android's currentBalance().
 * @param {DebtLike} d
 * @returns {boolean}
 */
function debtSettled(d) {
  const entries = Array.isArray(d.entries) ? [...d.entries].sort((a, b) => Number(a.id) - Number(b.id)) : [];
  const last = entries.length ? entries[entries.length - 1].balance : d.startAmount;
  return typeof last === 'number' && Math.abs(last) < 0.005;
}

// Same suffixing convention, for the separate "debt" doc (debts/dueDate
// don't live in the finance doc — see CLAUDE.md's Firestore data model).
/**
 * @param {string} [profileId]
 * @returns {string}
 */
function debtDocName(profileId) {
  return profileId && profileId !== 'default' ? `debt@${profileId}` : 'debt';
}

// Pure determination of whether a profile's daily "log something today"
// reminder should fire this run, with no send attempted — factored out so
// sweepToken's consolidation pre-pass (see that function's own comment for
// why it needs this) asks exactly the same question sweepProfile's own
// step 1 does below, rather than two copies of this logic silently
// drifting apart over time.
/**
 * @param {FinanceDocSnap} financeSnap
 * @param {TransactionsQuerySnap|null|undefined} transactionsSnap
 * @param {ProfileState} prevState
 * @param {Date} now
 * @returns {{needed: boolean, today: string|null}}
 */
function dailyReminderNeeded(financeSnap, transactionsSnap, prevState, now) {
  if (!financeSnap.exists) return { needed: false, today: null };
  const f = financeSnap.data();
  const notif = f.notifSettings || {};
  if (!notif.enabled) return { needed: false, today: null };
  const timeZone = notif.timeZone || 'UTC';
  const today = todayStr(now, timeZone);
  if (prevState.sentDaily === today) return { needed: false, today };
  const transactions = (transactionsSnap && !transactionsSnap.empty)
    ? transactionsSnap.docs.map((d) => d.data())
    : (Array.isArray(f.data) ? f.data : []);
  const localHour = zonedDateParts(now, timeZone).hour;
  // `h || 21` would be wrong here: a reminder time of exactly midnight
  // ("00:00") parses to h=0, and 0 is falsy in JS, so `h || 21` would
  // silently treat a midnight reminder as 21:00 instead. Number.isFinite
  // respects an explicit 0 while still falling back to 21 for a genuinely
  // missing/malformed hour.
  const [hRaw] = String(notif.time || '21:00').split(':').map(Number);
  const h = Number.isFinite(hRaw) ? hRaw : 21;
  const hasTodayTx = transactions.some((t) => t.date === today);
  return { needed: !hasTodayTx && localHour >= h, today };
}

const WEEKLY_SUMMARY_HOUR = 19;

/**
 * Sunday family summary for a shared profile: the last 7 days' spending per
 * person who added entries (the `by`/`byName` fields — transfers excluded) and,
 * like the Android settle-up card, who pays whom so it ends up equal.
 * Null unless at least two people added an expense or income this week.
 * @param {TransactionLike[]} transactions @param {string} today "YYYY-MM-DD" in the profile's zone
 * @param {Record<string, number>} rates
 * @returns {string|null}
 */
function weeklySummaryBody(transactions, today, rates) {
  const end = Date.UTC(+today.slice(0, 4), +today.slice(5, 7) - 1, +today.slice(8, 10));
  const from = new Date(end - 6 * 86400000).toISOString().slice(0, 10);
  /** @type {Map<string, {name: string, expense: number}>} */
  const people = new Map();
  for (const t of transactions) {
    if (!t || !t.by || t.type === 'transfer' || !t.date || t.date < from || t.date > today) continue;
    const p = people.get(t.by) || { name: t.byName || '?', expense: 0 };
    if (!p.name || p.name === '?') p.name = t.byName || '?';
    if (t.type === 'expense') p.expense += toBase(t.amount || 0, t.currency || 'UAH', rates);
    people.set(t.by, p);
  }
  if (people.size < 2) return null;
  const list = [...people.values()];
  const fmt = (/** @type {number} */ v) => `${Math.round(v).toLocaleString('uk-UA')} ₴`;
  const parts = list.map((p) => `${p.name} ${fmt(p.expense)}`).join(', ');
  // Equal split, greedy largest debtor → largest creditor (settleEqually on Android).
  const share = list.reduce((s, p) => s + p.expense, 0) / list.length;
  const debtors = list.map((p) => ({ n: p.name, v: share - p.expense })).filter((x) => x.v >= 1).sort((a, b) => b.v - a.v);
  const creditors = list.map((p) => ({ n: p.name, v: p.expense - share })).filter((x) => x.v >= 1).sort((a, b) => b.v - a.v);
  const settle = [];
  while (debtors.length && creditors.length) {
    const d = debtors[0]; const c = creditors[0];
    const pay = Math.min(d.v, c.v);
    if (pay >= 1) settle.push(`${d.n} → ${c.n} ${fmt(pay)}`);
    d.v -= pay; c.v -= pay;
    if (d.v < 1) debtors.shift();
    if (c.v < 1) creditors.shift();
  }
  return `Витрати за тиждень: ${parts}.` + (settle.length ? ` Щоб порівну: ${settle.join(', ')}.` : '');
}

// Runs one profile's four checks (daily reminder, budget exceeded, upcoming
// recurring payment, upcoming debt due date) against its own dedup state,
// and returns the updated per-profile state to merge back onto the token
// doc. `financeSnap`/`debtSnap` are optional: sweepToken() already has the
// default profile's snapshots on hand from its own upfront parallel fetch,
// so it passes those through here instead of this function re-fetching the
// same documents. `transactionsSnap` (also optional) is the finance doc's
// `transactions` subcollection QuerySnapshot — see
// MIGRATION_PLAN_transactions.md / CLAUDE.md's Firebase data model section.
// Falls back to the legacy finance.data array whenever transactionsSnap is
// missing/empty, so a caller (or an existing test) that doesn't pass one
// still works exactly as before against pre-migration data.
// `skipDaily` (default false): set by sweepToken when it has already
// covered this profile's daily reminder in one consolidated push alongside
// other profiles on the same device/token (see sweepToken's own comment) —
// every other caller (including every existing direct sweepProfile() call
// in this file's tests) omits it and gets the original single-profile
// behavior unchanged.
// `dataOwnerUid` (default uid): the uid whose max_tracker tree actually
// holds this profile's data — almost always the same as `uid` (the token
// holder's own profile), but for a *shared* profile someone else owns,
// it's that owner's uid instead (see CLAUDE.md's Shared profiles section —
// a member never has real data under their own uid for a profile someone
// else owns, only a {kind:'shared', ownerUid} reference in their own
// profiles_meta). `uid` itself keeps meaning "whose push_tokens doc/device
// this is" throughout — only the *data path* changes for a shared profile.
/**
 * @param {any} db Firestore-like `{doc(path): {get(): Promise}}` — see this file's header comment for why it isn't more strictly typed.
 * @param {SendPushFn} sendPushFn
 * @param {string} uid
 * @param {string} profileId
 * @param {string} token
 * @param {ProfileState} prevState
 * @param {Date} now
 * @param {FinanceDocSnap} [financeSnap]
 * @param {DebtDocSnap} [debtSnap]
 * @param {TransactionsQuerySnap} [transactionsSnap]
 * @param {boolean} [skipDaily]
 * @param {string} [dataOwnerUid]
 * @returns {Promise<{updates: Record<string, any>|null, tokenInvalid: boolean}|null>}
 */
async function sweepProfile(db, sendPushFn, uid, profileId, token, prevState, now, financeSnap, debtSnap, transactionsSnap, skipDaily = false, dataOwnerUid = uid) {
  const finance = financeSnap || await db.doc(`users/${dataOwnerUid}/${DCOL}/${financeDocName(profileId)}`).get();
  if (!finance.exists) return null;
  const f = finance.data();
  const notif = f.notifSettings || {};
  const transactions = (transactionsSnap && !transactionsSnap.empty)
    ? transactionsSnap.docs.map((d) => d.data())
    : (Array.isArray(f.data) ? f.data : []);
  const wallets = Array.isArray(f.wallets) ? f.wallets : [];
  const budgets = f.budgets || {};
  const offStats = new Set(wallets.filter((/** @type {WalletLike} */ w) => w.inStats === false).map((/** @type {WalletLike} */ w) => w.id));
  const categories = f.categories || {};
  const recurring = Array.isArray(f.recurring) ? f.recurring : [];
  const rates = f.currencyRates || {};
  const walletCurrency = (/** @type {string|undefined} */ id) => wallets.find((/** @type {WalletLike} */ w) => w.id === id)?.currency || 'UAH';
  const debt = debtSnap || await db.doc(`users/${dataOwnerUid}/${DCOL}/${debtDocName(profileId)}`).get();
  const debtData = debt.exists ? debt.data() : null;
  const debts = readDebts(debtData);

  // Each profile carries its own timeZone (captured client-side via
  // Intl.DateTimeFormat().resolvedOptions().timeZone whenever notification
  // settings are saved) — "tomorrow"/the current-month window need to be
  // computed in *that* zone, not the Cloud Function's own UTC clock (the
  // daily reminder's own "today"/reminder-hour math lives inside
  // dailyReminderNeeded() now, computed independently the same way).
  const timeZone = notif.timeZone || 'UTC';
  const tomorrow = todayStr(new Date(now.getTime() + 86400000), timeZone);
  const month = financialMonth(todayStr(now, timeZone), f.monthStartDay);

  const { sentBudget, sentRecurring, sentDebt } = prevState;
  const updates = {};
  // Once a send reports the token as permanently dead, stop attempting
  // further sends for the rest of this profile's checks (and the caller
  // stops for any remaining profiles too) — no point re-hitting FCM with a
  // token it's already told us it will never accept again.
  let tokenInvalid = false;

  // 1. Daily reminder — hasn't logged anything today, past their set time.
  // Skipped entirely when sweepToken already sent one consolidated push
  // covering this profile (see that function's own comment) — recomputing
  // dailyReminderNeeded() here anyway (rather than trusting the caller
  // blindly) means a stale/wrong skipDaily flag can never cause a send
  // this profile didn't actually need, only ever suppress one it did.
  if (!skipDaily) {
    const daily = dailyReminderNeeded(finance, transactionsSnap, prevState, now);
    if (daily.needed) {
      const res = await sendPushFn(token, 'Rytm', 'Не забудь записати сьогоднішні операції.', 'daily');
      if (res.ok) updates.sentDaily = daily.today;
      if (res.invalid) tokenInvalid = true;
    }
  }

  // 2. Budget exceeded — once per category per month.
  if (!tokenInvalid && notif.budgetAlerts) {
    const sent = { ...(sentBudget || {}) };
    let changed = false;
    for (const [cat, limit] of Object.entries(budgets)) {
      if (tokenInvalid) break;
      if (!(limit > 0) || !(categories.expense || []).includes(cat)) continue;
      const key = `${month.key}_${cat}`;
      if (sent[key]) continue;
      const spent = transactions.reduce((/** @type {number} */ s, /** @type {TransactionLike} */ t) => {
        if (t.type === 'expense' && t.category === cat && t.date && t.date.slice(0, 10) >= month.from && t.date.slice(0, 10) < month.until && !offStats.has(t.wallet)) {
          return s + toBase(t.amount || 0, t.currency || 'UAH', rates);
        }
        return s;
      }, 0);
      if (isOverBudget(spent, limit)) {
        const res = await sendPushFn(token, 'Бюджет перевищено', `Витрати за категорією "${cat}" перевищили місячний бюджет.`, 'budget');
        if (res.ok) { sent[key] = true; changed = true; }
        if (res.invalid) tokenInvalid = true;
      }
    }
    // Subcategory limits live in `budgets` as "Category › Subcategory".
    for (const [key, limit] of Object.entries(budgets)) {
      if (tokenInvalid) break;
      const at = key.indexOf(' › ');
      if (at < 0 || !(limit > 0)) continue;
      const cat = key.slice(0, at), sub = key.slice(at + 3);
      if (!(categories.expense || []).includes(cat)) continue;
      const sentKey = `${month.key}_${key}`;
      if (sent[sentKey]) continue;
      const spent = transactions.reduce((/** @type {number} */ s, /** @type {TransactionLike} */ t) => {
        const date = (t.date || '').slice(0, 10);
        return t.type === 'expense' && t.category === cat && t.subcategory === sub && date >= month.from && date < month.until && !offStats.has(t.wallet)
          ? s + toBase(t.amount || 0, t.currency || 'UAH', rates) : s;
      }, 0);
      if (isOverBudget(spent, limit)) {
        const res = await sendPushFn(token, 'Бюджет перевищено', `Витрати за "${cat}: ${sub}" перевищили ліміт.`, 'budget');
        if (res.ok) { sent[sentKey] = true; changed = true; }
        if (res.invalid) tokenInvalid = true;
      }
    }
    if (changed) updates.sentBudget = sent;
  }

  // 3. Upcoming recurring payment — one day ahead of auto-add.
  if (!tokenInvalid && notif.recurringAlerts) {
    const sent = { ...(sentRecurring || {}) };
    let changed = false;
    for (const r of recurring) {
      if (tokenInvalid) break;
      // A weekly or monthly income is expected, never added by itself (Android's ExpectedIncome).
      if (r.active === false || r.nextDate !== tomorrow || !r.amount || (r.type === 'income' && r.frequency !== 'daily')) continue;
      const key = `${r.id}_${tomorrow}`;
      if (sent[key]) continue;
      const amountStr = `${r.amount.toLocaleString('uk-UA')} ${walletCurrency(r.wallet)}`;
      const res = await sendPushFn(token, 'Наближається платіж', `Завтра автоматично додасться операція "${r.category || 'Інше'}" на ${amountStr}.`, 'recurring');
      if (res.ok) { sent[key] = true; changed = true; }
      if (res.invalid) tokenInvalid = true;
    }
    if (changed) updates.sentRecurring = sent;
  }

  // 4. Upcoming debt due date — one day ahead, same convention as recurring.
  if (!tokenInvalid && notif.debtAlerts) {
    const sent = { ...(sentDebt || {}) };
    let changed = false;
    for (const d of debts) {
      if (tokenInvalid) break;
      if (nextDebtDueDate(d, todayStr(now, timeZone)) !== tomorrow) continue;
      // A paid-off debt keeps its due date; reminding about it reads as a bug.
      if (debtSettled(d)) continue;
      const key = `${d.id}_${tomorrow}`;
      if (sent[key]) continue;
      const label = d.name || 'Розрахунок';
      const body = d.direction === 'owed' ? `Завтра вам мають повернути "${label}".` : `Завтра настає дата, до якої треба віддати "${label}".`;
      const res = await sendPushFn(token, 'Наближається термін боргу', body, 'debt');
      if (res.ok) { sent[key] = true; changed = true; }
      if (res.invalid) tokenInvalid = true;
    }
    if (changed) updates.sentDebt = sent;
  }

  // 5. Sunday family summary (shared profiles with 2+ people adding entries),
  // once per Sunday from WEEKLY_SUMMARY_HOUR local time.
  if (!tokenInvalid && notif.weeklySummary) {
    const today = todayStr(now, timeZone);
    const weekday = new Date(`${today}T00:00:00Z`).getUTCDay();
    if (weekday === 0 && prevState.sentWeekly !== today && zonedDateParts(now, timeZone).hour >= WEEKLY_SUMMARY_HOUR) {
      const body = weeklySummaryBody(transactions, today, rates);
      if (body) {
        const res = await sendPushFn(token, 'Тиждень родини', body, 'weekly');
        if (res.ok) updates.sentWeekly = today;
        if (res.invalid) tokenInvalid = true;
      }
    }
  }

  return { updates: Object.keys(updates).length ? updates : null, tokenInvalid };
}

// Runs hourly. notif.time is a plain "HH:MM" the client captured from the
// device's local clock; notif.timeZone (IANA zone name, e.g. "Europe/Kyiv")
// is captured alongside it whenever notification settings are saved, and
// sweepProfile() uses it to compute "today"/"tomorrow"/the current month and
// the reminder hour in the user's own local time instead of this function's
// UTC clock. Accounts whose settings predate the timeZone field fall back
// to UTC (best-effort, not to-the-minute precise) until they next touch
// their notification settings, at which point the client backfills it.
/**
 * Whether any check that reads transactions is on for this profile.
 * @param {FinanceDocSnap|null|undefined} financeSnap
 * @returns {boolean}
 */
function needsTransactions(financeSnap) {
  const notif = financeSnap && financeSnap.exists ? (financeSnap.data()?.notifSettings || {}) : {};
  return !!(notif.enabled || notif.budgetAlerts || notif.weeklySummary);
}

/**
 * The sweep only ever looks at today's and this month's transactions (daily
 * reminder, budget totals), but read the WHOLE subcollection of every
 * profile every hour — reads grew with each user's entire history. Bounded
 * to dates from the first day of the previous UTC month, which covers "this
 * month" in every time zone.
 * @param {any} db @param {string} path @param {Date} now
 */
function recentTransactions(db, path, now) {
  const from = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - 1, 1)).toISOString().slice(0, 10);
  return db.collection(path).where('date', '>=', from).get();
}

/**
 * @param {any} db Firestore-like `{doc(path): {get(): Promise}}` — see sweepProfile's own param comment.
 * @param {SendPushFn} sendPushFn
 * @param {TokenDocSnap} tokenDoc
 * @param {Date} now
 * @param {(msg: string, meta?: any) => void} [logFn]
 * @returns {Promise<void>}
 */
async function sweepToken(db, sendPushFn, tokenDoc, now, logFn = () => {}) {
  const uid = tokenDoc.id;
  const data = tokenDoc.data();
  const { sentDaily, sentBudget, sentRecurring, profileState } = data;
  // Every device of the account gets the push: `tokens` maps a per-install
  // key to {token, updatedAt}; the legacy single `token` (older clients)
  // counts as one more device unless the same token is already in the map.
  const devices = deviceTokens(data);
  if (!devices.length) return;
  const token = devices[0].token;
  /** @type {Set<string>} */
  const deadKeys = new Set();
  /** @type {SendPushFn} */
  const sendToAll = async (_unused, title, body, type) => {
    let ok = false;
    for (const d of devices) {
      if (deadKeys.has(d.key)) continue;
      const r = await sendPushFn(d.token, title, body, type);
      if (r.invalid) deadKeys.add(d.key);
      else if (r.ok) ok = true;
    }
    // "invalid" only once no device is left, so the per-check dedup and the
    // whole-doc delete below keep their old single-token meaning.
    return { ok, invalid: devices.every((d) => deadKeys.has(d.key)) };
  };

  // profiles_meta lists every profile on the account (including 'default');
  // accounts that never created extra profiles just have the one default
  // entry, so single-profile users are swept exactly as before. Every
  // account has at least the default profile regardless of what
  // profiles_meta says, so its finance doc is fetched concurrently with
  // profiles_meta rather than waiting on it first — cuts this function's
  // per-user latency roughly in half for the common (single-profile) case,
  // which is what actually bounds how many users a single notificationSweep
  // invocation can get through before its own execution timeout as the
  // user base grows (each doc read here was previously a fully sequential
  // round trip, one profile at a time).
  const [metaSnap, defaultFinanceSnap, defaultDebtSnap] = await Promise.all([
    db.doc(`users/${uid}/${DCOL}/profiles_meta`).get(),
    db.doc(`users/${uid}/${DCOL}/${financeDocName('default')}`).get(),
    db.doc(`users/${uid}/${DCOL}/${debtDocName('default')}`).get(),
  ]);
  // The transaction query is the expensive read (a month and a half of
  // operations, every hour, every device): skip it for a profile whose
  // checks don't use transactions (daily reminder, budgets, weekly summary).
  const defaultTransactionsSnap = needsTransactions(defaultFinanceSnap)
    ? await recentTransactions(db, `users/${uid}/${DCOL}/${financeDocName('default')}/transactions`, now)
    : null;
  // Keep the full profiles_meta entries, not just ids — a shared-profile
  // entry (kind:'shared', ownerUid: <the sharing account's uid>) needs its
  // data read from *that* uid's tree, not this token holder's own (see
  // dataOwnerFor() below and CLAUDE.md's Shared profiles section: this was
  // previously a documented, confirmed-safe no-op gap — sweepToken() only
  // ever read users/{this same uid}/..., which doesn't exist for a profile
  // someone else owns, so a shared profile's member silently never got
  // reminders for it. financeSnap.exists guards already in place meant
  // this failed safe, not broken, while the gap existed).
  const metaData = metaSnap.exists ? metaSnap.data() : null;
  /** @type {ProfileEntry[]} */
  const rawMetaList = Array.isArray(metaData?.list) ? metaData.list : [];
  // profiles_meta is written by its own owner, so a {kind:'shared', ownerUid}
  // entry is only a claim. The Admin SDK bypasses firestore.rules, so the
  // claim is checked here against the owner's shared_members doc; without it
  // anyone who knew another account's uid + profileId got that profile's
  // pushes (category names, amounts, debts).
  /** @type {ProfileEntry[]} */
  const metaList = /** @type {ProfileEntry[]} */ ((await Promise.all(rawMetaList.map(async (/** @type {ProfileEntry} */ p) => {
    if (!p || typeof p.id !== 'string' || !SAFE_ID.test(p.id)) return null;
    if (p.kind !== 'shared') return p;
    if (typeof p.ownerUid !== 'string' || !SAFE_ID.test(p.ownerUid) || p.ownerUid === uid) return null;
    const members = await db.doc(`users/${p.ownerUid}/${DCOL}/${p.id === 'default' ? 'shared_members' : `shared_members@${p.id}`}`).get();
    const list = members.exists ? members.data()?.members : null;
    return Array.isArray(list) && list.includes(uid) ? p : null;
  }))).filter(Boolean));
  const profileEntries = metaList.length ? metaList : [{ id: 'default' }];
  /** @param {ProfileEntry} p */
  const isSharedProfileEntry = (p) => !!(p && p.kind === 'shared' && p.ownerUid);
  // Someone's shared profile may be their `default` one, the same id as this
  // account's own: everything below is keyed by profile, not by bare id.
  /** @param {ProfileEntry} p */
  const profileKey = (p) => (isSharedProfileEntry(p) && p.id === 'default' ? `${p.ownerUid}|default` : p.id);
  /** @type {{key: string, id: string, ownerUid: string, name?: string}[]} */
  const profiles = profileEntries.map((p) => ({
    key: profileKey(p), id: p.id, ownerUid: isSharedProfileEntry(p) ? /** @type {string} */ (p.ownerUid) : uid, name: p.name,
  }));

  // For accounts with more than one profile (including any shared ones),
  // fetch every *other* profile's finance/debt docs in parallel too
  // (rather than one at a time inside the loop below) — the loop itself
  // still runs sequentially since a dead token found partway through must
  // stop the remaining profiles, but there's no reason the reads
  // themselves can't all be in flight together first.
  const otherProfiles = profiles.filter((p) => p.key !== 'default');
  const [otherFinanceSnaps, otherDebtSnaps] = await Promise.all([
    Promise.all(otherProfiles.map((p) => db.doc(`users/${p.ownerUid}/${DCOL}/${financeDocName(p.id)}`).get())),
    Promise.all(otherProfiles.map((p) => db.doc(`users/${p.ownerUid}/${DCOL}/${debtDocName(p.id)}`).get())),
  ]);
  const otherTransactionsSnaps = await Promise.all(otherProfiles.map((p, i) => (needsTransactions(otherFinanceSnaps[i])
    ? recentTransactions(db, `users/${p.ownerUid}/${DCOL}/${financeDocName(p.id)}/transactions`, now)
    : Promise.resolve(null))));
  /** @type {Record<string, FinanceDocSnap>} */
  const financeSnapByProfile = { default: defaultFinanceSnap };
  /** @type {Record<string, DebtDocSnap>} */
  const debtSnapByProfile = { default: defaultDebtSnap };
  /** @type {Record<string, TransactionsQuerySnap>} */
  const transactionsSnapByProfile = { default: defaultTransactionsSnap };
  otherProfiles.forEach(({ key }, i) => {
    financeSnapByProfile[key] = otherFinanceSnaps[i];
    debtSnapByProfile[key] = otherDebtSnaps[i];
    transactionsSnapByProfile[key] = otherTransactionsSnaps[i];
  });

  const nextProfileState = { ...(profileState || {}) };
  let anyChange = false;
  let tokenInvalid = false;

  // Helper, shared by both the pre-pass below and the main loop, to fall
  // back a profile's dedup state to the token doc's own flat legacy
  // fields (pre-multi-profile token docs) exactly as sweepProfile's own
  // callers always have.
  /** @param {string} profileId */
  const prevStateFor = (profileId) => profileState?.[profileId]
    ?? (profileId === 'default' ? { sentDaily, sentBudget, sentRecurring } : {});

  // Daily-reminder consolidation: sending it from inside sweepProfile()'s
  // normal per-profile pass would mean an account with 2+ profiles enabled
  // on the SAME device gets one push per profile, every one with identical
  // text — reads as a broken duplicate notification, not as two distinct
  // reminders (a real report: an account with a second profile on the same
  // phone saw two literally-identical "Не забудь записати..." pushes at
  // once). Budget/recurring/debt pushes don't have this problem — their
  // text already names a specific category/amount/debt, so two profiles
  // triggering the same check type still produce two visually distinct
  // pushes, not confusing-looking duplicates — so only the daily reminder
  // gets this treatment. dailyReminderNeeded() (shared with sweepProfile's
  // own fallback for a profile *not* covered here) determines each
  // profile's need without sending anything, so exactly one push covers
  // every profile due for it, naming them by their profiles_meta name when
  // there's more than one.
  /** @type {string[]} */
  const dailyNeededProfileIds = [];
  /** @type {Record<string, string|null>} */
  const dailyTodayByProfile = {};
  for (const { key: profileId } of profiles) {
    const { needed, today: profileToday } = dailyReminderNeeded(
      financeSnapByProfile[profileId], transactionsSnapByProfile[profileId], prevStateFor(profileId), now,
    );
    dailyTodayByProfile[profileId] = profileToday;
    if (needed) dailyNeededProfileIds.push(profileId);
  }
  if (dailyNeededProfileIds.length) {
    const names = dailyNeededProfileIds.map((key) => profiles.find((p) => p.key === key)?.name);
    const body = dailyNeededProfileIds.length > 1 && names.every(Boolean)
      ? `Не забудь записати сьогоднішні операції: ${names.join(', ')}.`
      : 'Не забудь записати сьогоднішні операції.';
    const res = await sendToAll(token, 'Rytm', body, 'daily');
    if (res.invalid) {
      tokenInvalid = true;
    } else if (res.ok) {
      dailyNeededProfileIds.forEach((id) => {
        nextProfileState[id] = { ...prevStateFor(id), ...(nextProfileState[id] || {}), sentDaily: dailyTodayByProfile[id] ?? undefined };
      });
      anyChange = true;
    }
    // On a non-fatal send failure (res.ok===false, res.invalid===false):
    // deliberately mark nothing sent and don't fall back to a per-profile
    // retry within this same run — every other check in this file treats a
    // failed send the same way (next hour's sweep just naturally retries,
    // since sentDaily/sentBudget/etc. was never updated), so this stays
    // consistent with that instead of being a special case.
  }

  if (!tokenInvalid) {
    for (const { key: profileId, id: docProfileId, ownerUid } of profiles) {
      const prevState = prevStateFor(profileId);

      const result = await sweepProfile(
        db, sendToAll, uid, docProfileId, token, prevState, now, financeSnapByProfile[profileId], debtSnapByProfile[profileId], transactionsSnapByProfile[profileId],
        dailyNeededProfileIds.includes(profileId), // skipDaily — already covered by the consolidated push above
        ownerUid,
      );
      if (!result) continue;
      const { updates: profileUpdates, tokenInvalid: invalid } = result;
      if (profileUpdates) {
        // prevState's legacy fallback ({sentDaily, sentBudget, sentRecurring}
        // destructured straight off the token doc) very often has one or two
        // of those three as `undefined` — a brand-new token doc, or one that
        // simply never triggered a budget/recurring alert before, has no
        // such field at all. Firestore's Admin SDK throws on write for any
        // explicit `undefined` value anywhere in the payload (confirmed
        // against a real Firestore emulator, not just reasoned about — a
        // hand-rolled fake db used during development didn't validate this
        // and let it slip through silently). Stripping undefined keys here
        // is required for this write to ever succeed for a fresh token.
        // `nextProfileState[profileId]` is spread in ahead of `prevState`'s
        // own values so a sentDaily the consolidated pass above already
        // wrote for this profile survives this merge instead of being
        // clobbered back to its pre-run value.
        nextProfileState[profileId] = Object.fromEntries(
          Object.entries({ ...prevState, ...(nextProfileState[profileId] || {}), ...profileUpdates }).filter(([, v]) => v !== undefined),
        );
        anyChange = true;
      }
      if (invalid) { tokenInvalid = true; break; }
    }
  }

  if (tokenInvalid) {
    // Permanently dead token (app uninstalled, data cleared, permission
    // revoked) — FCM will keep rejecting it forever, so stop tracking it
    // instead of re-attempting (and re-logging) the same failure hourly.
    // The client re-creates this doc itself next time it enables push.
    await tokenDoc.ref.delete();
    logFn('deleted invalid push token', { uid });
    return;
  }

  if (anyChange) {
    await tokenDoc.ref.set({ profileState: nextProfileState }, { merge: true });
  }
  if (deadKeys.size) {
    // Some devices are gone (uninstalled, data cleared): forget only those.
    // update() replaces the `tokens` map whole, so removed keys really go.
    const tokens = Object.fromEntries(Object.entries(data.tokens || {}).filter(([k]) => !deadKeys.has(k)));
    /** @type {Record<string, any>} */
    const patch = { tokens };
    if (deadKeys.has(LEGACY_KEY)) patch.token = null;
    await tokenDoc.ref.update(patch);
    logFn('dropped dead device tokens', { uid, count: deadKeys.size });
  }
}

const LEGACY_KEY = '_legacy';

/**
 * @param {any} data push_tokens/{uid}
 * @returns {{key: string, token: string}[]}
 */
function deviceTokens(data) {
  /** @type {{key: string, token: string}[]} */
  const out = [];
  const map = data && typeof data.tokens === 'object' && data.tokens ? data.tokens : {};
  for (const [key, v] of Object.entries(map)) {
    const t = v && typeof v === 'object' ? /** @type {any} */ (v).token : null;
    if (typeof t === 'string' && t && !out.some((d) => d.token === t)) out.push({ key, token: t });
  }
  if (typeof data?.token === 'string' && data.token && !out.some((d) => d.token === data.token)) out.push({ key: LEGACY_KEY, token: data.token });
  return out;
}

module.exports = { DCOL, financeDocName, debtDocName, sweepProfile, sweepToken, weeklySummaryBody, nextDebtDueDate, deviceTokens, readDebts };
