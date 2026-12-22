// Unit tests for functions/lib/sweep.js (the notificationSweep core logic),
// using a fake in-memory db and a fake sendPush — no Firebase/network/
// firebase-admin credentials needed. Plain node:
//
//   node tests/functions-sweep.mjs
//
// Split out of functions/index.js into lib/sweep.js specifically so these
// are testable this way (see that file's header comment) — mirrors
// tests/unit.mjs's approach for functions/lib/pure.js.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const { sweepProfile, sweepToken, weeklySummaryBody, nextDebtDueDate, readDebts } = require('../functions/lib/sweep.js');

let passed = 0;
async function test(name, fn) {
  await fn();
  passed++;
  console.log(`[ok] ${name}`);
}

// Minimal fake Firestore doc snapshot.
function snap(data) {
  return { exists: data != null, data: () => data };
}

// Minimal fake Firestore QuerySnapshot, for the transactions subcollection.
function qsnap(items) {
  return { empty: items.length === 0, docs: items.map((d) => ({ data: () => d })) };
}

// Fake db: a Map of path -> doc data, plus an optional per-path artificial
// delay (ms) so the parallel-fetch tests can prove two reads actually
// overlap instead of running one after another. `.collection(path).get()`
// reuses the same Map, keyed by the transactions subcollection's own path,
// holding a plain array of transaction objects (or nothing, for tests that
// predate the transactions-subcollection migration and only ever set
// finance.data) — see functions/lib/sweep.js's sweepProfile()/sweepToken()
// for how a missing/empty collection falls back to finance.data.
function fakeDb(docsByPath, delaysByPath = {}) {
  const getCalls = [];
  return {
    getCalls,
    doc(path) {
      return {
        ref: {
          async delete() { docsByPath.delete(path); },
          async set(data, opts) {
            const prev = (opts && opts.merge && docsByPath.get(path)) || {};
            docsByPath.set(path, { ...prev, ...data });
          },
        },
        async get() {
          const startedAt = Date.now();
          const delay = delaysByPath[path] || 0;
          if (delay) await new Promise((r) => setTimeout(r, delay));
          getCalls.push({ path, startedAt, finishedAt: Date.now() });
          return snap(docsByPath.get(path));
        },
      };
    },
    collection(path) {
      const db = this;
      return {
        // Only `where(field, '>=', value)` is used (recentTransactions()).
        where(field, op, value) {
          assert.equal(op, '>=');
          return {
            async get() {
              const all = await db.collection(path).get();
              const docs = all.docs.filter((d) => String(d.data()[field] ?? '') >= value);
              return { empty: docs.length === 0, docs };
            },
          };
        },
        async get() {
          const startedAt = Date.now();
          const delay = delaysByPath[path] || 0;
          if (delay) await new Promise((r) => setTimeout(r, delay));
          getCalls.push({ path, startedAt, finishedAt: Date.now() });
          const arr = docsByPath.get(path) || [];
          return { empty: arr.length === 0, docs: arr.map((d) => ({ data: () => d })) };
        },
      };
    },
  };
}

function fakeTokenDoc(uid, data) {
  const store = new Map([[`push_tokens/${uid}`, data]]);
  return {
    id: uid,
    data: () => data,
    ref: {
      async delete() { store.set(`push_tokens/${uid}`, undefined); this._deleted = true; },
      async set(newData, opts) {
        const prev = (opts && opts.merge && store.get(`push_tokens/${uid}`)) || {};
        store.set(`push_tokens/${uid}`, { ...prev, ...newData });
        this._written = { ...prev, ...newData };
      },
      async update(patch) {
        const prev = store.get(`push_tokens/${uid}`) || {};
        store.set(`push_tokens/${uid}`, { ...prev, ...patch });
        this._updated = { ...(this._updated || {}), ...patch };
      },
    },
  };
}

const NOW = new Date('2026-07-15T20:00:00Z'); // 20:00 UTC = 20:00 Europe/Kyiv-ish for a UTC test profile

await test('sweepProfile: sends the daily reminder once past the set hour with no transaction logged today', async () => {
  const uid = 'u1';
  const financeData = {
    notifSettings: { enabled: true, time: '18:00', timeZone: 'UTC' },
    data: [{ date: '2026-07-10', type: 'expense', amount: 10, currency: 'UAH' }],
    wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const sent = [];
  const sendPushFn = async (token, title, body) => { sent.push({ token, title, body }); return { ok: true, invalid: false }; };
  const result = await sweepProfile(null, sendPushFn, uid, 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].title, 'Rytm');
  assert.deepEqual(result.updates, { sentDaily: '2026-07-15' });
  assert.equal(result.tokenInvalid, false);
});

