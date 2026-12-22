// Firestore security rules test — verifies firestore.rules against a real
// local Firestore emulator (not a static read of the rules file). Not part
// of tests/smoke.mjs or CI: it needs a JDK + the emulator jar (downloaded
// on first run) plus two npm packages this repo intentionally doesn't
// vendor (no root package.json — see CLAUDE.md). Run manually before any
// firestore.rules change:
//
//   mkdir -p /tmp/rytm-rules-test && cd /tmp/rytm-rules-test
//   npm init -y >/dev/null && npm install --no-audit --no-fund @firebase/rules-unit-testing firebase
//   npx --yes firebase-tools emulators:start --only firestore --project rytm-rules-test &
//   node /path/to/this/repo/tests/firestore-rules.mjs
//
// This caught a real bug during development: firestore.rules had two
// `allow write` blocks for push_tokens (a broad one plus a stricter
// type-checked one) — Firestore ORs multiple `allow` statements for the
// same operation, so the broad one silently made the strict one a no-op.
// A rules change that looks correct on read-through can still be wrong;
// prefer running this over eyeballing the rules file.
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { setDoc, deleteDoc, doc, getDoc, getDocs, collection, updateDoc, arrayUnion, arrayRemove, query, where } from 'firebase/firestore';

const ROOT = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const rules = fs.readFileSync(path.join(ROOT, 'firestore.rules'), 'utf8');

const testEnv = await initializeTestEnvironment({
  projectId: 'rytm-rules-test',
  firestore: { rules, host: '127.0.0.1', port: 8080 },
});
// The emulator process (unlike testEnv itself) persists across separate
// `node tests/firestore-rules.mjs` runs against the same long-lived
// instance (see the manual recipe above) — without this, a second run in
// the same emulator session would see e.g. profile_invites left over
// already-`usedBy` from the first run's shared-profiles section, and its
// single-use-code assertions would fail for reasons that have nothing to
// do with firestore.rules itself.
await testEnv.clearFirestore();

let passed = 0, failed = 0;
async function check(name, promise, expect) {
  try {
    if (expect === 'allow') await assertSucceeds(promise);
    else await assertFails(promise);
    passed++;
    console.log(`[ok] ${name}`);
  } catch (err) {
    failed++;
    console.log(`[FAIL] ${name}: ${err.message}`);
  }
}

const uidA = 'userA';
const uidB = 'userB';
const asA = testEnv.authenticatedContext(uidA).firestore();
const asB = testEnv.authenticatedContext(uidB).firestore();
const anon = testEnv.unauthenticatedContext().firestore();

// 1. Legit finance doc write by owner
await check(
  'owner can write a realistic finance doc',
  setDoc(doc(asA, `users/${uidA}/max_tracker/finance`), {
    data: [], wallets: [], categories: { expense: [], income: [] }, budgets: {}, subcategories: {},
    currencyRates: {}, tags: [], autoRules: [], recurring: [], goals: [],
    profile: { nickname: 'Test', avatar: '' }, subscription: { plan: 'free', expiresAt: null },
    widgets: { rates: true, converter: true, analytics: true, chart: true, goals: true },
    widgetOrder: ['rates', 'converter'], notifSettings: { enabled: true, time: '21:00', timeZone: 'Europe/Kyiv' },
    catBackfillDone: true, catLegacyMerged: true, updatedAt: Date.now(),
  }),
  'allow'
);

// 2. Legit shifts / debt / backup_v2 / profiles_meta writes
await check('owner can write shifts doc', setDoc(doc(asA, `users/${uidA}/max_tracker/shifts`), {
  data: { '2026-07-10': ['a', 'b'] }, shiftTypes: [], autoFillSchedule: {}, updatedAt: Date.now(),
}), 'allow');
await check('owner can write debt doc', setDoc(doc(asA, `users/${uidA}/max_tracker/debt`), {
  data: { debts: [], currentDebtId: null }, updatedAt: Date.now(),
}), 'allow');
await check('owner can write backup_v2 doc', setDoc(doc(asA, `users/${uidA}/max_tracker/backup_v2`), {
  shifts: null, finance: null, debt: null, at: Date.now(),
}), 'allow');
await check('owner can write profiles_meta doc', setDoc(doc(asA, `users/${uidA}/max_tracker/profiles_meta`), {
  list: [{ id: 'default', name: 'Я', createdAt: Date.now() }], updatedAt: Date.now(),
}), 'allow');

