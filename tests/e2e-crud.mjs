// E2E CRUD test for the Finance tab's transaction form — create, edit, and
// delete a transaction through the real UI (not just unit-level helpers),
// against the same stubbed-Firebase Playwright recipe as tests/smoke.mjs
// (see that file's header and CLAUDE.md's "Verify a change" section for why
// this approach works without network access or real credentials). Added
// specifically because the smoke test only asserts that tabs render with no
// console errors — it never exercises the actual add/edit/delete flow, so a
// regression there (e.g. a broken onclick wiring, a modal that won't close)
// would ship unnoticed. Run with:
//
//   node tests/e2e-crud.mjs
import fs from 'node:fs';
import path from 'node:path';
import { spawn, execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

// Same global-install resolution as tests/smoke.mjs — see that file's header
// comment for why this can't be a bare `import ... from 'playwright'`.
function resolveGlobalPlaywrightPath() {
  const sandboxPath = '/opt/node22/lib/node_modules/playwright/index.mjs';
  if (fs.existsSync(sandboxPath)) return sandboxPath;
  const globalRoot = execFileSync('npm', ['root', '-g'], { encoding: 'utf8' }).trim();
  const globalPath = path.join(globalRoot, 'playwright', 'index.mjs');
  if (fs.existsSync(globalPath)) return globalPath;
  throw new Error(`could not locate a global playwright install (checked ${sandboxPath} and ${globalPath})`);
}

const { chromium } = await import(resolveGlobalPlaywrightPath());

const ROOT = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const PORT = 8898;
const SANDBOX_CHROMIUM_PATH = '/opt/pw-browsers/chromium';
const CHROMIUM_PATH = fs.existsSync(SANDBOX_CHROMIUM_PATH) ? SANDBOX_CHROMIUM_PATH : undefined;

// Same stubs as tests/smoke.mjs (kept separate per-file rather than shared,
// matching how firestore-rules.mjs/smoke.mjs are each self-contained here).
const STUB_APP = `export function initializeApp(cfg){ return {}; }`;
const STUB_APP_CHECK = `export function initializeAppCheck(){ return {}; } export class ReCaptchaEnterpriseProvider{ constructor(){} }`;
// A real (if minimal) path-keyed in-memory store, not just no-ops — needed
// once collection()/getDocs()/writeBatch() exist (added for the
// transactions-subcollection migration, see CLAUDE.md's Firebase data
// model section) so a getDocs() on a collection a prior setDoc() wrote into
// actually returns something, rather than every Firestore call being an
// inert stub. Module-scoped _docs resets on every fresh page load (this
// module string is re-evaluated per navigation), so there's no cross-test
// leakage.
const STUB_FIRESTORE = `
const _docs = new Map();
globalThis.__stubFirestoreDocs = _docs;
let _ignoreUndefinedProperties = false;
function _assertNoUndefinedFields(data, path){
  if (data === undefined) throw new Error('Function setDoc() called with invalid data. Unsupported field value: undefined (found in field ' + JSON.stringify(path || '(root)') + ')');
  if (data === null || typeof data !== 'object') return;
  if (Array.isArray(data)) { data.forEach((v, i) => _assertNoUndefinedFields(v, (path ? path + '.' : '') + i)); return; }
  for (const k of Object.keys(data)) _assertNoUndefinedFields(data[k], (path ? path + '.' : '') + k);
}
export function getFirestore(){ return {}; }
export function initializeFirestore(app, settings){ _ignoreUndefinedProperties = !!(settings && settings.ignoreUndefinedProperties); return {}; }
export function doc(parent, ...rest){
  if (parent && parent.path !== undefined) return { path: parent.path + '/' + rest[0] };
  return { path: rest.join('/') };
}
export function collection(parent, name){
  const base = parent && parent.path !== undefined ? parent.path : '';
  return { path: (base ? base + '/' : '') + name };
}
export async function getDoc(ref){
  const d = _docs.get(ref.path);
  return { exists: () => d !== undefined, data: () => d };
}
export async function setDoc(ref, data){ if (!_ignoreUndefinedProperties) _assertNoUndefinedFields(data); _docs.set(ref.path, data); }
export async function deleteDoc(ref){ _docs.delete(ref.path); }
export async function getDocs(ref){
  const prefix = ref.path + '/';
  const items = [];
  for (const [k, v] of _docs) {
    if (k.startsWith(prefix) && !k.slice(prefix.length).includes('/')) items.push({ id: k.slice(prefix.length), data: () => v });
  }
  return { docs: items, forEach(fn){ items.forEach(fn); }, empty: items.length === 0, size: items.length };
}
export function writeBatch(){
  const ops = [];
  return {
    set(ref, data){ if (!_ignoreUndefinedProperties) _assertNoUndefinedFields(data); ops.push(() => _docs.set(ref.path, data)); },
    delete(ref){ ops.push(() => _docs.delete(ref.path)); },
    async commit(){ ops.forEach((fn) => fn()); },
  };
}

export async function runTransaction(db, fn){ const ops = []; const result = await fn({ get: (ref) => getDoc(ref), set(ref, data, opts){ ops.push(() => setDoc(ref, data, opts)); }, update(ref, data){ ops.push(() => updateDoc(ref, data)); } }); for (const op of ops) await op(); return result; }
export async function updateDoc(ref, data){
  const existing = _docs.get(ref.path) || {};
  const merged = { ...existing };
  for (const k in data) {
    const v = data[k];
    if (v && v.__isArrayUnion) {
      const arr = Array.isArray(merged[k]) ? merged[k].slice() : [];
      v.items.forEach((item) => { if (!arr.includes(item)) arr.push(item); });
      merged[k] = arr;
    } else if (v && v.__isArrayRemove) {
      const arr = Array.isArray(merged[k]) ? merged[k].slice() : [];
      merged[k] = arr.filter((item) => !v.items.includes(item));
    } else if (k.includes('.')) {
      // Dotted field path, like real updateDoc: replaces one nested key.
      const parts = k.split('.');
      merged[parts[0]] = { ...(merged[parts[0]] || {}) };
      let o = merged[parts[0]];
      parts.slice(1, -1).forEach((p) => { o[p] = { ...(o[p] || {}) }; o = o[p]; });
      if (v && v.__isDeleteField) delete o[parts[parts.length - 1]]; else o[parts[parts.length - 1]] = v;
    } else if (v && v.__isDeleteField) {
      delete merged[k];
    } else {
      merged[k] = v;
    }
  }
  _docs.set(ref.path, merged);
}
export function arrayUnion(...items){ return { __isArrayUnion: true, items }; }
export function arrayRemove(...items){ return { __isArrayRemove: true, items }; }
export function deleteField(){ return { __isDeleteField: true }; }
`;
const STUB_AUTH = `
export function getAuth(){ return {}; }
export function onAuthStateChanged(auth, cb){ Promise.resolve().then(()=>cb({uid:'e2e-test-uid', email:'e2e@example.com'})); return ()=>{}; }
export async function signOut(){ return; }
export async function deleteUser(){ return; }
export async function createUserWithEmailAndPassword(){ throw new Error('stub'); }
export async function signInWithEmailAndPassword(){ throw new Error('stub'); }
export class GoogleAuthProvider{}
export async function signInWithPopup(){ throw new Error('stub'); }
export async function signInWithRedirect(){ throw new Error('stub'); }
export async function getRedirectResult(){ return null; }
export async function sendPasswordResetEmail(){ return; }
export class EmailAuthProvider{ static credential(){ return {}; } }
export async function reauthenticateWithCredential(){ return; }
export async function reauthenticateWithPopup(){ return; }
export class RecaptchaVerifier{ constructor(){} render(){ return Promise.resolve(1); } clear(){} }
export async function signInWithPhoneNumber(){ return { confirm: async () => ({}) }; }
export async function linkWithPhoneNumber(){ return { confirm: async () => ({}) }; }
export async function unlink(){ return; }
`;
const STUB_MESSAGING = `
export function getMessaging(){ return {}; }
export async function getToken(){ return 'fake-token'; }
export async function deleteToken(){ return true; }
export function onMessage(){ return () => {}; }
export async function isSupported(){ return true; }
`;

async function main() {
  const server = spawn(process.platform === 'win32' ? 'python' : 'python3', ['-m', 'http.server', String(PORT), '--directory', ROOT], { stdio: 'ignore' });
  await new Promise((r) => setTimeout(r, 500));

  // Without this, Windows Hello makes the page offer biometric unlock over everything (audit A-10).
  const browser = await chromium.launch({ ...(CHROMIUM_PATH ? { executablePath: CHROMIUM_PATH } : {}), args: ['--disable-features=WebAuthenticationUseNativeWinApi'] });
  try {
    const page = await browser.newPage({ viewport: { width: 390, height: 844 } });
    const pageErrors = [];
    const consoleErrors = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));
    // Catches errors the app itself swallows via .catch(e=>{console.error(e);...})
    // (e.g. a failed Firestore write) — these never reach 'pageerror' since
    // they're a handled rejection, not an uncaught exception, but they're
    // exactly the class of regression this test exists to catch (see the
    // 2026-07-23 "transaction saves broken with no subcategory" incident,
    // which this check alone would have caught before it reached production).
    page.on('console', (msg) => { if (msg.type() === 'error') consoleErrors.push(msg.text()); });

    await page.route('**/firebasejs/**firebase-app.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_APP }));
    await page.route('**/firebasejs/**firebase-app-check.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_APP_CHECK }));
    await page.route('**/firebasejs/**firebase-firestore.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_FIRESTORE }));
    await page.route('**/firebasejs/**firebase-auth.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_AUTH }));
    await page.route('**/firebasejs/**firebase-messaging.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_MESSAGING }));
    // js/app-init.js's init() unconditionally fires maybeAutoUpdateRates()
    // and maybeRefreshCryptoTop() on cold start - this sandbox's own network
    // blocks these domains outright (fails fast), but a real CI runner has
    // actual internet access, where a slow/hanging live fetch can push
    // page.goto's networkidle wait past the 30s timeout. Same fix already
    // applied to tests/smoke.mjs and tests/fx-widget-rates.mjs earlier this
    // session - block deterministically rather than depending on either
    // environment's real (and differently-timed) network behavior.
    await page.route('**bank.gov.ua**', (r) => r.abort());
    await page.route('**allorigins.win**', (r) => r.abort());
    await page.route('**api.coingecko.com**', (r) => r.abort());

    await page.goto(`http://localhost:${PORT}/index.html`, { waitUntil: 'networkidle' });
    await page.waitForTimeout(1500);
    await page.evaluate(() => window.finishOnboarding && window.finishOnboarding());
    await page.click('#nav-finance');
    await page.waitForTimeout(300);

    const marker = `e2e-tx-${Date.now()}`;

    // ── CREATE ──
    await page.click('.fin-fab');
    await page.waitForSelector('#tx-form-modal', { state: 'visible' });
    await page.fill('#fin-amount', '1234.56');
    // The comment folds under «Коментар, мітки» on a phone-width form.
    if (await page.locator('#fin-more-btn').isVisible()) await page.click('#fin-more-btn');
    await page.fill('#fin-comment', marker);
    await page.click('#fin-submit-btn');
    await page.waitForSelector('#tx-form-modal', { state: 'hidden' });

    let row = page.locator('.tx-item', { hasText: marker });
    if ((await row.count()) !== 1) throw new Error(`expected exactly 1 transaction row with marker "${marker}" after create, found ${await row.count()}`);
    const amountAfterCreate = await row.locator('.tx-amount').textContent();
    if (!amountAfterCreate.includes('234,56') && !amountAfterCreate.includes('234.56')) {
      throw new Error(`created transaction shows unexpected amount: "${amountAfterCreate}"`);
    }
    console.log('[ok] create: new transaction appears in the list with the entered amount');

    // A field only Android writes (Monobank merge) appears on the doc after
    // this tab loaded it; the PWA edit below must not drop it.
    const txPath = await page.evaluate((m) => {
      for (const [k, v] of globalThis.__stubFirestoreDocs) {
        if (k.includes('/transactions/') && v && String(v.comment || '').includes(m)) { v.monobankId = 'mono-123'; return k; }
      }
      return null;
    }, marker);
    if (!txPath) throw new Error('created transaction doc not found in the Firestore stub');

    // ── EDIT ── (tapping the row itself opens edit - the dedicated pencil
    // button was removed, see index.html's tx-item-inner/swipe-to-delete note)
    await row.click();
    await page.waitForSelector('#tx-form-modal', { state: 'visible' });
    const amountField = page.locator('#fin-amount');
    const prefilled = await amountField.inputValue();
    if (prefilled !== '1234.56') throw new Error(`edit form did not prefill the existing amount, got "${prefilled}"`);
    await amountField.fill('999.99');
    await page.click('#fin-submit-btn');
    await page.waitForSelector('#tx-form-modal', { state: 'hidden' });

    row = page.locator('.tx-item', { hasText: marker });
    if ((await row.count()) !== 1) throw new Error(`expected exactly 1 transaction row with marker "${marker}" after edit, found ${await row.count()}`);
    const amountAfterEdit = await row.locator('.tx-amount').textContent();
    if (!amountAfterEdit.includes('999,99') && !amountAfterEdit.includes('999.99')) {
      throw new Error(`edited transaction shows unexpected amount: "${amountAfterEdit}"`);
    }
    console.log('[ok] edit: transaction amount updates in place and the row count stays at 1');
    const afterEdit = await page.evaluate((p) => globalThis.__stubFirestoreDocs.get(p), txPath);
    if (!afterEdit || afterEdit.amount !== 999.99) throw new Error(`edit did not reach Firestore: ${JSON.stringify(afterEdit)}`);
    if (afterEdit.monobankId !== 'mono-123') throw new Error('edit dropped a field the PWA does not know (monobankId)');
    console.log('[ok] edit: only form fields are written, an Android-only field survives');

    // ── DELETE ── (the delete button lives behind a swipe-to-reveal panel
    // now; a real touch swipe is dispatched in tests/tx-swipe-delete.mjs -
    // here, hovering reveals it via CSS :hover exactly like a mouse user
    // would see, which is enough for this test's own CRUD-flow purpose)
    await row.hover();
    await row.locator('.tx-swipe-delete').click();
    await page.waitForSelector('#ui-dialog', { state: 'visible' });
    await page.waitForTimeout(50); // the initial-focus setTimeout(...,0) in setupModalAccessibility()

    // #ui-dialog (uiConfirm/uiPrompt) uses .dlg-card, not .modal-card — a
    // real gap the generic modal-accessibility wiring in
    // setupModalAccessibility() (js/settings-managers.js) missed at first:
    // it gave .dlg-card role="dialog"/aria-modal="true" without also
    // moving focus into it or including it in the Tab focus trap, so
    // assistive tech announced it as modal while keyboard focus could
    // still escape to the page behind it.
    const dlgFocusedInside = await page.evaluate(() => !!document.activeElement?.closest('#ui-dialog .dlg-card'));
    if (!dlgFocusedInside) throw new Error('expected focus to land inside #ui-dialog\'s .dlg-card on open');
    const dlgFirstFocusableId = await page.evaluate(() => document.activeElement?.id);
    await page.keyboard.press('Tab');
    const dlgStillTrapped = await page.evaluate(() => !!document.activeElement?.closest('#ui-dialog .dlg-card'));
    if (!dlgStillTrapped) throw new Error(`expected Tab to stay trapped inside #ui-dialog's .dlg-card, focus left to #${await page.evaluate(() => document.activeElement?.id)}`);
    console.log(`[ok] #ui-dialog gets the same focus-on-open + Tab-trap as .modal-card dialogs (started at #${dlgFirstFocusableId})`);

    await page.click('#ui-dlg-ok');
    await page.waitForSelector('#ui-dialog', { state: 'hidden' });
    await page.waitForTimeout(200);

    row = page.locator('.tx-item', { hasText: marker });
    if ((await row.count()) !== 0) throw new Error(`expected the transaction row to be gone after delete, found ${await row.count()}`);
    console.log('[ok] delete: confirming the dialog removes the transaction from the list');

    // ── CATEGORY RENAME ── an income category that shares its name with an
    // expense one must not take that one's limit; its own auto-rule follows
    // (audit 2026-12-22, MON-3/MON-4).
    await page.evaluate(() => {
      const s = window.__RYTM_TEST_HOOKS__.AppState;
      for (const t of ['income', 'expense']) if (!s.categories[t].includes('Інше')) s.categories[t].push('Інше');
      s.budgets['Інше'] = 500;
      s.autoRules.push({ id: 'rule_e2e', type: 'income', keyword: 'x', category: 'Інше' });
      const act = (action, data = {}) => {
        const b = document.createElement('button');
        Object.assign(b.dataset, { action, ...data });
        document.body.append(b); b.click(); b.remove();
      };
      act('open-categories-manager');
      act('set-cat-mgr-type', { type: 'income' });
      act('open-cat-action-menu', { idx: String(s.categories.income.indexOf('Інше')) });
      act('cat-action-edit');
    });
    await page.waitForSelector('#ui-dialog', { state: 'visible' });
    await page.fill('#ui-dlg-input', 'Різне e2e');
    await page.click('#ui-dlg-ok');
    await page.waitForTimeout(200);
    const renamed = await page.evaluate(() => {
      const s = window.__RYTM_TEST_HOOKS__.AppState;
      return { income: s.categories.income.includes('Різне e2e'), expense: s.categories.expense.includes('Інше'), limit: s.budgets['Інше'], moved: s.budgets['Різне e2e'], rule: s.autoRules.find((r) => r.id === 'rule_e2e').category };
    });
    if (!renamed.income || !renamed.expense || renamed.limit !== 500 || renamed.moved !== undefined || renamed.rule !== 'Різне e2e') {
      throw new Error(`income category rename: ${JSON.stringify(renamed)}`);
    }
    console.log('[ok] category rename: the expense namesake keeps its limit, the auto-rule follows');

    // ── SHIFT DAYS ── a save writes only the days this tab changed, so a day
    // another device set after this tab loaded survives (it used to be
    // dropped with the whole `data` map).
    const days = await page.evaluate(async () => {
      const h = window.__RYTM_TEST_HOOKS__;
      const shiftsDoc = () => [...globalThis.__stubFirestoreDocs].find(([k]) => k.endsWith('/max_tracker/shifts'));
      h.AppState.shifts['2026-12-04'] = ['st_day'];
      h.scheduleSave(); await h.flushPendingSave();
      const [path, d] = shiftsDoc() || [];
      if (!path) return { error: 'no shifts doc after first save' };
      globalThis.__stubFirestoreDocs.set(path, { ...d, data: { ...(d.data || {}), '2026-12-07': ['st_night'] } });
      delete h.AppState.shifts['2026-12-04'];
      h.AppState.shifts['2026-12-05'] = ['st_off'];
      h.scheduleSave(); await h.flushPendingSave();
      return shiftsDoc()[1].data;
    });
    if (days.error) throw new Error(days.error);
    const want = { '2026-12-05': ['st_off'], '2026-12-07': ['st_night'] };
    if (JSON.stringify(days, Object.keys(days).sort()) !== JSON.stringify(want)) throw new Error(`shift days after save: ${JSON.stringify(days)}`);
    console.log('[ok] shift days: only changed days are written, a day set elsewhere survives, a cleared day is removed');

    // ── LOANS ── an old whole-array debt doc moves to the per-loan map on
    // load; afterwards a save writes only the loans/payments this tab changed,
    // so a payment another device added meanwhile survives.
    const loans = await page.evaluate(async () => {
      const h = window.__RYTM_TEST_HOOKS__;
      const docs = globalThis.__stubFirestoreDocs;
      const debtEntry = () => [...docs].find(([k]) => k.endsWith('/max_tracker/debt'));
      const debtPath = [...docs.keys()].find((k) => k.endsWith('/max_tracker/shifts')).replace(/shifts$/, 'debt');
      docs.set(debtPath, { updatedAt: 1, data: { currentDebtId: 1, debts: [
        { id: 1, name: 'Банк', currency: 'UAH', startAmount: 1000, entries: [{ id: 10, amount: '100', balance: 900, date: '2026-12-01' }] },
        { id: 2, name: 'Роман', currency: 'USD', startAmount: 500, entries: [] },
      ] } });
      await h.fbLoadNow();
      const migrated = JSON.parse(JSON.stringify(debtEntry()[1]));
      const d = debtEntry()[1];
      d.debts['1'].entries['11'] = { id: 11, amount: '50', balance: 850, date: '2026-12-02' };
      const loan = h.AppState.debts.find((x) => x.id === 1);
      loan.entries.push({ id: 12, amount: '25', balance: 875, date: '2026-12-03' });
      h.AppState.debts = h.AppState.debts.filter((x) => x.id !== 2);
      h.scheduleSave(); await h.flushPendingSave();
      return { migrated, after: debtEntry()[1] };
    });
    if (!loans.migrated.debts || Object.keys(loans.migrated.debts).sort().join() !== '1,2' || !loans.migrated.debts['1'].entries['10']) {
      throw new Error(`old debt doc not moved to the per-loan map: ${JSON.stringify(loans.migrated)}`);
    }
    if (Object.keys(loans.after.debts).join() !== '1') throw new Error(`deleted loan still in the map: ${JSON.stringify(Object.keys(loans.after.debts))}`);
    if (Object.keys(loans.after.debts['1'].entries).sort().join() !== '10,11,12') throw new Error(`payments after save: ${JSON.stringify(loans.after.debts['1'].entries)}`);
    if (!Array.isArray(loans.after.data?.debts) || loans.after.data.debts.length !== 1) throw new Error('old-shape `data` mirror not kept for older apps');
    console.log('[ok] loans: old doc moved to per-loan map; a payment added elsewhere survives a save, a deleted loan is removed');

    if (pageErrors.length) throw new Error(`uncaught page errors during CRUD flow: ${pageErrors.join(' | ')}`);
    const realConsoleErrors = consoleErrors.filter((e) => !/live rates fetch failed|net::ERR_/.test(e));
    if (realConsoleErrors.length) throw new Error(`console errors during CRUD flow (a caught-but-real failure, e.g. a rejected Firestore write): ${realConsoleErrors.join(' | ')}`);
    console.log('[ok] no uncaught page errors or console errors during the full create/edit/delete flow');
  } finally {
    await browser.close();
    server.kill();
  }

  console.log('\nE2E CRUD TEST PASSED');
}

main().catch((err) => {
  console.error('\nE2E CRUD TEST FAILED:', err.message);
  process.exitCode = 1;
});