await test('sweepProfile: does not re-send the daily reminder once already sent today (dedup)', async () => {
  const financeData = {
    notifSettings: { enabled: true, time: '18:00', timeZone: 'UTC' },
    data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', { sentDaily: '2026-07-15' }, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(result.updates, null);
});

await test('sweepProfile: does not send the daily reminder if a transaction was already logged today', async () => {
  const financeData = {
    notifSettings: { enabled: true, time: '18:00', timeZone: 'UTC' },
    data: [{ date: '2026-07-15', type: 'expense', amount: 5, currency: 'UAH' }],
    wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(result.updates, null);
});

await test('sweepProfile: sends a budget-exceeded push once per category per month', async () => {
  const financeData = {
    notifSettings: { enabled: false, budgetAlerts: true, timeZone: 'UTC' },
    data: [
      { date: '2026-07-01', type: 'expense', category: 'Кава', amount: 600, currency: 'UAH' },
      { date: '2026-07-10', type: 'expense', category: 'Кава', amount: 500, currency: 'UAH' },
    ],
    wallets: [], budgets: { Кава: 1000 }, categories: { expense: ['Кава'] }, recurring: [], currencyRates: {},
  };
  const sent = [];
  const sendPushFn = async (token, title, body) => { sent.push({ title, body }); return { ok: true, invalid: false }; };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].title, 'Бюджет перевищено');
  assert.deepEqual(result.updates, { sentBudget: { '2026-07_Кава': true } });
});

await test('sweepProfile: skips a budget category already flagged this month (dedup)', async () => {
  const financeData = {
    notifSettings: { budgetAlerts: true, timeZone: 'UTC' },
    data: [{ date: '2026-07-01', type: 'expense', category: 'Кава', amount: 2000, currency: 'UAH' }],
    wallets: [], budgets: { Кава: 1000 }, categories: { expense: ['Кава'] }, recurring: [], currencyRates: {},
  };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', { sentBudget: { '2026-07_Кава': true } }, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(result.updates, null);
});

await test('sweepProfile: sends an upcoming-recurring-payment push exactly one day ahead', async () => {
  const financeData = {
    notifSettings: { recurringAlerts: true, timeZone: 'UTC' },
    data: [], wallets: [{ id: 'w1', currency: 'UAH' }], budgets: {}, categories: {},
    recurring: [{ id: 'r1', active: true, nextDate: '2026-07-16', amount: 500, wallet: 'w1', category: 'Оренда' }],
    currencyRates: {},
  };
  const sent = [];
  const sendPushFn = async (token, title, body) => { sent.push({ title, body }); return { ok: true, invalid: false }; };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].title, 'Наближається платіж');
  assert.deepEqual(result.updates, { sentRecurring: { 'r1_2026-07-16': true } });
});

await test('sweepProfile: an expected income gets no «will be auto-added» push', async () => {
  const financeData = {
    notifSettings: { recurringAlerts: true, timeZone: 'UTC' },
    data: [], wallets: [{ id: 'w1', currency: 'UAH' }], budgets: {}, categories: {},
    recurring: [{ id: 'r1', active: true, nextDate: '2026-07-16', amount: 30000, wallet: 'w1', category: 'Зарплата', type: 'income', frequency: 'monthly' }],
    currencyRates: {},
  };
  const sent = [];
  const sendPushFn = async (token, title, body) => { sent.push({ title, body }); return { ok: true, invalid: false }; };
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(sent.length, 0);
});

await test('sweepProfile: sends an upcoming-debt-due-date push exactly one day ahead', async () => {
  const financeData = {
    notifSettings: { debtAlerts: true, timeZone: 'UTC' },
    data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const debtData = { debts: [{ id: 'd1', name: 'Позика в банку', dueDate: '2026-07-16' }] };
  const sent = [];
  const sendPushFn = async (token, title, body) => { sent.push({ title, body }); return { ok: true, invalid: false }; };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap(debtData));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].title, 'Наближається термін боргу');
  assert.match(sent[0].body, /Позика в банку/);
  assert.deepEqual(result.updates, { sentDebt: { 'd1_2026-07-16': true } });
});

await test('nextDebtDueDate: one-off date stays, monthly repeats on its day, clamped to month end', () => {
  assert.equal(nextDebtDueDate({ dueDate: '2026-09-15' }, '2026-11-06'), '2026-09-15');
  assert.equal(nextDebtDueDate({ dueDate: '2026-09-15', dueMonthly: true }, '2026-11-06'), '2026-11-15');
  assert.equal(nextDebtDueDate({ dueDate: '2026-09-15', dueMonthly: true }, '2026-11-15'), '2026-11-15');
  assert.equal(nextDebtDueDate({ dueDate: '2026-09-15', dueMonthly: true }, '2026-11-16'), '2026-12-15');
  assert.equal(nextDebtDueDate({ dueDate: '2026-12-20', dueMonthly: true }, '2026-11-06'), '2026-12-20');
  assert.equal(nextDebtDueDate({ dueDate: '2026-01-31', dueMonthly: true }, '2027-02-10'), '2027-02-28');
  assert.equal(nextDebtDueDate({ dueDate: '2026-10-31', dueMonthly: true }, '2026-12-31'), '2026-12-31');
  assert.equal(nextDebtDueDate({ dueDate: '2026-11-20', dueMonthly: true }, '2026-12-25'), '2027-01-20');
  assert.equal(nextDebtDueDate({ dueDate: '', dueMonthly: true }, '2026-11-06'), '');
});

