// @ts-check
// Joins this device's edit of a settings list with what another device wrote
// meanwhile (audit 2026-12-22, SYN-6). `base` is the value the edit started
// from (null when unknown), `mine` the edited one, `theirs` the server's.
// Twin of Android's data/ThreeWayMerge.kt: both run tests/fixtures/merge-cases.json,
// keep them in step. Pure, no DOM/AppState.
//
// - A list of {id, …} (wallets, recurring, goals, tags, rules) joins item by
//   item and field by field; an item deleted on either side stays deleted.
// - A map (limits, icons, subcategories) joins key by key.
// - A list of names (categories) is a set in the server's order.
// - The same field changed on both sides takes this device's value.

/** The finance-doc fields joined this way; the rest are replaced whole. */
export const MERGED_FIELDS=['wallets','categories','subcategories','categoryIcons','budgets','tags','autoRules','recurring','goals'];

/** @param {any} v */
const isMap=v=>v!==null && typeof v==='object' && !Array.isArray(v);
/** @param {any[]} lists */
const areNames=(...lists)=>lists.every(l=>l.every((/** @type {any} */ x)=>typeof x==='string'));
/** @param {any} item @returns {string|null} */
const idOf=item=>isMap(item) && item.id!=null ? String(item.id) : null;
/** @param {any} o @param {string} k */
const has=(o,k)=>Object.prototype.hasOwnProperty.call(o,k);

/**
 * A missing key equals null; a list of names is a set.
 * @param {any} a @param {any} b @returns {boolean}
 */
export function sameValue(a,b){
  if(a==null || b==null) return a==null && b==null;
  if(Array.isArray(a) && Array.isArray(b)){
    if(areNames(a,b)) return a.every(x=>b.includes(x)) && b.every(x=>a.includes(x));
    return a.length===b.length && a.every((x,i)=>sameValue(x,b[i]));
  }
  if(isMap(a) && isMap(b)) return [...new Set([...Object.keys(a),...Object.keys(b)])].every(k=>sameValue(a[k],b[k]));
  return a===b;
}

/** @param {any} base @param {any} mine @param {any} theirs @returns {any} */
export function mergeValue(base,mine,theirs){
  if(sameValue(mine,base)) return theirs;
  if(theirs==null) return mine;
  if(isMap(mine) && isMap(theirs)) return mergeMaps(isMap(base)?base:{},mine,theirs);
  if(Array.isArray(mine) && Array.isArray(theirs)) return mergeLists(Array.isArray(base)?base:[],mine,theirs);
  return mine;
}

/** @param {any} base @param {any} mine @param {any} theirs */
function mergeMaps(base,mine,theirs){
  /** @type {Record<string, any>} */
  const out={};
  new Set([...Object.keys(theirs),...Object.keys(mine)]).forEach(k=>{
    if(has(mine,k) && has(theirs,k)) out[k]=mergeValue(base[k],mine[k],theirs[k]);
    else if(has(theirs,k)){ if(!has(base,k)) out[k]=theirs[k]; } // else deleted here
    else if(!has(base,k) || !sameValue(mine[k],base[k])) out[k]=mine[k]; // else deleted there
  });
  return out;
}

/** @param {any[]} base @param {any[]} mine @param {any[]} theirs @returns {any[]} */
function mergeLists(base,mine,theirs){
  if(areNames(base,mine,theirs)){
    return [...theirs.filter(x=>mine.includes(x) || !base.includes(x)), ...mine.filter(x=>!base.includes(x) && !theirs.includes(x))];
  }
  if([...base,...mine,...theirs].some(x=>idOf(x)===null)) return mine;
  const byId=(/** @type {any[]} */ l)=>new Map(l.map(x=>[idOf(x),x]));
  const b=byId(base), m=byId(mine), t=byId(theirs);
  // The order is this device's only when the user moved something here.
  const moved=[...m.keys()].filter(id=>b.has(id)).join('\n')!==[...b.keys()].filter(id=>m.has(id)).join('\n');
  const order=moved ? [...m.keys(),...t.keys()] : [...t.keys(),...m.keys()];
  /** @type {any[]} */
  const out=[];
  new Set(order).forEach(id=>{
    if(m.has(id) && t.has(id)) out.push(mergeValue(b.get(id)||{},m.get(id),t.get(id)));
    else if(!b.has(id)) out.push(m.has(id)?m.get(id):t.get(id)); // else deleted on one side
  });
  return out;
}