// 3. Suffixed profile doc name (finance@profile_xyz)
await check('owner can write a suffixed profile finance doc', setDoc(doc(asA, `users/${uidA}/max_tracker/finance@profile_1a2b3c4`), {
  data: [], updatedAt: Date.now(),
}), 'allow');

// 3b. Transactions subcollection under a finance doc (see
// MIGRATION_PLAN_transactions.md / CLAUDE.md's Firebase data model section
// — this replaced the old finance.data array).
await check('owner can write a valid transaction doc', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/12345`), {
  id: 12345, type: 'expense', amount: 100, currency: 'UAH', category: 'Кава', date: '2026-07-15',
}), 'allow');
await check('owner can write a transaction doc under a suffixed profile finance doc', setDoc(doc(asA, `users/${uidA}/max_tracker/finance@profile_1a2b3c4/transactions/999`), {
  id: 999, type: 'income', amount: 50, currency: 'UAH', date: '2026-07-15',
}), 'allow');
await check('other user cannot write a transaction under uidA finance doc', setDoc(doc(asB, `users/${uidA}/max_tracker/finance/transactions/12345`), {
  id: 12345, type: 'expense', amount: 100, currency: 'UAH', date: '2026-07-15',
}), 'deny');
await check('unauthenticated cannot write a transaction doc', setDoc(doc(anon, `users/${uidA}/max_tracker/finance/transactions/12345`), {
  id: 12345, type: 'expense', amount: 100, currency: 'UAH', date: '2026-07-15',
}), 'deny');
await check('transaction doc missing required amount field rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/222`), {
  id: 222, type: 'expense', date: '2026-07-15',
}), 'deny');
await check('transaction doc with non-number amount rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/223`), {
  id: 223, type: 'expense', amount: '100', date: '2026-07-15',
}), 'deny');
await check('transaction doc with unsupported type rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/224`), {
  id: 224, type: 'refund', amount: 100, currency: 'UAH', date: '2026-07-15',
}), 'deny');
await check('transaction doc with non-positive amount rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/225`), {
  id: 225, type: 'expense', amount: 0, currency: 'UAH', date: '2026-07-15',
}), 'deny');
await check('transaction doc with malformed date rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/226`), {
  id: 226, type: 'expense', amount: 100, currency: 'UAH', date: '15.07.2026',
}), 'deny');
for (const date of ['2026-99-99', '2026-13-01', '2026-00-10', '2026-07-32', '2026-06-31', '2026-02-30']) {
  await check(`transaction doc with impossible date ${date} rejected`, setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/228`), {
    id: 228, type: 'expense', amount: 100, currency: 'UAH', date,
  }), 'deny');
}
for (const date of ['2026-01-31', '2026-10-31', '2026-11-30', '2028-02-29']) {
  await check(`transaction doc dated ${date} accepted`, setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/229`), {
    id: 229, type: 'expense', amount: 100, currency: 'UAH', date,
  }), 'allow');
}
await check('transfer transaction missing target fields rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/227`), {
  id: 227, type: 'transfer', amount: 100, currency: 'UAH', date: '2026-07-15', wallet: 'w1',
}), 'deny');
await check('owner can write a valid transfer transaction doc', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/tx_abc-123`), {
  id: 'tx_abc-123', type: 'transfer', amount: 100, currency: 'UAH', date: '2026-07-15', wallet: 'w1', targetWallet: 'w2', targetAmount: 2.5, targetCurrency: 'USD', createdAt: Date.now(),
}), 'allow');
await check('transactions subcollection under a non-finance doc rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/shifts/transactions/1`), {
  id: 1, type: 'expense', amount: 1, date: '2026-07-15',
}), 'deny');
await check('owner can delete a transaction doc', deleteDoc(doc(asA, `users/${uidA}/max_tracker/finance/transactions/12345`)), 'allow');
await check('other user cannot delete a transaction under uidA finance doc', deleteDoc(doc(asB, `users/${uidA}/max_tracker/finance/transactions/12345`)), 'deny');