await test('readDebts: reads the per-loan map clients write and the old data.debts array', async () => {
  const fromMap = readDebts({ debts: { 7: { id: 7, name: 'Банк', entries: { 1: { id: 1, balance: 0 } } } } });
  assert.equal(fromMap.length, 1);
  assert.deepEqual(fromMap[0].entries, [{ id: 1, balance: 0 }]);
  assert.equal(readDebts({ data: { debts: [{ id: 3, name: 'Старий' }] } })[0].id, 3);
  assert.deepEqual(readDebts(null), []);
});

await test('sweepProfile: a debt due tomorrow in the real client shape sends a push', async () => {
  const financeData = { notifSettings: { debtAlerts: true, timeZone: 'UTC' }, data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} };
  const debtData = { debts: { 9: { id: 9, name: 'Позика', dueDate: '2026-07-16', startAmount: 100, entries: {} } }, data: { debts: [] } };
  const pushes = [];
  const sendPushFn = async (token, title, body, type) => { pushes.push({ title, body, type }); return { ok: true }; };
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap(debtData));
  assert.ok(pushes.some((p) => p.type === 'debt'), `expected a debt push, got ${JSON.stringify(pushes)}`);
});

await test('sweepProfile: a monthly debt reminds the day before its day of month, months after the first date', async () => {
  const financeData = { notifSettings: { debtAlerts: true, timeZone: 'UTC' }, data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} };
  const debtData = { debts: [{ id: 'd1', name: 'Борг Роману', dueDate: '2026-03-16', dueMonthly: true, startAmount: 1000, entries: [{ id: 1, balance: 600 }] }] };
  const sent = [];
  const sendPushFn = async (token, title, body) => { sent.push({ title, body }); return { ok: true, invalid: false }; };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap(debtData));
  assert.equal(sent.length, 1);
  assert.deepEqual(result.updates, { sentDebt: { 'd1_2026-07-16': true } });
  const oneOff = { debts: [{ ...debtData.debts[0], dueMonthly: false }] };
  sent.length = 0;
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap(oneOff));
  assert.equal(sent.length, 0);
});

await test('sweepProfile: no due-date push for a debt that is already paid off', async () => {
  const financeData = { notifSettings: { debtAlerts: true, timeZone: 'UTC' }, data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} };
  const debtData = { debts: [{ id: 'd1', name: 'Позика', dueDate: '2026-07-16', startAmount: 1000, entries: [{ id: 1, balance: 400 }, { id: 2, balance: 0 }] }] };
  const calls = [];
  const sendPushFn = async (token, title) => { calls.push(title); return { ok: true, invalid: false }; };
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap(debtData));
  assert.equal(calls.length, 0);
});

await test('sweepProfile: skips a debt already flagged for its due date (dedup)', async () => {
  const financeData = {
    notifSettings: { debtAlerts: true, timeZone: 'UTC' },
    data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const debtData = { debts: [{ id: 'd1', name: 'Позика', dueDate: '2026-07-16' }] };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', { sentDebt: { 'd1_2026-07-16': true } }, NOW, snap(financeData), snap(debtData));
  assert.equal(result.updates, null);
});

await test('sweepProfile: does not send a debt-due push when dueDate is not exactly tomorrow, or debtAlerts is off', async () => {
  const debtData = { debts: [{ id: 'd1', name: 'Позика', dueDate: '2026-07-20' }] };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const alertsOn = { notifSettings: { debtAlerts: true, timeZone: 'UTC' }, data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} };
  let result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(alertsOn), snap(debtData));
  assert.equal(result.updates, null);

  const alertsOff = { notifSettings: { debtAlerts: false, timeZone: 'UTC' }, data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} };
  const debtDueTomorrow = { debts: [{ id: 'd2', name: 'Позика', dueDate: '2026-07-16' }] };
  result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(alertsOff), snap(debtDueTomorrow));
  assert.equal(result.updates, null);
});

await test('sweepProfile: a missing debt doc for a profile is treated as no debts (no throw)', async () => {
  const financeData = {
    notifSettings: { debtAlerts: true, timeZone: 'UTC' },
    data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap(null));
  assert.equal(result.updates, null);
});

await test('sweepProfile: a permanently-invalid token stops later checks in the same profile', async () => {
  const financeData = {
    notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC', budgetAlerts: true },
    data: [], wallets: [], budgets: { Кава: 1 },
    categories: { expense: ['Кава'] },
    recurring: [], currencyRates: {},
  };
  // Force spend over budget so both the daily reminder AND the budget
  // check would fire if allowed to run.
  financeData.data.push({ date: '2026-07-01', type: 'expense', category: 'Кава', amount: 999, currency: 'UAH' });
  let calls = 0;
  const sendPushFn = async () => { calls++; return { ok: false, invalid: true }; };
  const result = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(calls, 1); // daily reminder attempted, found invalid, budget check never ran
  assert.equal(result.tokenInvalid, true);
});

