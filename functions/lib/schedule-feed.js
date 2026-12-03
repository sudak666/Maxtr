// @ts-check
'use strict';

// A shift schedule as a subscribable calendar (.ics) behind a secret link:
// `schedule_feeds/{token}` → {uid, profileId}. Family add the link to Google
// Calendar or an iPhone and see shift names only — no pay, no finances.
// Created and turned off by the Android app (ScheduleFeedRepository).

const DCOL = 'max_tracker';
const TOKEN_RE = /^[A-Za-z0-9]{24,64}$/;
const PAST_DAYS = 31;
const FUTURE_DAYS = 120;
/** [onDays, offDays] — js/calendar.js SHIFT_PATTERN_CYCLES. */
const CYCLES = /** @type {Record<string, [number, number]>} */ ({ every: [1, 0], alt: [1, 1], '2_2': [2, 2], '3_3': [3, 3] });

/** @param {string} iso yyyy-mm-dd @param {number} n */
function addDays(iso, n) {
  const d = new Date(`${iso}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}

/** @param {string} a @param {string} b */
function daysBetween(a, b) {
  return Math.round((Date.parse(`${b}T00:00:00Z`) - Date.parse(`${a}T00:00:00Z`)) / 86400000);
}

/**
 * Whether the autofill schedule puts a shift on `day` (same rule as
 * processAutoFillShifts / Android AutoFillSchedule.coversDay).
 * @param {any} schedule @param {string} day
 */
function scheduleCovers(schedule, day) {
  if (!schedule || !schedule.enabled || !/^\d{4}-\d{2}-\d{2}$/.test(schedule.anchorDate || '')) return false;
  const [on, off] = CYCLES[schedule.pattern] || CYCLES.every;
  const diff = daysBetween(schedule.anchorDate, day);
  return diff >= 0 && diff % (on + off) < on;
}

/** RFC 5545 text escaping. @param {string} s */
function escapeText(s) {
  return String(s).replace(/\\/g, '\\\\').replace(/;/g, '\\;').replace(/,/g, '\\,').replace(/\r?\n/g, '\\n');
}

/** Lines over 75 octets continue on the next line after a space. @param {string} line */
function fold(line) {
  const out = [];
  let cur = '';
  for (const ch of line) {
    if (Buffer.byteLength(cur + ch, 'utf8') > 75) { out.push(cur); cur = ' ' + ch; } else cur += ch;
  }
  out.push(cur);
  return out.join('\r\n');
}

/**
 * @param {{data?: Record<string, any>, shiftTypes?: any[], autoFillSchedule?: any}} shifts the shifts doc
 * @param {string} today yyyy-mm-dd (Kyiv)
 * @param {string} stamp UTC timestamp yyyymmddThhmmssZ
 * @returns {string}
 */
function buildIcs(shifts, today, stamp) {
  const data = shifts.data && typeof shifts.data === 'object' ? shifts.data : {};
  const types = new Map((Array.isArray(shifts.shiftTypes) ? shifts.shiftTypes : []).filter((t) => t && typeof t.id === 'string').map((t) => [t.id, t]));
  const schedule = shifts.autoFillSchedule;
  const scheduleType = schedule && schedule.enabled ? types.get(schedule.typeId) : undefined;
  const lines = [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Rytm//Shift schedule//UK', 'CALSCALE:GREGORIAN', 'METHOD:PUBLISH',
    'X-WR-CALNAME:Графік змін', 'X-WR-TIMEZONE:Europe/Kyiv', 'REFRESH-INTERVAL;VALUE=DURATION:PT6H', 'X-PUBLISHED-TTL:PT6H',
  ];
  for (let day = addDays(today, -PAST_DAYS); day <= addDays(today, FUTURE_DAYS); day = addDays(day, 1)) {
    let ids = Array.isArray(data[day]) ? data[day].filter((/** @type {unknown} */ x) => typeof x === 'string') : [];
    // An empty day from today on: autofill places it only once the app opens on it.
    if (!ids.length && day >= today && scheduleType && !scheduleType.isOff && scheduleCovers(schedule, day)) ids = [scheduleType.id];
    for (const id of ids) {
      const t = types.get(id);
      if (!t || t.isOff) continue;
      const d = day.replace(/-/g, '');
      lines.push(
        'BEGIN:VEVENT',
        `UID:${d}-${escapeText(id)}@rytm`,
        `DTSTAMP:${stamp}`,
        `DTSTART;VALUE=DATE:${d}`,
        `DTEND;VALUE=DATE:${addDays(day, 1).replace(/-/g, '')}`,
        `SUMMARY:${escapeText(t.name || t.code || 'Зміна')}`,
        'TRANSP:OPAQUE',
        'END:VEVENT',
      );
    }
  }
  lines.push('END:VCALENDAR');
  return lines.map(fold).join('\r\n') + '\r\n';
}

/** @param {string} profileId */
function shiftsDocName(profileId) {
  return profileId && profileId !== 'default' ? `shifts@${profileId}` : 'shifts';
}

/**
 * @param {any} db
 * @param {string} token
 * @param {Date} now
 * @returns {Promise<{status: number, body: string}>}
 */
async function serveFeed(db, token, now) {
  if (!TOKEN_RE.test(token)) return { status: 404, body: 'Not found' };
  const feed = await db.doc(`schedule_feeds/${token}`).get();
  const f = feed.exists ? feed.data() : null;
  if (!f || typeof f.uid !== 'string' || typeof f.profileId !== 'string') return { status: 404, body: 'Not found' };
  const snap = await db.doc(`users/${f.uid}/${DCOL}/${shiftsDocName(f.profileId)}`).get();
  const today = now.toLocaleDateString('sv-SE', { timeZone: 'Europe/Kyiv' });
  const stamp = now.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '');
  return { status: 200, body: buildIcs(snap.exists ? snap.data() || {} : {}, today, stamp) };
}

module.exports = { buildIcs, serveFeed, scheduleCovers, TOKEN_RE };
