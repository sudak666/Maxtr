// @ts-check
// ── TX VALIDATION ──────────────────────────────────────
// Pure transaction-draft validation, split out of js/finance.js so it's
// importable in plain Node without pulling in Firebase/DOM — same reason
// functions/lib/pure.js exists separately from functions/index.js (see
// CLAUDE.md's Commands section: functions/index.js's top-level
// initializeApp() call needs firebase-admin credentials just to import).
// This file has zero imports and touches no AppState/DOM, so
// tests/tx-validation.mjs can import it directly.
//
// First file opted into TypeScript's checkJs via the pragma above — see
// CLAUDE.md's TypeScript adoption section for why this file specifically
// (zero imports, pure logic) was the deliberately low-risk starting point,
// and tsconfig.json for why every other js/*.js file stays unchecked
// (checkJs:false project-wide) until opted in the same way, one at a time.

export const TX_AMOUNT_MAX = 1000000000;
/** @param {unknown} amount @returns {amount is number} */
export function isValidRecurringAmount(amount){
  return typeof amount==='number' && amount>0 && amount<TX_AMOUNT_MAX;
}
export const TX_COMMENT_MAX = 500;
export const TX_DATE_RE = /^[0-9]{4}-[0-9]{2}-[0-9]{2}$/;

/**
 * @typedef {Object} TransactionDraft
 * @property {number} amount
 * @property {string} date
 * @property {string} ws - source wallet id
 * @property {string} [wt] - target wallet id (transfers only)
 * @property {string} [cat]
 * @property {string} [sub]
 * @property {string} comment
 */

/**
 * Spent past the budget limit, compared in kopecks: 16.10 + 70.20 summed as
 * floats is 86.30000000000001, which must not count as over an 86.30 limit.
 * Same rule as Android's isOverBudget() and functions/lib/pure.js.
 * @param {number} spent @param {number} limit
 */
export function isOverBudget(spent, limit){
  return Math.round(spent * 100) > Math.round(limit * 100);
}

// draft comes from readTransactionForm() in js/finance.js. isTransfer is
// passed in explicitly (AppState.currentFinanceType==='transfer' at the
// call site) rather than read off AppState, so this function stays pure
// and doesn't need to import state.js.
/**
 * The shape alone let 2026-99-99 or 2026-02-30 through (e.g. from a CSV).
 * @param {string} iso YYYY-MM-DD
 */
export function isRealDate(iso){
  const [y,m,d]=iso.split('-').map(Number);
  const dt=new Date(Date.UTC(y,m-1,d));
  return dt.getUTCFullYear()===y&&dt.getUTCMonth()===m-1&&dt.getUTCDate()===d;
}

/**
 * @param {TransactionDraft} draft
 * @param {boolean} isTransfer
 * @returns {string} an i18n error key, or '' if the draft is valid
 */
export function validateTransactionDraft(draft, isTransfer){
  if(!Number.isFinite(draft.amount)||draft.amount<=0) return 'finance_err_amount';
  if(draft.amount>=TX_AMOUNT_MAX) return 'finance_err_amount_large';
  if(!draft.date) return 'finance_err_date';
  if(!TX_DATE_RE.test(draft.date)||!isRealDate(draft.date)) return 'finance_err_date_format';
  if(!draft.ws) return 'finance_err_wallet';
  if(draft.comment.length>TX_COMMENT_MAX) return 'finance_err_comment_long';
  if(String(draft.cat||'').length>120 || String(draft.sub||'').length>120) return 'finance_err_field_long';
  if(isTransfer){
    if(!draft.wt) return 'finance_err_wallet';
    if(draft.ws===draft.wt) return 'finance_err_same_wallet';
  }
  return '';
}

// ── RECURRING ↔ BANK CHARGE ────────────────────────────
// Mirrors Android's RecurringBankMatch (android-app/.../data/RecurringBankMatch.kt):
// a recurring payment (subscription) must not record a charge the phone
// already saved from the bank push. Same charge = same type and wallet,
// dates at most 2 days apart, close amounts, and related (same category or a
// shared word between the entry's text and the payment's name). Keep in step.
const RECURRING_TAG = 'повторювана';

/** @param {number} a @param {number} b */
export function amountClose(a, b){
  return Math.abs(a - b) <= Math.max(3, Math.abs(b) * 0.05);
}

/** @param {string|null|undefined} text @returns {Set<string>} */
export function matchWords(text){
  return new Set(String(text || '').toLowerCase().split(/[^\p{L}\p{N}]+/u).filter(w => w.length >= 3 && w !== RECURRING_TAG));
}

/** @param {string} a @param {string} b */
function daysApart(a, b){
  if (!isRealDate(a) || !isRealDate(b)) return Infinity;
  return Math.abs(Date.parse(a + 'T00:00:00Z') - Date.parse(b + 'T00:00:00Z')) / 86400000;
}

/**
 * An operation already recorded for this occurrence of a recurring payment,
 * or null. `taken` holds ids matched earlier in the same run; occurrences
 * (`rec_` ids) never count; daily payments never match.
 * @param {Array<{id:string|number,type:string,wallet:string,amount:number,date:string,category?:string,comment?:string}>} entries
 * @param {Set<string>} taken
 * @param {{frequency?:string,type:string,wallet:string,amount:number,category?:string,comment?:string}} r
 * @param {string} date
 */
export function findRecordedCharge(entries, taken, r, date){
  if ((r.frequency || 'monthly') === 'daily') return null;
  const name = matchWords(r.comment);
  const type = String(r.type).toLowerCase();
  let best = null;
  let bestScore = Infinity;
  for (const t of entries) {
    const id = String(t.id);
    if (id.startsWith('rec_') || taken.has(id) || String(t.type).toLowerCase() !== type || t.wallet !== r.wallet) continue;
    const days = daysApart(t.date, date);
    if (days > 2 || !amountClose(t.amount, r.amount)) continue;
    const related = (t.category || '') === (r.category || 'Інше') || [...matchWords(t.comment)].some(w => name.has(w));
    if (!related) continue;
    const score = days * 1e6 + Math.abs(t.amount - r.amount);
    if (score < bestScore) { best = t; bestScore = score; }
  }
  return best;
}