await test('sweepProfile: a missing finance doc for a profile is skipped (returns null, no throw)', async () => {
  const result = await sweepProfile(null, async () => { throw new Error('no'); }, 'u1', 'default', 'tok1', {}, NOW, snap(null));
  assert.equal(result, null);
});

// ── sweepProfile: reads from the transactions subcollection (post-migration
// accounts) instead of finance.data — see MIGRATION_PLAN_transactions.md.

await test('sweepProfile: prefers the transactions subcollection over finance.data when both are present', async () => {
  const financeData = {
    notifSettings: { enabled: true, time: '18:00', timeZone: 'UTC' },
    // Stale legacy array a migrated account's finance doc might still carry
    // (or might not, since fbSaveNow() stops writing it post-cutover) — must
    // be ignored once a non-empty transactions subcollection exists.
    data: [{ date: '2020-01-01', type: 'expense', amount: 1, currency: 'UAH' }],
    wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const result = await sweepProfile(
    null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }),
    qsnap([{ date: '2026-07-15', type: 'expense', amount: 5, currency: 'UAH' }]), // logged today -> no reminder
  );
  assert.equal(result.updates, null);
});

await test('sweepProfile: budget check sums amounts from the transactions subcollection, not finance.data', async () => {
  const financeData = {
    notifSettings: { budgetAlerts: true, timeZone: 'UTC' },
    data: [], // empty legacy array — a fully-migrated account
    wallets: [], budgets: { Кава: 1000 }, categories: { expense: ['Кава'] }, recurring: [], currencyRates: {},
  };
  const sent = [];
  const sendPushFn = async (token, title, body) => { sent.push({ title, body }); return { ok: true, invalid: false }; };
  const result = await sweepProfile(
    null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }),
    qsnap([
      { date: '2026-07-01', type: 'expense', category: 'Кава', amount: 600, currency: 'UAH' },
      { date: '2026-07-10', type: 'expense', category: 'Кава', amount: 500, currency: 'UAH' },
    ]),
  );
  assert.equal(sent.length, 1);
  assert.equal(sent[0].title, 'Бюджет перевищено');
  assert.deepEqual(result.updates, { sentBudget: { '2026-07_Кава': true } });
});

await test('sweepProfile: an empty transactions subcollection falls back to finance.data (pre-migration account)', async () => {
  const financeData = {
    notifSettings: { enabled: true, time: '18:00', timeZone: 'UTC' },
    data: [{ date: '2026-07-15', type: 'expense', amount: 5, currency: 'UAH' }], // logged today -> no reminder
    wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const sendPushFn = async () => { throw new Error('should not be called'); };
  const result = await sweepProfile(
    null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }), qsnap([]),
  );
  assert.equal(result.updates, null);
});

// ── sweepProfile: passes a per-notification-type 'type' string as
// sendPushFn's 4th argument, so index.js's real sendPush() can look up a
// themed icon (see functions/index.js's NOTIF_ICONS) instead of every push
// showing the same generic app icon.

await test("sweepProfile: passes type='daily' for the daily reminder", async () => {
  const financeData = {
    notifSettings: { enabled: true, time: '18:00', timeZone: 'UTC' },
    data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const calls = [];
  const sendPushFn = async (...args) => { calls.push(args); return { ok: true, invalid: false }; };
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(calls.length, 1);
  assert.equal(calls[0][3], 'daily');
});

await test("sweepProfile: passes type='budget' for the budget-exceeded push", async () => {
  const financeData = {
    notifSettings: { budgetAlerts: true, timeZone: 'UTC' },
    data: [{ date: '2026-07-01', type: 'expense', category: 'Кава', amount: 2000, currency: 'UAH' }],
    wallets: [], budgets: { Кава: 1000 }, categories: { expense: ['Кава'] }, recurring: [], currencyRates: {},
  };
  const calls = [];
  const sendPushFn = async (...args) => { calls.push(args); return { ok: true, invalid: false }; };
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(calls.length, 1);
  assert.equal(calls[0][3], 'budget');
});

await test("sweepProfile: passes type='recurring' for the upcoming-recurring-payment push", async () => {
  const financeData = {
    notifSettings: { recurringAlerts: true, timeZone: 'UTC' },
    data: [], wallets: [{ id: 'w1', currency: 'UAH' }], budgets: {}, categories: {},
    recurring: [{ id: 'r1', active: true, nextDate: '2026-07-16', amount: 500, wallet: 'w1', category: 'Оренда' }],
    currencyRates: {},
  };
  const calls = [];
  const sendPushFn = async (...args) => { calls.push(args); return { ok: true, invalid: false }; };
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap({ debts: [] }));
  assert.equal(calls.length, 1);
  assert.equal(calls[0][3], 'recurring');
});

