// Plain-node tests for js/debt-pace.js. Run: node tests/debt-pace.mjs
import assert from 'node:assert/strict';
import { debtPace, finishDate, whatIfPayment, entriesWithAmount, entriesWithout } from '../js/debt-pace.js';

// One early lump, then ~monthly small payments — same shape as Android's DebtPaceTest.
const entries = [
  [55000, '10.01.2026'], [54870, '10.02.2026'], [54750, '10.03.2026'], [54640, '10.04.2026'],
  [54520, '10.05.2026'], [54391, '10.06.2026'], [54287, '11.07.2026'], [54176, '10.08.2026'], [54021, '10.09.2026'],
].map(([balance, date]) => ({ balance, date }));
const p = debtPace(75000, entries);
assert.equal(p.typicalPayment, 115.5);
assert.equal(p.typicalGapDays, 31);

assert.equal(debtPace(1000, [{ balance: 900 }, { balance: 950 }, { balance: 850 }]).typicalPayment, 100);
assert.equal(debtPace(1000, [{ balance: 900 }, { balance: 950 }, { balance: 850 }]).typicalGapDays, null);
assert.equal(debtPace(1000, [{ balance: 1000 }, { balance: 1100 }]), null);
// AUDIT_2026-10 P4-03: an even gap count rounds half up, same as Android (gaps 30, 31 -> 31).
assert.equal(debtPace(1000, [{ balance: 900, date: '01.01.2026' }, { balance: 800, date: '31.01.2026' }, { balance: 700, date: '03.03.2026' }]).typicalGapDays, 31);
// The last three payments can run ahead of the six-payment median.
const rising = debtPace(1000, [900, 800, 700, 600, 450, 300, 150].map((balance, i) => ({ balance, date: `01.0${i + 1}.2026` })));
assert.equal(rising.typicalPayment, 125);
assert.equal(rising.recentPayment, 150);
// $1 and $2 after 150-a-month payments are not a new pace ("2061-6584"); a real slowdown still counts.
const tiny = debtPace(1000, [850, 700, 550, 400, 250, 249, 247].map((balance, i) => ({ balance, date: `01.0${i + 1}.2026` })));
assert.equal(tiny.recentPayment, tiny.typicalPayment);
const slower = debtPace(1000, [850, 700, 550, 400, 340, 280, 220].map((balance, i) => ({ balance, date: `01.0${i + 1}.2026` })));
assert.equal(slower.recentPayment, 60);
const few = debtPace(1000, [{ balance: 900 }, { balance: 700 }]);
assert.equal(few.recentPayment, few.typicalPayment);
assert.equal(finishDate(250, 100, 30, 0), 90 * 86400000);
assert.equal(whatIfPayment(108), 250);
assert.equal(whatIfPayment(36), 80);
assert.equal(whatIfPayment(1234), 2500);
// MON-8: deleting or correcting a payment recounts the later balances (same cases as Android's DebtRecountTest).
const loan = [{ id: 1, amount: '100', balance: 900 }, { id: 2, amount: '200', balance: 700 }];
const balances = (list) => list && list.map((e) => [e.id, e.balance]);
assert.deepEqual(balances(entriesWithout(1000, loan, 1)), [[2, 800]]);
assert.deepEqual(balances(entriesWithout(1000, loan, 2)), [[1, 900]]);
// A balance typed by hand stays, and so does what follows it.
const anchored = [...loan, { id: 3, amount: '50', balance: 640 }, { id: 4, amount: '40', balance: 600 }];
assert.deepEqual(balances(entriesWithout(1000, anchored, 1)), [[2, 800], [3, 640], [4, 600]]);
const kinds = [loan[0], { id: 2, amount: '20', balance: 920, kind: 'interest' }, { id: 3, amount: '-120', balance: 800, kind: 'adjust' }];
assert.deepEqual(balances(entriesWithout(1000, kinds, 1)), [[2, 1020], [3, 900]]);
assert.deepEqual(balances(entriesWithAmount(1000, loan, 1, '150')), [[1, 850], [2, 650]]);
assert.deepEqual(balances(entriesWithAmount(1000, loan, 1, '')), [[1, 900], [2, 700]]);
assert.equal(entriesWithAmount(1000, [{ id: 1, amount: '100', balance: 777 }], 1, '150'), null);
console.log('debt-pace: OK');
