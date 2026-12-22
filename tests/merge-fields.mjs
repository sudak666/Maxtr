// Pure Node test of js/merge-fields.js (audit 2026-12-22, SYN-6). The cases are
// shared with Android's ThreeWayMergeTest.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { mergeValue, sameValue } from '../js/merge-fields.js';

const cases = JSON.parse(readFileSync(new URL('./fixtures/merge-cases.json', import.meta.url), 'utf8'));
for (const c of cases) assert.deepEqual(mergeValue(c.base, c.mine, c.theirs), c.want, c.name);

assert.ok(sameValue({ a: null }, {}));
assert.ok(sameValue(['x', 'y'], ['y', 'x']));
assert.ok(!sameValue([{ id: 'a' }, { id: 'b' }], [{ id: 'b' }, { id: 'a' }]));
console.log(`merge-fields: ${cases.length} cases passed`);