await test("sweepProfile: passes type='debt' for the upcoming-debt-due-date push", async () => {
  const financeData = {
    notifSettings: { debtAlerts: true, timeZone: 'UTC' },
    data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
  };
  const debtData = { debts: [{ id: 'd1', name: 'Позика', dueDate: '2026-07-16' }] };
  const calls = [];
  const sendPushFn = async (...args) => { calls.push(args); return { ok: true, invalid: false }; };
  await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, NOW, snap(financeData), snap(debtData));
  assert.equal(calls.length, 1);
  assert.equal(calls[0][3], 'debt');
});

// ── sweepToken: parallel-fetch + dedup + multi-profile behavior ──

await test('sweepToken: fetches profiles_meta and the default profile\'s finance doc concurrently, not sequentially', async () => {
  const uid = 'u2';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, undefined], // no extra profiles -> just 'default'
    [`users/${uid}/max_tracker/finance`, { notifSettings: {}, data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} }],
  ]);
  // Both reads take 100ms; if they ran sequentially this test would take
  // ~200ms+, if concurrent it should take close to ~100ms.
  const delays = {
    [`users/${uid}/max_tracker/profiles_meta`]: 100,
    [`users/${uid}/max_tracker/finance`]: 100,
  };
  const db = fakeDb(docs, delays);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok2' });
  const start = Date.now();
  await sweepToken(db, async () => ({ ok: true, invalid: false }), tokenDoc, NOW);
  const elapsed = Date.now() - start;
  assert.ok(elapsed < 180, `expected concurrent reads to finish in well under 200ms, took ${elapsed}ms`);
});

await test('sweepToken: single-profile account (no profiles_meta) sweeps the default profile only', async () => {
  const uid = 'u3';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, undefined],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok3' });
  let sendCount = 0;
  await sweepToken(db, async () => { sendCount++; return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sendCount, 1); // daily reminder fires for the default profile
  assert.equal(tokenDoc.ref._written.profileState.default.sentDaily, '2026-07-15');
});

