// A recurring income is expected, not recorded (Android's ExpectedIncome,
// 2026-12-14): the PWA's processRecurring() must not add it on its date —
// a salary paid early or late made a second entry — and only moves its date
// past occurrences whose window (9 days after for a monthly one) has closed.
// A recurring expense is still added. Run with:
//
//   node tests/recurring-expected-income.mjs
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
const PORT = 8947;
const SANDBOX_CHROMIUM_PATH = '/opt/pw-browsers/chromium';
const CHROMIUM_PATH = fs.existsSync(SANDBOX_CHROMIUM_PATH) ? SANDBOX_CHROMIUM_PATH : undefined;

const STUB_APP = `export function initializeApp(cfg){ return {}; }`;
const STUB_APP_CHECK = `export function initializeAppCheck(){ return {}; } export class ReCaptchaEnterpriseProvider{ constructor(){} }`;
const STUB_FIRESTORE_TEMPLATE = `
const _docs = new Map(Object.entries(__SEED__));
let _ignoreUndefinedProperties = false;
function _assertNoUndefinedFields(data, path){
  if (data === undefined) throw new Error('Function setDoc() called with invalid data. Unsupported field value: undefined (found in field ' + JSON.stringify(path || '(root)') + ')');
  if (data === null || typeof data !== 'object') return;
  if (Array.isArray(data)) { data.forEach((v, i) => _assertNoUndefinedFields(v, (path ? path + '.' : '') + i)); return; }
  for (const k of Object.keys(data)) _assertNoUndefinedFields(data[k], (path ? path + '.' : '') + k);
}
export function getFirestore(){ return {}; }
export function initializeFirestore(app, settings){ _ignoreUndefinedProperties = !!(settings && settings.ignoreUndefinedProperties); return {}; }
export function doc(parent, ...rest){ if (parent && parent.path !== undefined) return { path: parent.path + '/' + rest[0] }; return { path: rest.join('/') }; }
export function collection(parent, name){ const base = parent && parent.path !== undefined ? parent.path : ''; return { path: (base ? base + '/' : '') + name }; }
export async function getDoc(ref){ const d = _docs.get(ref.path); return { exists: () => d !== undefined, data: () => d }; }
export async function setDoc(ref, data){ if (!_ignoreUndefinedProperties) _assertNoUndefinedFields(data); _docs.set(ref.path, data); }
export async function deleteDoc(ref){ _docs.delete(ref.path); }
export async function getDocs(ref){ const prefix = ref.path + '/'; const items = []; for (const [k, v] of _docs) { if (k.startsWith(prefix) && !k.slice(prefix.length).includes('/')) items.push({ id: k.slice(prefix.length), data: () => v }); } return { docs: items, forEach(fn){ items.forEach(fn); }, empty: items.length === 0, size: items.length }; }
export function writeBatch(){ const ops = []; return { set(ref, data){ if (!_ignoreUndefinedProperties) _assertNoUndefinedFields(data); ops.push(() => _docs.set(ref.path, data)); }, delete(ref){ ops.push(() => _docs.delete(ref.path)); }, async commit(){ ops.forEach((fn) => fn()); } }; }
export async function runTransaction(db, fn){ const ops = []; const result = await fn({ get: (ref) => getDoc(ref), set(ref, data, opts){ ops.push(() => setDoc(ref, data, opts)); }, update(ref, data){ ops.push(() => updateDoc(ref, data)); } }); for (const op of ops) await op(); return result; }
export async function updateDoc(ref, data){ const existing = _docs.get(ref.path) || {}; const merged = { ...existing }; for (const k in data) merged[k] = data[k]; _docs.set(ref.path, merged); }
export function arrayUnion(...items){ return { __isArrayUnion: true, items }; }
export function arrayRemove(...items){ return { __isArrayRemove: true, items }; }
export function deleteField(){ return { __isDeleteField: true }; }
// createMissingTransactions() writes recurring occurrences in a transaction.
`;
function stubFirestore(seed) { return STUB_FIRESTORE_TEMPLATE.replace('__SEED__', JSON.stringify(seed)); }
const STUB_AUTH = `
export function getAuth(){ return {}; }
export function onAuthStateChanged(auth, cb){ Promise.resolve().then(()=>cb({uid:'exp-inc-uid', email:'exp-inc@example.com'})); return ()=>{}; }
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

// js/shift-money.js's monthly rule, inlined: under dist/ the module is bundled away.
function nextMonthly(dateStr, day) {
  const [y, m] = dateStr.split('-').map(Number);
  const next = new Date(y, m, Math.min(day, new Date(y, m + 1, 0).getDate()));
  return `${next.getFullYear()}-${String(next.getMonth() + 1).padStart(2, '0')}-${String(next.getDate()).padStart(2, '0')}`;
}

function isoDaysAgo(n) {
  const d = new Date();
  d.setDate(d.getDate() - n);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

async function main() {
  const server = spawn(process.platform === 'win32' ? 'python' : 'python3', ['-m', 'http.server', String(PORT), '--directory', ROOT], { stdio: 'ignore' });
  await new Promise((r) => setTimeout(r, 500));
  const browser = await chromium.launch({ ...(CHROMIUM_PATH ? { executablePath: CHROMIUM_PATH } : {}), args: ['--disable-features=WebAuthenticationUseNativeWinApi'] });
  try {
    const page = await browser.newPage({ viewport: { width: 390, height: 844 } });
    const pageErrors = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));
    if (process.env.DEBUG_TEST) page.on('console', (m) => console.log('[console]', m.type(), m.text().slice(0, 300)));

    const closed = isoDaysAgo(20);
    const late = isoDaysAgo(2);
    const seed = {
      'users/exp-inc-uid/max_tracker/profiles_meta': { list: [{ id: 'default', name: 'Я' }], updatedAt: Date.now() },
      'users/exp-inc-uid/max_tracker/finance': {
        wallets: [{ id: 'w-uah', name: 'Картка', color: '#8b5cf6', icon: 'card', currency: 'UAH' }],
        categories: { income: ['Зарплата'], expense: ['Оренда'] },
        budgets: {}, subcategories: {}, categoryIcons: {}, currencyRates: {}, tags: [], autoRules: [],
        recurring: [
          { id: 'inc-closed', type: 'income', amount: 30000, category: 'Зарплата', wallet: 'w-uah', frequency: 'monthly', nextDate: closed, day: Number(closed.slice(8)), active: true, comment: '' },
          { id: 'inc-late', type: 'income', amount: 15000, category: 'Зарплата', wallet: 'w-uah', frequency: 'monthly', nextDate: late, day: Number(late.slice(8)), active: true, comment: '' },
          { id: 'rent', type: 'expense', amount: 11000, category: 'Оренда', wallet: 'w-uah', frequency: 'monthly', nextDate: late, day: Number(late.slice(8)), active: true, comment: '' },
        ],
        goals: [], profile: {}, subscription: { plan: 'free', expiresAt: null },
        widgets: { rates: true, converter: true, analytics: true, chart: true, goals: true },
        updatedAt: Date.now(),
      },
    };

    await page.route('**/firebasejs/**firebase-app.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_APP }));
    await page.route('**/firebasejs/**firebase-app-check.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_APP_CHECK }));
    await page.route('**/firebasejs/**firebase-firestore.js', (r) => r.fulfill({ contentType: 'application/javascript', body: stubFirestore(seed) }));
    await page.route('**/firebasejs/**firebase-auth.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_AUTH }));
    await page.route('**/firebasejs/**firebase-messaging.js', (r) => r.fulfill({ contentType: 'application/javascript', body: STUB_MESSAGING }));

    await page.goto(`http://localhost:${PORT}/index.html`, { waitUntil: 'networkidle' });
    await page.waitForTimeout(1200);
    await page.evaluate(() => window.finishOnboarding && window.finishOnboarding());
    // processRecurring() writes the new operation first, then moves the dates.
    await page.waitForFunction(() => window.__RYTM_TEST_HOOKS__?.AppState.transactions.length > 0, null, { timeout: 8000 }).catch(() => {});

    const state = await page.evaluate(() => {
      const s = window.__RYTM_TEST_HOOKS__.AppState;
      return { ids: s.transactions.map((t) => String(t.id)), recurring: s.recurring.map((r) => ({ id: r.id, nextDate: r.nextDate })) };
    });
    const next = Object.fromEntries(state.recurring.map((r) => [r.id, r.nextDate]));
    if (process.env.DEBUG_TEST) console.log(JSON.stringify(state));

    if (state.ids.some((id) => id.startsWith('rec_inc-'))) throw new Error(`an expected income was recorded by itself: ${state.ids.join(', ')}`);
    console.log('[ok] no recurring income was recorded by itself');

    const closedNext = nextMonthly(closed, Number(closed.slice(8)));
    if (next['inc-closed'] !== closedNext) throw new Error(`expected the closed window to move to ${closedNext}, got ${next['inc-closed']}`);
    console.log('[ok] an income whose window closed moves to its next occurrence');

    if (next['inc-late'] !== late) throw new Error(`expected the late income to stay awaited on ${late}, got ${next['inc-late']}`);
    console.log('[ok] a late income inside its window stays awaited');

    if (!state.ids.includes(`rec_rent_${late}`)) throw new Error(`expected the recurring expense to be added as rec_rent_${late}: ${state.ids.join(', ')}`);
    if (next.rent === late) throw new Error('expected the recurring expense date to move on');
    console.log('[ok] a recurring expense is still added on its date');

    if (pageErrors.length) throw new Error(`uncaught page errors: ${pageErrors.join(' | ')}`);
    console.log('[ok] no uncaught page errors');
  } finally {
    await browser.close();
    server.kill();
  }

  console.log('\nRECURRING EXPECTED INCOME TEST PASSED');
}

main().catch((err) => {
  console.error('\nRECURRING EXPECTED INCOME TEST FAILED:', err.message);
  process.exitCode = 1;
});