// 4. Cross-user access denied
await check('other user cannot read uidA finance doc', getDoc(doc(asB, `users/${uidA}/max_tracker/finance`)), 'deny');
await check('other user cannot write uidA finance doc', setDoc(doc(asB, `users/${uidA}/max_tracker/finance`), { updatedAt: Date.now() }), 'deny');
await check('unauthenticated cannot write finance doc', setDoc(doc(anon, `users/${uidA}/max_tracker/finance`), { updatedAt: Date.now() }), 'deny');

// 5. Bogus document name rejected
await check('bogus top-level doc name rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/totally_made_up`), { updatedAt: Date.now() }), 'deny');
await check('nested subpath under a doc rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance/sub/evil`), { x: 1 }), 'deny');

// 6. Malformed updatedAt rejected
await check('string updatedAt rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance`), { updatedAt: 'not-a-number' }), 'deny');

// 7. Oversized key count rejected
const bloated = {};
for (let i = 0; i < 100; i++) bloated[`k${i}`] = i;
await check('doc with 100 top-level keys rejected', setDoc(doc(asA, `users/${uidA}/max_tracker/finance`), bloated), 'deny');

// 8. push_tokens: valid write, invalid token, cross-user
await check('owner can write a valid push token', setDoc(doc(asA, `push_tokens/${uidA}`), { token: 'a'.repeat(150), updatedAt: Date.now() }, { merge: true }), 'allow');
await check('empty token string rejected', setDoc(doc(asA, `push_tokens/${uidA}`), { token: '', updatedAt: Date.now() }, { merge: true }), 'deny');
await check('oversized token string rejected', setDoc(doc(asA, `push_tokens/${uidA}`), { token: 'x'.repeat(5000), updatedAt: Date.now() }, { merge: true }), 'deny');
await check('non-string token rejected', setDoc(doc(asA, `push_tokens/${uidA}`), { token: 12345, updatedAt: Date.now() }, { merge: true }), 'deny');
await check('other user cannot write to uidA push token', setDoc(doc(asB, `push_tokens/${uidA}`), { token: 'x'.repeat(150), updatedAt: Date.now() }, { merge: true }), 'deny');

// 9. Simulate the Cloud Function's Admin SDK having already added
// profileState/sentDaily fields (admin context bypasses rules, matching
// production behavior of firebase-admin), then a normal client merge-write
// of just {token, updatedAt} must still succeed afterwards.
await testEnv.withSecurityRulesDisabled(async (ctx) => {
  const adminDb = ctx.firestore();
  await setDoc(doc(adminDb, `push_tokens/${uidA}`), { profileState: { default: { sentDaily: '2026-07-10' } } }, { merge: true });
});
await check('client token refresh still succeeds after admin-written fields exist', setDoc(doc(asA, `push_tokens/${uidA}`), { token: 'b'.repeat(150), updatedAt: Date.now() }, { merge: true }), 'allow');
await check('a device can add its own entry to the tokens map', setDoc(doc(asA, `push_tokens/${uidA}`), { tokens: { w_1: { token: 'c'.repeat(150), updatedAt: Date.now() } }, updatedAt: Date.now() }, { merge: true }), 'allow');
await check('a device can clear the legacy token (null)', setDoc(doc(asA, `push_tokens/${uidA}`), { token: null, updatedAt: Date.now() }, { merge: true }), 'allow');
await check('more than 10 device entries rejected', setDoc(doc(asA, `push_tokens/${uidA}`), { tokens: Object.fromEntries(Array.from({ length: 11 }, (_, i) => [`d${i}`, { token: 'x' }])), updatedAt: Date.now() }, { merge: true }), 'deny');

// 10. deleteDoc() must not be blocked by the create/update field validation
// (request.resource.data is null on delete — a rule that references it in
// the same allow block as delete denies every delete unconditionally).
await check('owner can delete their finance doc', deleteDoc(doc(asA, `users/${uidA}/max_tracker/finance`)), 'allow');
await check('owner can delete their shifts doc', deleteDoc(doc(asA, `users/${uidA}/max_tracker/shifts`)), 'allow');
await check('owner can delete their debt doc', deleteDoc(doc(asA, `users/${uidA}/max_tracker/debt`)), 'allow');
await check('other user cannot delete uidA finance doc', deleteDoc(doc(asB, `users/${uidA}/max_tracker/finance`)), 'deny');
await check('unauthenticated cannot delete finance doc', deleteDoc(doc(anon, `users/${uidA}/max_tracker/finance`)), 'deny');
await check('owner can delete their push token', deleteDoc(doc(asA, `push_tokens/${uidA}`)), 'allow');
await check('other user cannot delete uidA push token', deleteDoc(doc(asB, `push_tokens/${uidA}`)), 'deny');

// 11. error_reports: owner-only crash-log mirror (js/core.js's logAppError())
await check('owner can write their error log', setDoc(doc(asA, `error_reports/${uidA}`), { entries: [{ kind: 'uncaught-error', at: 'x' }], updatedAt: Date.now() }), 'allow');
await check('other user cannot write to uidA error log', setDoc(doc(asB, `error_reports/${uidA}`), { entries: [], updatedAt: Date.now() }), 'deny');
await check('unauthenticated cannot write error log', setDoc(doc(anon, `error_reports/${uidA}`), { entries: [], updatedAt: Date.now() }), 'deny');
await check('non-list entries field rejected', setDoc(doc(asA, `error_reports/${uidA}`), { entries: 'nope', updatedAt: Date.now() }), 'deny');
await check('oversized entries list rejected', setDoc(doc(asA, `error_reports/${uidA}`), { entries: Array.from({ length: 21 }, () => ({ kind: 'x' })), updatedAt: Date.now() }), 'deny');
await check('missing updatedAt rejected', setDoc(doc(asA, `error_reports/${uidA}`), { entries: [] }), 'deny');
await check('owner can delete their error log', deleteDoc(doc(asA, `error_reports/${uidA}`)), 'allow');
await check('other user cannot delete uidA error log', deleteDoc(doc(asB, `error_reports/${uidA}`)), 'deny');

// 11a. Schedule links (calendar feed for family): own links only.
const FEED = 'AbCdEfGhJkMnPqRsTuVwXyZ234567892';
await check('owner can create a schedule link', setDoc(doc(asA, `schedule_feeds/${FEED}`), { uid: uidA, profileId: 'default', createdAt: Date.now() }), 'allow');
await check('cannot create a link for another account', setDoc(doc(asB, 'schedule_feeds/BbCdEfGhJkMnPqRsTuVwXyZ234567892'), { uid: uidA, profileId: 'default', createdAt: Date.now() }), 'deny');
await check('short link token rejected', setDoc(doc(asA, 'schedule_feeds/short'), { uid: uidA, profileId: 'default', createdAt: Date.now() }), 'deny');
await check('extra link fields rejected', setDoc(doc(asA, 'schedule_feeds/CbCdEfGhJkMnPqRsTuVwXyZ234567892'), { uid: uidA, profileId: 'default', createdAt: Date.now(), x: 1 }), 'deny');
await check('owner can read own link', getDoc(doc(asA, `schedule_feeds/${FEED}`)), 'allow');
await check('other user cannot read the link', getDoc(doc(asB, `schedule_feeds/${FEED}`)), 'deny');
await check('owner lists own links', getDocs(query(collection(asA, 'schedule_feeds'), where('uid', '==', uidA), where('profileId', '==', 'default'))), 'allow');
await check('listing other links denied', getDocs(collection(asB, 'schedule_feeds')), 'deny');
await check('owner cannot rewrite a link', setDoc(doc(asA, `schedule_feeds/${FEED}`), { uid: uidA, profileId: 'p2', createdAt: Date.now() }), 'deny');
await check('other user cannot delete the link', deleteDoc(doc(asB, `schedule_feeds/${FEED}`)), 'deny');
await check('owner can turn the link off', deleteDoc(doc(asA, `schedule_feeds/${FEED}`)), 'allow');

// 11b. Cloud backups: owner reads metadata only; nobody writes from a client.
await testEnv.withSecurityRulesDisabled(async (ctx) => {
  const adb = ctx.firestore();
  await setDoc(doc(adb, `users/${uidA}/backups/default_1`), { profileId: 'default', createdAt: 1 });
  await setDoc(doc(adb, `users/${uidA}/backups/default_1/chunks/0`), { i: 0 });
});
await check('owner can read backup metadata', getDoc(doc(asA, `users/${uidA}/backups/default_1`)), 'allow');
await check('other user cannot read backup metadata', getDoc(doc(asB, `users/${uidA}/backups/default_1`)), 'deny');
await check('owner cannot read backup chunks', getDoc(doc(asA, `users/${uidA}/backups/default_1/chunks/0`)), 'deny');
await check('owner cannot forge a backup', setDoc(doc(asA, `users/${uidA}/backups/default_2`), { profileId: 'default', createdAt: 2 }), 'deny');
await check('owner cannot delete a backup from the client', deleteDoc(doc(asA, `users/${uidA}/backups/default_1`)), 'deny');

// 12. Shared profiles (audit-followup session) — uidA owns a profile
// "profX", invites uidB to join it via a code, uidC is an uninvolved
// stranger throughout. Covers the full invite-redeem-join-leave lifecycle
// against the real emulator, not just individual rule branches in
// isolation, since the join step depends on a separate prior write
// (redeeming the invite) actually having committed first.
const uidC = 'userC';
const asC = testEnv.authenticatedContext(uidC).firestore();
const PROFILE_ID = 'profX';
const financeDocPath = `users/${uidA}/max_tracker/finance@${PROFILE_ID}`;
const sharedMembersPath = `users/${uidA}/max_tracker/shared_members@${PROFILE_ID}`;

await check('owner can create shared_members@profX for their own profile', setDoc(doc(asA, sharedMembersPath), { members: [uidA], updatedAt: Date.now() }), 'allow');
await check('owner can seed the shared profile\'s finance doc', setDoc(doc(asA, financeDocPath), { wallets: [], updatedAt: Date.now() }), 'allow');
await check('a non-member cannot read the shared profile\'s finance doc yet', getDoc(doc(asB, financeDocPath)), 'deny');

let expiresAt = Date.now() + 24 * 60 * 60 * 1000;
const CODE = 'TESTCODE1';
await check('owner can create an invite for profX', setDoc(doc(asA, `profile_invites/${CODE}`), { ownerUid: uidA, createdBy: uidA, profileId: PROFILE_ID, profileName: 'Сім\'я', createdAt: Date.now(), expiresAt, usedBy: null }), 'allow');
await check('invite profileId must be a plain id (it ends up in HTML and doc paths)', setDoc(doc(asA, 'profile_invites/BADID234'), { ownerUid: uidA, createdBy: uidA, profileId: 'x" onmouseover="1', profileName: 'x', createdAt: Date.now(), expiresAt, usedBy: null }), 'deny');
await check('owner cannot redeem their own invite', updateDoc(doc(asA, `profile_invites/${CODE}`), { usedBy: uidA }), 'deny');
await check('a stranger cannot self-add to shared_members without ever redeeming an invite', updateDoc(doc(asC, sharedMembersPath), { members: arrayUnion(uidC), updatedAt: Date.now(), lastJoinInviteCode: 'BOGUSCODE' }), 'deny');
await check('joiner cannot join shared_members before redeeming the invite (usedBy still null)', updateDoc(doc(asB, sharedMembersPath), { members: arrayUnion(uidB), updatedAt: Date.now(), lastJoinInviteCode: CODE }), 'deny');
await check('joiner cannot rename the invite while redeeming it', updateDoc(doc(asB, `profile_invites/${CODE}`), { usedBy: uidB, profileName: 'pwned' }), 'deny');
await check('joiner can redeem the invite (usedBy null -> self)', updateDoc(doc(asB, `profile_invites/${CODE}`), { usedBy: uidB, ownerUid: uidA, profileId: PROFILE_ID, createdBy: uidA, createdAt: (await getDoc(doc(asB, `profile_invites/${CODE}`))).data().createdAt, expiresAt }), 'allow');
await check('joiner cannot redeem the same invite twice', updateDoc(doc(asB, `profile_invites/${CODE}`), { usedBy: uidB }), 'deny');
await check('a stranger cannot reuse joiner\'s already-redeemed invite to also self-add', updateDoc(doc(asC, sharedMembersPath), { members: arrayUnion(uidC), updatedAt: Date.now(), lastJoinInviteCode: CODE }), 'deny');
await check('joiner can now join shared_members, referencing the redeemed invite', updateDoc(doc(asB, sharedMembersPath), { members: arrayUnion(uidB), updatedAt: Date.now(), lastJoinInviteCode: CODE }), 'allow');

await check('joiner can now read the shared profile\'s finance doc', getDoc(doc(asB, financeDocPath)), 'allow');
await check('joiner can now write the shared profile\'s finance doc', setDoc(doc(asB, financeDocPath), { wallets: [{ id: 'w1' }], updatedAt: Date.now() }), 'allow');
await check('joiner can read the shared profile\'s shifts doc', getDoc(doc(asB, `users/${uidA}/max_tracker/shifts@${PROFILE_ID}`)), 'allow');
await check('joiner can write the shared profile\'s debt doc', setDoc(doc(asB, `users/${uidA}/max_tracker/debt@${PROFILE_ID}`), { data: {}, updatedAt: Date.now() }), 'allow');
await check('joiner cannot delete the shared profile\'s finance doc (delete stays owner-only)', deleteDoc(doc(asB, financeDocPath)), 'deny');
await check('a stranger still cannot read the shared profile\'s finance doc', getDoc(doc(asC, financeDocPath)), 'deny');
await check('joiner cannot read the owner\'s unrelated profiles_meta', getDoc(doc(asB, `users/${uidA}/max_tracker/profiles_meta`)), 'deny');
await check('joiner cannot read the owner\'s unrelated backup_v2@profX', getDoc(doc(asB, `users/${uidA}/max_tracker/backup_v2@${PROFILE_ID}`)), 'deny');
// AUDIT_2026-11 A-07: the Monobank token stays with the owner even in a shared profile.
const monoSecretPath = `users/${uidA}/max_tracker/monobank_secret@${PROFILE_ID}`;
await check('owner can save the Monobank token of a shared profile', setDoc(doc(asA, monoSecretPath), { token: 'secret', updatedAt: Date.now() }), 'allow');
await check('owner can read their Monobank token', getDoc(doc(asA, monoSecretPath)), 'allow');
await check('an editor member cannot read the owner token', getDoc(doc(asB, monoSecretPath)), 'deny');
await check('an editor member cannot overwrite the owner token', setDoc(doc(asB, monoSecretPath), { token: 'mine', updatedAt: Date.now() }), 'deny');
await check('an editor member cannot delete the owner token', deleteDoc(doc(asB, monoSecretPath)), 'deny');
await check('a stranger cannot read the owner default Monobank token', getDoc(doc(asC, `users/${uidA}/max_tracker/monobank_secret`)), 'deny');

const sharedTxPath = `${financeDocPath}/transactions/tx1`;
await check('joiner can write a transaction under the shared profile', setDoc(doc(asB, sharedTxPath), { type: 'expense', amount: 42, date: '2026-07-16', category: 'Продукти' }), 'allow');
await check('joiner can read a transaction under the shared profile', getDoc(doc(asB, sharedTxPath)), 'allow');
await check('a stranger cannot read a transaction under the shared profile', getDoc(doc(asC, sharedTxPath)), 'deny');

await check('a member cannot remove someone else instead of themselves', updateDoc(doc(asB, sharedMembersPath), { members: arrayRemove(uidA), updatedAt: Date.now() }), 'deny');
await check('joiner can leave the shared profile (self-remove only)', updateDoc(doc(asB, sharedMembersPath), { members: arrayRemove(uidB), updatedAt: Date.now() }), 'allow');
await check('after leaving, joiner can no longer read the shared profile\'s finance doc', getDoc(doc(asB, financeDocPath)), 'deny');

// 13. Granular permissions (viewer vs editor role) — a later follow-up on
// shared profiles. Uses a fresh profile ("profY") and uidC as the joiner
// (uidC was only ever "a stranger" in the profX tests above, never a
// member), so this section's state doesn't interact with profX's.
const PROFILE_ID_Y = 'profY';
const financeDocPathY = `users/${uidA}/max_tracker/finance@${PROFILE_ID_Y}`;
const sharedMembersPathY = `users/${uidA}/max_tracker/shared_members@${PROFILE_ID_Y}`;
const CODE_Y = 'TESTCODE2';

await check('owner can create shared_members@profY', setDoc(doc(asA, sharedMembersPathY), { members: [uidA], updatedAt: Date.now() }), 'allow');
await check('owner can seed profY\'s finance doc', setDoc(doc(asA, financeDocPathY), { wallets: [], updatedAt: Date.now() }), 'allow');
let expiresAtY = Date.now() + 24 * 60 * 60 * 1000;
await check('owner can create an invite for profY', setDoc(doc(asA, `profile_invites/${CODE_Y}`), { ownerUid: uidA, createdBy: uidA, profileId: PROFILE_ID_Y, profileName: 'Viewer test', createdAt: Date.now(), expiresAt: expiresAtY, usedBy: null }), 'allow');
await check('uidC can redeem the profY invite', updateDoc(doc(asC, `profile_invites/${CODE_Y}`), { usedBy: uidC, ownerUid: uidA, profileId: PROFILE_ID_Y, createdBy: uidA, createdAt: (await getDoc(doc(asC, `profile_invites/${CODE_Y}`))).data().createdAt, expiresAt: expiresAtY }), 'allow');
await check('uidC can join shared_members@profY, referencing the redeemed invite', updateDoc(doc(asC, sharedMembersPathY), { members: arrayUnion(uidC), updatedAt: Date.now(), lastJoinInviteCode: CODE_Y }), 'allow');

// Freshly joined, before the owner sets any role — must default to editor
// (backward-compat: identical behavior to every profX test above, which
// never touched `roles` at all).
await check('a freshly-joined member with no roles entry defaults to editor (can write)', setDoc(doc(asC, financeDocPathY), { wallets: [{ id: 'w1' }], updatedAt: Date.now() }), 'allow');

await check('owner can downgrade uidC to viewer', updateDoc(doc(asA, sharedMembersPathY), { roles: { [uidC]: 'viewer' }, updatedAt: Date.now() }), 'allow');
await check('viewer can still read the finance doc', getDoc(doc(asC, financeDocPathY)), 'allow');
await check('viewer cannot write the finance doc', setDoc(doc(asC, financeDocPathY), { wallets: [{ id: 'w2' }], updatedAt: Date.now() }), 'deny');
await check('viewer cannot write the shifts doc', setDoc(doc(asC, `users/${uidA}/max_tracker/shifts@${PROFILE_ID_Y}`), { data: [], updatedAt: Date.now() }), 'deny');
await check('viewer can read shared_members@profY itself (to know their own role)', getDoc(doc(asC, sharedMembersPathY)), 'allow');

const viewerTxPath = `${financeDocPathY}/transactions/tx1`;
await check('owner can seed a transaction under profY', setDoc(doc(asA, viewerTxPath), { type: 'expense', amount: 10, date: '2026-07-18', category: 'Тест' }), 'allow');
await check('viewer can read a transaction under profY', getDoc(doc(asC, viewerTxPath)), 'allow');
await check('viewer cannot create a transaction under profY', setDoc(doc(asC, `${financeDocPathY}/transactions/tx2`), { type: 'expense', amount: 5, date: '2026-07-18', category: 'Тест' }), 'deny');
await check('viewer cannot delete a transaction under profY', deleteDoc(doc(asC, viewerTxPath)), 'deny');

await check('viewer can still leave the profile despite being read-only', updateDoc(doc(asC, sharedMembersPathY), { members: arrayRemove(uidC), updatedAt: Date.now() }), 'allow');
await check('after leaving, former viewer can no longer read profY\'s finance doc', getDoc(doc(asC, financeDocPathY)), 'deny');

// AUDIT_2026-10 P2-02: leave -> rejoin must not turn a viewer back into an editor.
await check('ex-viewer cannot rewrite roles while rejoining', updateDoc(doc(asC, sharedMembersPathY), { members: arrayUnion(uidC), roles: { [uidC]: 'editor' }, updatedAt: Date.now(), lastJoinInviteCode: CODE_Y }), 'deny');
await check('ex-viewer can rejoin with their still-valid invite', updateDoc(doc(asC, sharedMembersPathY), { members: arrayUnion(uidC), updatedAt: Date.now(), lastJoinInviteCode: CODE_Y }), 'allow');
await check('rejoined ex-viewer is still a viewer (cannot write finance)', setDoc(doc(asC, financeDocPathY), { wallets: [{ id: 'w3' }], updatedAt: Date.now() }), 'deny');
await check('rejoined viewer cannot strip their own role while leaving', updateDoc(doc(asC, sharedMembersPathY), { members: arrayRemove(uidC), roles: {}, updatedAt: Date.now() }), 'deny');
await check('rejoined viewer can leave again', updateDoc(doc(asC, sharedMembersPathY), { members: arrayRemove(uidC), updatedAt: Date.now() }), 'allow');
// Owner removal (BE-02): the removed member's already-redeemed invite stops being a way back in.
await check('ex-viewer rejoins once more (invite still valid)', updateDoc(doc(asC, sharedMembersPathY), { members: arrayUnion(uidC), updatedAt: Date.now(), lastJoinInviteCode: CODE_Y }), 'allow');
await check('owner can remove the member and stamp removedAt', updateDoc(doc(asA, sharedMembersPathY), { members: arrayRemove(uidC), removedAt: { [uidC]: Date.now() }, updatedAt: Date.now() }), 'allow');
await check('removed member can no longer read the shared finance doc', getDoc(doc(asC, financeDocPathY)), 'deny');
await check('removed member cannot rejoin with the invite they redeemed before removal', updateDoc(doc(asC, sharedMembersPathY), { members: arrayUnion(uidC), updatedAt: Date.now(), lastJoinInviteCode: CODE_Y }), 'deny');
await testEnv.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), `profile_invites/${CODE_Y}`), { expiresAt: Date.now() - 1000 }));
await check('an expired (already-redeemed) invite is no re-entry ticket', updateDoc(doc(asC, sharedMembersPathY), { members: arrayUnion(uidC), updatedAt: Date.now(), lastJoinInviteCode: CODE_Y }), 'deny');

// AUDIT_2026-10 P2-01: invite codes are readable by exact id only, never listable.
await check('a signed-in stranger cannot list profile_invites', getDocs(collection(asB, 'profile_invites')), 'deny');
await check('a signed-in user can still get an invite by its exact code', getDoc(doc(asB, `profile_invites/${CODE_Y}`)), 'allow');

console.log(`\n${passed} passed, ${failed} failed`);
await testEnv.cleanup();
if (failed > 0) process.exit(1);
