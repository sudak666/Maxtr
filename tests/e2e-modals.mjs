// E2E test for the generic "settings manager" modal close wiring
// (closeManagers(), see js/settings-managers.js) — same stubbed-Firebase
// Playwright recipe as tests/smoke.mjs. Added after a real bug was caught by
// manual testing while converting inline onclick="" handlers to
// addEventListener wiring: a single delegated document click listener
// registered on the bubble phase silently never fired for in-card
// "Готово"/"Скасувати" buttons, because every .modal-card has its own
// onclick="event.stopPropagation()" (needed so a click inside the card
// doesn't also match the backdrop-close check) — which also blocks bubble
// propagation from ever reaching a document-level listener. The button
// looked fine, produced no console error, and simply did nothing. Fixed by
// registering the delegated listener on the capture phase instead. This
// test locks in all three behaviors so that fix (or the next person's
// modal-related change) can't regress silently again:
//
//   node tests/e2e-modals.mjs
import fs from 'node:fs';
import path from 'node:path';
import { spawn, execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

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
const PORT = 8894;
const SANDBOX_CHROMIUM_PATH = '/opt/pw-browsers/chromium';
const CHROMIUM_PATH = fs.existsSync(SANDBOX_CHROMIUM_PATH) ? SANDBOX_CHROMIUM_PATH : undefined;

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
export function onAuthStateChanged(auth, cb){ Promise.resolve().then(()=>cb({uid:'e2e-modals-uid', email:'e2e-modals@example.com'})); return ()=>{}; }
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
    page.on('pageerror', (err) => pageErrors.push(err.message));

    await page.route('**/firebasejs/**firebase-app.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_APP }));
    await page.route('**/firebasejs/**firebase-app-check.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_APP_CHECK }));
    await page.route('**/firebasejs/**firebase-firestore.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_FIRESTORE }));
    await page.route('**/firebasejs/**firebase-auth.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_AUTH }));
    await page.route('**/firebasejs/**firebase-messaging.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_MESSAGING }));

    await page.goto(`http://localhost:${PORT}/index.html`, { waitUntil: 'networkidle' });
    await page.waitForTimeout(1500);
    await page.evaluate(() => window.finishOnboarding && window.finishOnboarding());
    await page.click('#btn-settings');
    await page.waitForTimeout(300);

    // ── in-card "Готово" button (data-close-modal) closes the modal ──
    await page.evaluate(() => window.openWalletsManager && window.openWalletsManager());
    await page.waitForSelector('#wallets-modal', { state: 'visible' });
    await page.click('#wallets-modal [data-close-modal]');
    await page.waitForSelector('#wallets-modal', { state: 'hidden' });
    console.log('[ok] in-card "Готово" (data-close-modal) button closes the modal');

    // ── clicking inside the card body (not on data-close-modal) does NOT close it ──
    await page.evaluate(() => window.openWalletsManager && window.openWalletsManager());
    await page.waitForSelector('#wallets-modal', { state: 'visible' });
    await page.click('#wallets-modal .modal-card-body', { position: { x: 10, y: 10 }, force: true });
    await page.waitForTimeout(200);
    if (!(await page.isVisible('#wallets-modal'))) throw new Error('modal closed after clicking inside the card body — should only close via the backdrop or a data-close-modal button');
    console.log('[ok] clicking inside the modal card body leaves it open');

    // ── clicking the backdrop closes the modal ──
    await page.click('#wallets-modal', { position: { x: 5, y: 5 } });
    await page.waitForSelector('#wallets-modal', { state: 'hidden' });
    console.log('[ok] clicking the modal-overlay backdrop closes the modal');

    // ── setupModalAccessibility() (js/settings-managers.js): Escape closes
    // the topmost modal, focus lands inside the card on open, Tab is
    // trapped within the card, and focus returns to the triggering element
    // on close. Verifies the generic MutationObserver-based wiring, not any
    // one modal's own bespoke logic — see CLAUDE.md's Firebase-data-model-
    // adjacent UI notes for how this differs from closeManagers()'s id list. ──
    await page.focus('#btn-settings');
    await page.evaluate(() => window.openWalletsManager && window.openWalletsManager());
    await page.waitForSelector('#wallets-modal', { state: 'visible' });
    await page.waitForTimeout(50); // the initial-focus setTimeout(...,0) in setupModalAccessibility()

    const focusedInsideCard = await page.evaluate(() => !!document.activeElement?.closest('#wallets-modal .modal-card'));
    if (!focusedInsideCard) throw new Error('expected focus to land inside the modal card on open');
    console.log('[ok] opening a modal moves focus inside its card');

    // aria-labelledby wiring: a screen reader announcing this dialog should
    // get its real visible title (the "Гаманці" .modal-date text), not a
    // bare unnamed "dialog" role.
    const a11yLabel = await page.evaluate(() => {
      const card = document.querySelector('#wallets-modal .modal-card');
      const labelledby = card?.getAttribute('aria-labelledby');
      const labelEl = labelledby ? document.getElementById(labelledby) : null;
      return { role: card?.getAttribute('role'), ariaModal: card?.getAttribute('aria-modal'), labelText: labelEl?.textContent };
    });
    if (a11yLabel.role !== 'dialog' || a11yLabel.ariaModal !== 'true') throw new Error(`expected role="dialog" aria-modal="true" on the modal card, got ${JSON.stringify(a11yLabel)}`);
    if (!a11yLabel.labelText || !a11yLabel.labelText.trim()) throw new Error(`expected aria-labelledby to point at a real title element with text, got ${JSON.stringify(a11yLabel)}`);
    console.log('[ok] the modal card has role="dialog"/aria-modal="true" and aria-labelledby pointing at its visible title');

    await page.keyboard.press('Escape');
    await page.waitForSelector('#wallets-modal', { state: 'hidden' });
    console.log('[ok] pressing Escape closes the topmost open modal');

    const focusReturnedToTrigger = await page.evaluate(() => document.activeElement?.id === 'btn-settings');
    if (!focusReturnedToTrigger) throw new Error(`expected focus to return to #btn-settings after Escape-closing the modal, got #${await page.evaluate(() => document.activeElement?.id)}`);
    console.log('[ok] closing a modal (via Escape) returns focus to the element that triggered it');

    // Focus trap: Tab from the last focusable element in the card wraps
    // back to the first, instead of escaping the modal.
    await page.evaluate(() => window.openWalletsManager && window.openWalletsManager());
    await page.waitForSelector('#wallets-modal', { state: 'visible' });
    await page.waitForTimeout(50);
    // A sheet focuses its card on open (no ring on its first control), so the
    // first focusable element is read from the card, not from activeElement.
    const firstFocusableId = await page.evaluate(() => {
      const card = document.querySelector('#wallets-modal .modal-card');
      const items = Array.from(card.querySelectorAll('a[href],button:not([disabled]),input:not([disabled]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])')).filter((el) => el.offsetParent !== null);
      const first = items[0];
      items[items.length - 1].focus();
      return first.id || first.className;
    });
    await page.keyboard.press('Tab');
    const wrappedToFirst = await page.evaluate((firstId) => {
      const active = document.activeElement;
      return !!active?.closest('#wallets-modal .modal-card') && (active.id === firstId || active.className === firstId);
    }, firstFocusableId);
    if (!wrappedToFirst) throw new Error('expected Tab from the last focusable element to wrap back to the first, staying inside the modal card');
    console.log('[ok] Tab from the last focusable element in an open modal wraps back to the first (focus trap)');
    await page.keyboard.press('Escape');
    await page.waitForSelector('#wallets-modal', { state: 'hidden' });

    // New wallet: a form over the manager, nothing is saved until confirmed.
    await page.evaluate(() => window.openWalletsManager && window.openWalletsManager());
    await page.waitForSelector('#wallets-modal', { state: 'visible' });
    const walletCount = () => page.locator('#wallets-list .mgr-row').count();
    const walletsBefore = await walletCount();
    await page.click('[data-action="add-wallet"]');
    await page.waitForSelector('#wallet-create-modal', { state: 'visible' });
    if (!(await page.isDisabled('#wallet-create-ok'))) throw new Error('expected «Додати» to stay disabled until the wallet has a name');
    await page.click('[data-action="close-wallet-create"]');
    await page.waitForSelector('#wallet-create-modal', { state: 'hidden' });
    if (!(await page.isVisible('#wallets-modal'))) throw new Error('cancelling the create form must leave the wallets manager open');
    if (await walletCount() !== walletsBefore) throw new Error('cancelling the create form must not create a wallet');
    console.log('[ok] cancelling the new-wallet form creates nothing and keeps the manager open');

    await page.click('[data-action="add-wallet"]');
    // Wait for the form to open: filling before it does raced its own reset
    // of the fields (flaked once on CI's dist-smoke run).
    await page.waitForSelector('#wallet-create-modal', { state: 'visible' });
    await page.fill('#wallet-create-name', 'Депозит тест');
    await page.fill('#wallet-create-opening', '1500');
    await page.selectOption('#wallet-create-kind', 'deposit', { force: true });
    await page.click('#wallet-create-ok');
    await page.waitForSelector('#wallet-create-modal', { state: 'hidden' });
    if (await walletCount() !== walletsBefore + 1) throw new Error('expected confirming the form to add one wallet');
    const lastRow = page.locator('#wallets-list .mgr-row').last();
    if (await lastRow.locator('.mgr-name-inline').inputValue() !== 'Депозит тест') throw new Error('new wallet has the wrong name');
    if (await lastRow.locator('.wallet-hint').count() !== 1) throw new Error('expected the daily-allowance hint on a deposit wallet');
    if (await page.locator('#wallets-list .mgr-row').first().locator('input').count() !== 0) throw new Error('other wallets should stay collapsed rows');
    await page.click('#wallets-list .mgr-row >> nth=0 >> .wallet-row-body');
    if (await page.locator('#wallets-list .mgr-row').first().locator('.wallet-hint').count() !== 0) throw new Error('the hint must not show on a card wallet');
    if (await lastRow.locator('input').count() !== 0) throw new Error('opening one wallet should close the other');
    console.log('[ok] confirming the new-wallet form saves name, kind and shows the hint only for deposit/credit');
    await page.keyboard.press('Escape');
    await page.waitForSelector('#wallets-modal', { state: 'hidden' });

    if (pageErrors.length) throw new Error(`uncaught page errors during modal flow: ${pageErrors.join(' | ')}`);
    console.log('[ok] no uncaught page errors during the modal open/close flow');
  } finally {
    await browser.close();
    server.kill();
  }

  console.log('\nE2E MODALS TEST PASSED');
}

main().catch((err) => {
  console.error('\nE2E MODALS TEST FAILED:', err.message);
  process.exitCode = 1;
});
