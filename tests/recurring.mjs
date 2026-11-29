import assert from 'node:assert/strict';
import { writeMissingRecurringTransactions } from '../js/recurring.js';

const value = { id: 'rec_a_2026-11-29', amount: 100, comment: 'Scheduled' };
const entries = [{ ref: value.id, value }];
const pending = [];
const attempt = await writeMissingRecurringTransactions({
  get: async () => ({ exists: () => false }),
  set: (ref, record) => pending.push([ref, record]),
}, entries);
assert.deepEqual(attempt, [value]);
assert.deepEqual(pending, [[value.id, value]]);

const edited = { amount: 241, comment: 'Edited on another device', monobankId: 'bank-1' };
const afterRetry = await writeMissingRecurringTransactions({
  get: async () => ({ exists: () => true, data: () => edited }),
  set: () => assert.fail('Retry must preserve the concurrent edit'),
}, entries);
assert.deepEqual(afterRetry, [{ ...edited, id: value.id }]);

const mixed = [{ ref: 'existing', value: { ...value, id: 'existing' } }, { ref: 'new', value: { ...value, id: 'new' } }];
const reads = [];
await writeMissingRecurringTransactions({
  get: async (ref) => {
    reads.push(ref);
    return { exists: () => ref === 'existing', data: () => edited };
  },
  set: (ref) => {
    assert.deepEqual(reads, ['existing', 'new']);
    assert.equal(ref, 'new');
  },
}, mixed);

console.log('3 recurring transaction checks passed');
