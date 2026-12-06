// Unit tests for js/tx-validation.js — plain node, no Firebase/DOM/
// Playwright needed, since that module has zero imports and touches no
// AppState/DOM (see its own header comment for why it's split out of
// js/finance.js). Run with:
//
//   node tests/tx-validation.mjs
import assert from 'node:assert/strict';
import { TX_AMOUNT_MAX, TX_COMMENT_MAX, amountClose, findRecordedCharge, isValidRecurringAmount, matchWords, validateTransactionDraft } from '../js/tx-validation.js';

let passed = 0;
function test(name, fn) {
  fn();
  passed++;
  console.log(`[ok] ${name}`);
}

const baseDraft = { amount: 100, date: '2026-07-16', ws: 'wallet1', wt: '', cat: 'Продукти', sub: null, comment: '' };

test('a well-formed expense/income draft is valid', () => {
  assert.equal(validateTransactionDraft(baseDraft, false), '');
});

test('rejects a zero or negative amount', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, amount: 0 }, false), 'finance_err_amount');
  assert.equal(validateTransactionDraft({ ...baseDraft, amount: -5 }, false), 'finance_err_amount');
});

test('rejects a non-finite amount (NaN from an empty/non-numeric input)', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, amount: NaN }, false), 'finance_err_amount');
});

test('rejects an amount at or past TX_AMOUNT_MAX', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, amount: TX_AMOUNT_MAX }, false), 'finance_err_amount_large');
  assert.equal(validateTransactionDraft({ ...baseDraft, amount: TX_AMOUNT_MAX + 1 }, false), 'finance_err_amount_large');
});

test('rejects a missing date', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, date: '' }, false), 'finance_err_date');
});

test('rejects a malformed date (not YYYY-MM-DD)', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, date: '16.07.2026' }, false), 'finance_err_date_format');
});

test('rejects a missing wallet', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, ws: '' }, false), 'finance_err_wallet');
});

test('rejects a comment past TX_COMMENT_MAX', () => {
  const longComment = 'x'.repeat(TX_COMMENT_MAX + 1);
  assert.equal(validateTransactionDraft({ ...baseDraft, comment: longComment }, false), 'finance_err_comment_long');
  const maxComment = 'x'.repeat(TX_COMMENT_MAX);
  assert.equal(validateTransactionDraft({ ...baseDraft, comment: maxComment }, false), '');
});

test('rejects a category or subcategory longer than 120 chars', () => {
  const longCat = 'x'.repeat(121);
  assert.equal(validateTransactionDraft({ ...baseDraft, cat: longCat }, false), 'finance_err_field_long');
  assert.equal(validateTransactionDraft({ ...baseDraft, sub: longCat }, false), 'finance_err_field_long');
});

test('a transfer requires a target wallet even though non-transfers do not', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, wt: '' }, false), '');
  assert.equal(validateTransactionDraft({ ...baseDraft, wt: '' }, true), 'finance_err_wallet');
});

test('rejects a transfer to the same wallet it came from', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, wt: 'wallet1' }, true), 'finance_err_same_wallet');
});

test('accepts a well-formed transfer between two different wallets', () => {
  assert.equal(validateTransactionDraft({ ...baseDraft, wt: 'wallet2' }, true), '');
});

// AUDIT_2026-10 P1-05: exactly at the limit is not over it, despite float sums.
{
  const { isOverBudget } = await import('../js/tx-validation.js');
  if (isOverBudget(16.1 + 70.2, 86.3)) throw new Error('86.30 spent on an 86.30 limit counted as over');
  if (!isOverBudget(86.31, 86.3)) throw new Error('86.31 on an 86.30 limit not counted as over');
  passed++;
}

// Impossible calendar dates (shape is right, the day does not exist).
for (const bad of ['2026-99-99', '2026-02-30', '2026-13-01', '2026-00-10', '2025-02-29']) {
  assert.equal(validateTransactionDraft({ ...baseDraft, date: bad }, false), 'finance_err_date_format', bad);
}
assert.equal(validateTransactionDraft({ ...baseDraft, date: '2028-02-29' }, false), '', 'leap day');

test('only finite, positive numeric recurring amounts below the shared limit are valid', () => {
  for (const invalid of [null, '', '10', false, 0, -10, NaN, Infinity, TX_AMOUNT_MAX]) {
    assert.equal(isValidRecurringAmount(invalid), false);
  }
  assert.equal(isValidRecurringAmount(0.01), true);
  assert.equal(isValidRecurringAmount(125.5), true);
});

// Same cases as Android's RecurringBankMatchTest (recordedChargeFor).
test('a recurring payment skips a charge already saved from the bank push', () => {
  const pushed = { id: 'p1', type: 'expense', wallet: 'pumb', amount: 49.99, date: '2026-12-16', category: 'Підписки', comment: 'Google Play Pass' };
  const r = { frequency: 'monthly', type: 'expense', wallet: 'pumb', amount: 49.99, category: 'Підписки', comment: 'Google Play Pass' };
  assert.equal(findRecordedCharge([pushed], new Set(), r, '2026-12-17')?.id, 'p1');
  assert.equal(findRecordedCharge([pushed], new Set(['p1']), r, '2026-12-17'), null, 'taken');
  assert.equal(findRecordedCharge([pushed], new Set(), { ...r, frequency: 'daily' }, '2026-12-17'), null, 'daily');
  assert.equal(findRecordedCharge([pushed], new Set(), { ...r, wallet: 'mono' }, '2026-12-17'), null, 'other wallet');
  assert.equal(findRecordedCharge([pushed], new Set(), r, '2026-12-20'), null, 'too far');
  assert.equal(findRecordedCharge([{ ...pushed, id: 'rec_x_2026-12-17' }], new Set(), r, '2026-12-17'), null, 'occurrence');
});

test('an unrelated charge of the same amount is not the subscription', () => {
  const coffee = { id: 'c1', type: 'expense', wallet: 'pumb', amount: 145, date: '2027-01-06', category: 'Кафе', comment: 'Aroma Kava' };
  const r = { frequency: 'monthly', type: 'expense', wallet: 'pumb', amount: 144.99, category: 'Підписки', comment: 'Telegram Premium' };
  assert.equal(findRecordedCharge([coffee], new Set(), r, '2027-01-06'), null);
  const named = { ...coffee, id: 'c2', category: 'Розваги', comment: 'Google ChatGPT' };
  assert.equal(findRecordedCharge([named], new Set(), { ...r, amount: 145, comment: 'ChatGPT' }, '2027-01-06')?.id, 'c2', 'shared word');
  assert.equal(amountClose(230.79, 229), true);
  assert.equal(amountClose(299, 229), false);
  assert.equal(matchWords('· повторювана').size, 0);
});

console.log(`\n${passed} tx-validation test(s) passed`);
