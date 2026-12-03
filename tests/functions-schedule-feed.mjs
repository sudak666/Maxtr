// Plain-node test for functions/lib/schedule-feed.js (calendar link for family).
// Run: node tests/functions-schedule-feed.mjs
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const { buildIcs, serveFeed, scheduleCovers } = require('../functions/lib/schedule-feed.js');

const types = [
  { id: 'd', name: 'Денна зміна', isOff: false, amount: 1000 },
  { id: 'n', name: 'Нічна; пізня', isOff: false },
  { id: 'o', name: 'Вихідний', isOff: true },
];
const STAMP = '20261203T060000Z';

// Placed days: work days become all-day events, days off are left out, amounts never appear.
{
  const ics = buildIcs({ data: { '2026-12-01': ['d'], '2026-12-02': ['o'], '2026-12-03': ['n'] }, shiftTypes: types }, '2026-12-03', STAMP);
  assert.match(ics, /^BEGIN:VCALENDAR\r\n/);
  assert.match(ics, /END:VCALENDAR\r\n$/);
  assert.match(ics, /DTSTART;VALUE=DATE:20261201\r\nDTEND;VALUE=DATE:20261202\r\nSUMMARY:Денна зміна/);
  assert.ok(ics.includes('SUMMARY:Нічна' + String.fromCharCode(92) + '; пізня'), 'text is escaped');
  assert.equal((ics.match(/BEGIN:VEVENT/g) || []).length, 2);
  assert.doesNotMatch(ics, /Вихідний|1000/);
}

// Empty days from today on follow the autofill schedule; past empty days do not.
{
  const schedule = { enabled: true, typeId: 'd', pattern: '2_2', anchorDate: '2026-12-01' };
  assert.equal(scheduleCovers(schedule, '2026-12-05'), true);
  assert.equal(scheduleCovers(schedule, '2026-12-04'), false);
  const ics = buildIcs({ data: {}, shiftTypes: types, autoFillSchedule: schedule }, '2026-12-03', STAMP);
  assert.doesNotMatch(ics, /DTSTART;VALUE=DATE:20261201/, 'past empty day stays empty');
  assert.match(ics, /DTSTART;VALUE=DATE:20261205/);
  assert.doesNotMatch(ics, /DTSTART;VALUE=DATE:20261204/);
  // A day placed by hand wins over the schedule.
  const own = buildIcs({ data: { '2026-12-05': ['o'] }, shiftTypes: types, autoFillSchedule: schedule }, '2026-12-03', STAMP);
  assert.doesNotMatch(own, /DTSTART;VALUE=DATE:20261205/);
}

// Long lines fold at 75 octets.
{
  const ics = buildIcs({ data: { '2026-12-03': ['x'] }, shiftTypes: [{ id: 'x', name: 'Д'.repeat(60) }] }, '2026-12-03', STAMP);
  for (const line of ics.split('\r\n')) assert.ok(Buffer.byteLength(line, 'utf8') <= 75, line);
}

// serveFeed: unknown or malformed token → 404; a real one reads the profile's shifts doc.
{
  const docs = new Map([
    ['schedule_feeds/AbCdEfGhJkMnPqRsTuVwXyZ234567892', { uid: 'u1', profileId: 'p2' }],
    ['users/u1/max_tracker/shifts@p2', { data: { '2026-12-03': ['d'] }, shiftTypes: types }],
  ]);
  const db = { doc: (path) => ({ get: async () => ({ exists: docs.has(path), data: () => docs.get(path) }) }) };
  const now = new Date('2026-12-03T06:00:00Z');
  assert.equal((await serveFeed(db, 'short', now)).status, 404);
  assert.equal((await serveFeed(db, 'ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ', now)).status, 404);
  const ok = await serveFeed(db, 'AbCdEfGhJkMnPqRsTuVwXyZ234567892', now);
  assert.equal(ok.status, 200);
  assert.match(ok.body, /DTSTART;VALUE=DATE:20261203/);
  assert.match(ok.body, /DTSTAMP:20261203T060000Z/);
}

console.log('functions-schedule-feed: ok');
