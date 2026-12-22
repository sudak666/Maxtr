// @ts-check
// Typical debt payment + cadence — same as Android's DebtPaceCalc. Pure, no
// DOM/AppState, so tests/debt-pace.mjs can import it in plain Node.

/** @param {number[]} v */
function median(v){
  const s=[...v].sort((a,b)=>a-b);
  return s.length%2 ? s[(s.length-1)/2] : (s[s.length/2-1]+s[s.length/2])/2;
}

/** @param {string} s @returns {number|null} epoch ms */
function parseDate(s){
  const t=String(s||'').trim();
  let m=t.match(/^(\d{2})\.(\d{2})\.(\d{4})$/);
  if(m) return Date.UTC(+m[3], +m[2]-1, +m[1]);
  m=t.match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if(m) return Date.UTC(+m[1], +m[2]-1, +m[3]);
  return null;
}

/**
 * Median of the last 6 paydowns (payments that lowered the balance) — the
 * all-time mean let one early lump sum dominate (≈47 payments shown where the
 * real pace meant ≈549) — plus the median gap in days between them when the
 * dates parse.
 * @param {number} start
 * @param {{balance: number|string, date?: string}[]} entries
 * recentPayment is the median of the last 3 when there are more than 3
 * paydowns, otherwise the typical payment.
 * @returns {{typicalPayment: number, typicalGapDays: number|null, recentPayment: number}|null}
 */
export function debtPace(start, entries){
  let prev=start;
  /** @type {{d: number, date: string}[]} */
  const downs=[];
  entries.forEach(e=>{
    const bal=Number(e.balance)||0;
    const d=prev-bal;
    if(d>0) downs.push({d, date:e.date||''});
    prev=bal;
  });
  if(!downs.length) return null;
  const recent=downs.slice(-6);
  const dates=recent.map(x=>parseDate(x.date)).filter(/** @returns {x is number} */ x=>x!=null).sort((a,b)=>a-b);
  const gaps=[];
  for(let i=1;i<dates.length;i++){ const g=Math.round((dates[i]-dates[i-1])/86400000); if(g>0) gaps.push(g); }
  const typicalPayment=median(recent.map(x=>x.d));
  return {
    typicalPayment,
    typicalGapDays: gaps.length>=2 ? Math.round(median(gaps)) : null,
    recentPayment: recentPace(downs, typicalPayment),
  };
}

/**
 * Median of the last 3 paydowns when there are more than 3, else the typical
 * one. Under a third of the typical payment it is a few odd small payments,
 * not a new pace ($1 and $2 after ~150 $ a month stretched the range to
 * "2061–6584"), so the typical one is used and the range drops out.
 * @param {{d: number}[]} downs @param {number} typical @returns {number}
 */
function recentPace(downs, typical){
  const recent=downs.length>3 ? median(downs.slice(-3).map(x=>x.d)) : typical;
  return recent<typical/3 ? typical : recent;
}

/** @param {number} balance @param {number} payment @param {number} gapDays @param {number} now epoch ms @returns {number} epoch ms */
export function finishDate(balance, payment, gapDays, now){
  return now+gapDays*Math.max(1, Math.ceil(balance/payment))*86400000;
}

/** A round payment about twice the typical one, for "what if I paid more". @param {number} typical */
export function whatIfPayment(typical){
  const step=typical<100 ? 10 : typical<1000 ? 50 : 100;
  return Math.ceil(typical*2/step)*step;
}

/** @typedef {{id: number, amount?: string, balance: number, date?: string, kind?: string}} ChainEntry */

/**
 * The entry's change to the balance as its amount says it: a payment lowers
 * it, Android's interest raises it, an adjustment carries its own sign. Null
 * for free text. Same as Android's DebtEntry.signedChange().
 * @param {ChainEntry} e
 * @returns {number|null}
 */
function signedChange(e){
  const t=String(e.amount??'').trim().replace('−','-').replace(',','.');
  if(!(e.kind==='adjust' ? /^[+-]?\d+(\.\d+)?$/ : /^\d+(\.\d+)?$/).test(t)) return null;
  const n=Number(t);
  return e.kind==='adjust'||e.kind==='interest' ? n : -n;
}

/** @param {number} v */
const cents=v=>Math.round(v*100)/100;

/**
 * Balances after `index` that were counted from the one before, moved by
 * delta; the first one typed by hand and everything after it stay.
 * @param {ChainEntry[]} entries @param {number} index @param {number} delta
 * @returns {ChainEntry[]}
 */
function shiftAfter(entries,index,delta){
  let before=Number(entries[index].balance), moving=Math.abs(delta)>=0.005;
  return entries.map((e,i)=>{
    if(i<=index || !moving) return e;
    const change=signedChange(e);
    if(change===null || Math.abs(before+change-e.balance)>=0.005){ moving=false; return e; }
    before=e.balance;
    return {...e, balance:cents(e.balance+delta)};
  });
}

/**
 * The loan's entries without `id`: later balances go back up by what it took
 * off (audit 2026-12-22, MON-8). Mirrors Android's Debt.shiftedByDeleting.
 * @template {ChainEntry} T
 * @param {number} start @param {T[]} entries @param {number} id
 * @returns {T[]}
 */
export function entriesWithout(start,entries,id){
  const i=entries.findIndex(e=>e.id===id);
  if(i<0) return entries;
  const before=i?entries[i-1].balance:start;
  return /** @type {T[]} */ (shiftAfter(entries,i,before-entries[i].balance).filter(e=>e.id!==id));
}

/**
 * The entries with a new amount for `id`, its balance and the later ones
 * recounted; null when its balance was typed by hand (then only the amount
 * changes). Mirrors Android's Debt.recountedByAmount.
 * @template {ChainEntry} T
 * @param {number} start @param {T[]} entries @param {number} id @param {string} amount
 * @returns {T[]|null}
 */
export function entriesWithAmount(start,entries,id,amount){
  const i=entries.findIndex(e=>e.id===id);
  if(i<0) return null;
  const old=signedChange(entries[i]);
  const before=i?entries[i-1].balance:start;
  if(old===null || Math.abs(before+old-entries[i].balance)>=0.005) return null;
  const delta=(signedChange({...entries[i],amount})??old)-old;
  return /** @type {T[]} */ (shiftAfter(entries,i,delta).map((e,j)=>j===i?{...e,amount,balance:cents(e.balance+delta)}:e));
}