await test('sweepToken: multi-profile account sweeps every profile independently', async () => {
  const uid = 'u4';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, { list: [{ id: 'default' }, { id: 'p2' }] }],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    [`users/${uid}/max_tracker/finance@p2`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [{ date: '2026-07-15', type: 'expense', amount: 1, currency: 'UAH' }], // already logged today -> no reminder
      wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok4' });
  let sendCount = 0;
  await sweepToken(db, async () => { sendCount++; return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sendCount, 1); // only 'default' fires; 'p2' already has a transaction logged today
  assert.equal(tokenDoc.ref._written.profileState.default.sentDaily, '2026-07-15');
  assert.equal(tokenDoc.ref._written.profileState.p2, undefined);
});

// Shared profiles (a later follow-up on the shared-profiles feature — see
// CLAUDE.md's Shared profiles section for the "deliberately out of scope
// for v1" note this closes): a profiles_meta entry with kind:'shared' +
// ownerUid points at data living under a *different* account's uid, not
// this token holder's own. Before this fix, sweepToken() always read
// users/{this same uid}/..., which doesn't exist for a profile someone
// else owns — financeSnap.exists guarded it into a safe no-op, but that
// meant a shared profile's member silently never got any of the three
// push types for it. These tests prove the data path now resolves against
// the correct owner uid.
await test('sweepToken: a shared-profile entry reads its data from the owner\'s uid, not the token holder\'s own', async () => {
  const memberUid = 'member1';
  const ownerUid = 'owner1';
  const docs = new Map([
    [`push_tokens/${memberUid}`, undefined],
    [`users/${memberUid}/max_tracker/profiles_meta`, { list: [{ id: 'default' }, { id: 'sharedP', name: 'Сім\'я', kind: 'shared', ownerUid }] }],
    [`users/${memberUid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [{ date: '2026-07-15', type: 'expense', amount: 1, currency: 'UAH' }], // member's own default: already logged today, no reminder
      wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    // Deliberately nothing at users/{memberUid}/max_tracker/finance@sharedP —
    // a member never has real data under their own uid for a profile
    // someone else owns. The real data lives here instead:
    [`users/${ownerUid}/max_tracker/shared_members@sharedP`, { members: [ownerUid, memberUid] }],
    [`users/${ownerUid}/max_tracker/finance@sharedP`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {}, // nothing logged today -> reminder needed
    }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(memberUid, { token: 'tokShared' });
  const sent = [];
  await sweepToken(db, async (token, title, body, type) => { sent.push({ token, title, body, type }); return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sent.length, 1);
  assert.equal(sent[0].type, 'daily');
  assert.equal(tokenDoc.ref._written.profileState.sharedP.sentDaily, '2026-07-15');
  // The member's own default profile correctly stayed silent (already logged today).
  assert.equal(tokenDoc.ref._written.profileState.default, undefined);
});

await test('sweepToken: a joined profile that is its owner\'s default one is swept next to the member\'s own default (ACC-1)', async () => {
  const notif = { enabled: true, time: '00:00', timeZone: 'UTC' };
  const rest = { wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} };
  const docs = new Map([
    ['users/m3/max_tracker/profiles_meta', { list: [{ id: 'default', name: 'Я' }, { id: 'default', name: 'Дім', kind: 'shared', ownerUid: 'o3' }] }],
    ['users/m3/max_tracker/finance', { notifSettings: notif, data: [], ...rest }],
    ['users/o3/max_tracker/shared_members', { members: ['o3', 'm3'] }],
    ['users/o3/max_tracker/finance', { notifSettings: notif, data: [], ...rest }],
  ]);
  const run = async () => {
    const tokenDoc = fakeTokenDoc('m3', { token: 't' });
    const sent = [];
    await sweepToken(fakeDb(docs), async (token, title, body, type) => { sent.push({ body, type }); return { ok: true, invalid: false }; }, tokenDoc, NOW);
    return { sent, state: tokenDoc.ref._written.profileState };
  };
  const both = await run();
  assert.equal(both.sent.length, 1);
  assert.match(both.sent[0].body, /Я, Дім/);
  assert.deepEqual(Object.keys(both.state).sort(), ['default', 'o3|default']);
  // Logged in the member's own profile only: the shared one still needs its reminder.
  docs.set('users/m3/max_tracker/finance', { notifSettings: notif, ...rest, data: [{ date: '2026-07-15', type: 'expense', amount: 1, currency: 'UAH' }] });
  const one = await run();
  assert.equal(one.sent.length, 1);
  assert.deepEqual(Object.keys(one.state), ['o3|default']);
});

await test('sweepToken: a shared-profile budget-exceeded push reads spending from the owner\'s transactions', async () => {
  const memberUid = 'member2';
  const ownerUid = 'owner2';
  const docs = new Map([
    [`push_tokens/${memberUid}`, undefined],
    [`users/${memberUid}/max_tracker/profiles_meta`, { list: [{ id: 'default' }, { id: 'sharedP2', kind: 'shared', ownerUid }] }],
    [`users/${memberUid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [{ date: '2026-07-15', type: 'expense', amount: 1, currency: 'UAH' }], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    [`users/${ownerUid}/max_tracker/shared_members@sharedP2`, { members: [ownerUid, memberUid] }],
    [`users/${ownerUid}/max_tracker/finance@sharedP2`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC', budgetAlerts: true },
      data: [], wallets: [], budgets: { Продукти: 100 }, categories: { expense: ['Продукти'] }, recurring: [], currencyRates: {},
    }],
    // dailyReminderNeeded() prefers this subcollection over finance.data
    // whenever it's non-empty (see sweep.js) — the 07-15 entry is what
    // actually suppresses the daily reminder here, isolating this test to
    // the budget check; finance.data above is deliberately left empty so
    // there's no ambiguity about which one the code is really reading from.
    [`users/${ownerUid}/max_tracker/finance@sharedP2/transactions`, [
      { date: '2026-07-10', type: 'expense', category: 'Продукти', amount: 150, currency: 'UAH' },
      { date: '2026-07-15', type: 'expense', category: 'Інше', amount: 1, currency: 'UAH' },
    ]],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(memberUid, { token: 'tokShared2' });
  const sent = [];
  await sweepToken(db, async (token, title, body, type) => { sent.push({ token, title, body, type }); return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sent.length, 1);
  assert.equal(sent[0].type, 'budget');
  assert.match(sent[0].body, /Продукти/);
});

await test('sweepToken: a shared entry for a profile the holder is NOT a member of is ignored (no cross-account pushes)', async () => {
  const attackerUid = 'attacker1';
  const victimUid = 'victim1';
  const docs = new Map([
    [`push_tokens/${attackerUid}`, undefined],
    [`users/${attackerUid}/max_tracker/profiles_meta`, { list: [{ id: 'default' }, { id: 'vp', kind: 'shared', ownerUid: victimUid }] }],
    [`users/${attackerUid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [{ date: '2026-07-15', type: 'expense', amount: 1, currency: 'UAH' }], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    [`users/${victimUid}/max_tracker/shared_members@vp`, { members: [victimUid, 'someoneElse'] }],
    [`users/${victimUid}/max_tracker/finance@vp`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC', budgetAlerts: true },
      data: [], wallets: [], budgets: { Ліки: 100 }, categories: { expense: ['Ліки'] }, recurring: [], currencyRates: {},
    }],
    [`users/${victimUid}/max_tracker/finance@vp/transactions`, [
      { date: '2026-07-10', type: 'expense', category: 'Ліки', amount: 150, currency: 'UAH' },
    ]],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(attackerUid, { token: 'tokAttacker' });
  const sent = [];
  await sweepToken(db, async (token, title, body, type) => { sent.push({ token, title, body, type }); return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sent.length, 0, 'nothing from the victim profile may reach a non-member');
});

await test('sweepToken: every device in `tokens` (plus a legacy token) gets the push; a dead one is dropped', async () => {
  const uid = 'multi1';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tokPhoneOld', tokens: { laptop: { token: 'tokLaptop' }, phone: { token: 'tokPhoneOld' }, gone: { token: 'tokDead' } } });
  const sent = [];
  await sweepToken(db, async (token, title, body, type) => {
    sent.push(token);
    return token === 'tokDead' ? { ok: false, invalid: true } : { ok: true, invalid: false };
  }, tokenDoc, NOW);
  assert.deepEqual(sent.sort(), ['tokDead', 'tokLaptop', 'tokPhoneOld'], 'one push per distinct device token, legacy duplicate not sent twice');
  assert.ok(!tokenDoc.ref._deleted, 'the doc survives while some device is alive');
  assert.deepEqual(Object.keys(tokenDoc.ref._updated.tokens).sort(), ['laptop', 'phone'], 'only the dead device is dropped');
  assert.equal(tokenDoc.ref._written.profileState.default.sentDaily, '2026-07-15', 'dedup still recorded once');
});

await test('sweepToken: deviceTokens ignores junk entries', async () => {
  const { deviceTokens } = await import('../functions/lib/sweep.js').then((m) => m.default || m);
  assert.deepEqual(deviceTokens({ tokens: { a: { token: '' }, b: null, c: { token: 'x' } }, token: '' }), [{ key: 'c', token: 'x' }]);
});

await test('sweepToken: no transaction query for a profile with every transaction-based check off', async () => {
  const uid = 'quiet1';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: false, budgetAlerts: false, weeklySummary: false, recurringAlerts: true, timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
  ]);
  const db = fakeDb(docs);
  let queries = 0;
  const realCollection = db.collection.bind(db);
  db.collection = (path) => { queries++; return realCollection(path); };
  await sweepToken(db, async () => ({ ok: true, invalid: false }), fakeTokenDoc(uid, { token: 'tokQuiet' }), NOW);
  assert.equal(queries, 0, 'transactions are not read when no check needs them');
});

// Real report this pair of tests was added for: an account with two
// profiles enabled on the same device got two literally-identical "Не
// забудь записати сьогоднішні операції" push notifications at once — the
// per-profile dedup was working correctly (each profile independently
// determined it needed reminding), but sending one push per profile to the
// same token reads as a broken duplicate, not two distinct reminders. See
// sweep.js's dailyReminderNeeded()/sweepToken() consolidation comment.
await test('sweepToken: two profiles both due for the daily reminder on the same device get exactly one consolidated push, naming both', async () => {
  const uid = 'u4b';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, { list: [{ id: 'default', name: 'Я' }, { id: 'p2', name: 'Дружина' }] }],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    [`users/${uid}/max_tracker/finance@p2`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {}, // also no transaction logged today
    }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok4b' });
  const sent = [];
  await sweepToken(db, async (token, title, body, type) => { sent.push({ token, title, body, type }); return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sent.length, 1); // one push total, not two
  assert.equal(sent[0].title, 'Rytm');
  assert.equal(sent[0].type, 'daily');
  assert.match(sent[0].body, /Я/);
  assert.match(sent[0].body, /Дружина/);
  // Both profiles' own dedup state gets marked, even though only one push
  // was actually sent — next hour's sweep must not re-remind either one.
  assert.equal(tokenDoc.ref._written.profileState.default.sentDaily, '2026-07-15');
  assert.equal(tokenDoc.ref._written.profileState.p2.sentDaily, '2026-07-15');
});

await test('sweepToken: consolidated daily push falls back to the generic single-profile text when a profile has no name in profiles_meta', async () => {
  const uid = 'u4d';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, { list: [{ id: 'default' }, { id: 'p2' }] }], // no `name` on either
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    [`users/${uid}/max_tracker/finance@p2`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok4d' });
  const sent = [];
  await sweepToken(db, async (token, title, body, type) => { sent.push({ token, title, body, type }); return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sent.length, 1); // still just one push, even without names to list
  assert.equal(sent[0].body, 'Не забудь записати сьогоднішні операції.');
  assert.equal(tokenDoc.ref._written.profileState.default.sentDaily, '2026-07-15');
  assert.equal(tokenDoc.ref._written.profileState.p2.sentDaily, '2026-07-15');
});

await test('sweepToken: fetches the transactions subcollection alongside the finance doc and uses it for the daily check', async () => {
  const uid = 'u4c';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, undefined],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    // Subcollection path — an array of tx objects, not a doc.
    [`users/${uid}/max_tracker/finance/transactions`, [{ date: '2026-07-15', type: 'expense', amount: 1, currency: 'UAH' }]],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok4c' });
  let sendCount = 0;
  await sweepToken(db, async () => { sendCount++; return { ok: true, invalid: false }; }, tokenDoc, NOW);
  // Already logged today per the subcollection -> no reminder, even though
  // finance.data (the legacy array) is empty and would have fired one.
  assert.equal(sendCount, 0);
  assert.ok(db.getCalls.some((c) => c.path === `users/${uid}/max_tracker/finance/transactions`));
});

await test('sweepToken: fetches the debt doc alongside the finance doc and fires an upcoming-due-date push', async () => {
  const uid = 'u4b';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, undefined],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { debtAlerts: true, timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
    [`users/${uid}/max_tracker/debt`, { debts: [{ id: 'd1', name: 'Позика', dueDate: '2026-07-16' }] }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok4b' });
  const sent = [];
  await sweepToken(db, async (token, title, body) => { sent.push({ title, body }); return { ok: true, invalid: false }; }, tokenDoc, NOW);
  assert.equal(sent.length, 1);
  assert.equal(sent[0].title, 'Наближається термін боргу');
  assert.deepEqual(tokenDoc.ref._written.profileState.default.sentDebt, { 'd1_2026-07-16': true });
});

await test('sweepToken: deletes the push_tokens doc when the token turns out to be permanently invalid', async () => {
  const uid = 'u5';
  const docs = new Map([
    [`push_tokens/${uid}`, undefined],
    [`users/${uid}/max_tracker/profiles_meta`, undefined],
    [`users/${uid}/max_tracker/finance`, {
      notifSettings: { enabled: true, time: '00:00', timeZone: 'UTC' },
      data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {},
    }],
  ]);
  const db = fakeDb(docs);
  const tokenDoc = fakeTokenDoc(uid, { token: 'tok5' });
  let deleted = false;
  tokenDoc.ref.delete = async () => { deleted = true; };
  await sweepToken(db, async () => ({ ok: false, invalid: true }), tokenDoc, NOW);
  assert.equal(deleted, true);
});

await test('sweepToken: a token doc with no token field is a no-op', async () => {
  const uid = 'u6';
  const db = fakeDb(new Map());
  const tokenDoc = fakeTokenDoc(uid, {});
  // Should return without touching db.doc() at all.
  await sweepToken(db, async () => { throw new Error('should not send'); }, tokenDoc, NOW);
  assert.equal(db.getCalls.length, 0);
});


// 2026-07-19 is a Sunday; 19:30 UTC is past the 19:00 summary hour.
const SUNDAY_EVENING = new Date('2026-07-19T19:30:00Z');
const weekTx = [
  { type: 'expense', amount: 3000, date: '2026-07-14', by: 'a', byName: 'Оля' },
  { type: 'expense', amount: 1000, date: '2026-07-19', by: 'b', byName: 'Макс' },
  { type: 'expense', amount: 9999, date: '2026-07-12', by: 'b', byName: 'Макс' }, // older than 7 days
  { type: 'transfer', amount: 500, date: '2026-07-15', by: 'b', byName: 'Макс' },
];

await test('weeklySummaryBody: per-person last-7-days spending plus equal settle-up', async () => {
  const body = weeklySummaryBody(weekTx, '2026-07-19', {});
  assert.match(body, /Оля 3\s?000 ₴/);
  assert.match(body, /Макс 1\s?000 ₴/);
  assert.match(body, /Макс → Оля 1\s?000 ₴/);
  assert.equal(weeklySummaryBody(weekTx.filter((t) => t.by === 'a'), '2026-07-19', {}), null);
});

await test('sweepProfile: sends the weekly family summary once, Sunday evening, only when enabled', async () => {
  const financeData = { notifSettings: { weeklySummary: true, timeZone: 'UTC' }, data: [], wallets: [], budgets: {}, categories: {}, recurring: [], currencyRates: {} };
  const sent = [];
  const sendPushFn = async (token, title, body, type) => { sent.push({ title, body, type }); return { ok: true, invalid: false }; };
  const r = await sweepProfile(null, sendPushFn, 'u1', 'default', 'tok1', {}, SUNDAY_EVENING, snap(financeData), snap({ debts: [] }), qsnap(weekTx));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].type, 'weekly');
  assert.deepEqual(r.updates, { sentWeekly: '2026-07-19' });
  const again = await sweepProfile(null, async () => { throw new Error('dup'); }, 'u1', 'default', 'tok1', { sentWeekly: '2026-07-19' }, SUNDAY_EVENING, snap(financeData), snap({ debts: [] }), qsnap(weekTx));
  assert.equal(again.updates, null);
  const early = await sweepProfile(null, async () => { throw new Error('early'); }, 'u1', 'default', 'tok1', {}, new Date('2026-07-19T15:00:00Z'), snap(financeData), snap({ debts: [] }), qsnap(weekTx));
  assert.equal(early.updates, null);
  const off = { ...financeData, notifSettings: { timeZone: 'UTC' } };
  const offR = await sweepProfile(null, async () => { throw new Error('off'); }, 'u1', 'default', 'tok1', {}, SUNDAY_EVENING, snap(off), snap({ debts: [] }), qsnap(weekTx));
  assert.equal(offR.updates, null);
});

console.log(`\n${passed} functions-sweep test(s) passed`);
