// @ts-check
// What a category rename or delete changes in the profile's settings (the
// category list itself and the operations are the caller's). Pure, so
// tests/category-cascade.mjs runs it in Node. Android's twin:
// FinanceRepository.renameCategory()/deleteCategory().
//
// Limits belong to expense categories only, and an icon is shared by both
// types' category of that name («Інше» is in both preset sets), so neither may
// follow a change of the other type's namesake (audit 2026-12-22, MON-3).

/**
 * @typedef {Object} CategoryState
 * @property {Record<string, string[]>} categories
 * @property {Record<string, number>} budgets
 * @property {Record<string, string[]>} subcategories
 * @property {Record<string, string>} categoryIcons
 * @property {any[]} recurring
 * @property {any[]} autoRules
 */

const SUB_SEPARATOR = ' › ';

/** @param {CategoryState} state @param {string} name */
function deleteLimits(state, name){
  delete state.budgets[name];
  for(const k of Object.keys(state.budgets)) if(k.startsWith(name+SUB_SEPARATOR)) delete state.budgets[k];
}

/**
 * A deleted subcategory takes its limit along.
 * @param {Pick<CategoryState, 'budgets'>} state @param {string} type @param {string} name @param {string} sub
 */
export function cascadeSubcategoryDelete(state, type, name, sub){
  if(type==='expense') delete state.budgets[name+SUB_SEPARATOR+sub];
}

/** @param {CategoryState} state @param {string} name */
function isListed(state, name){
  return Object.values(state.categories).some(list=>Array.isArray(list) && list.includes(name));
}

/**
 * Call after the new name is in `state.categories[type]`.
 * @param {CategoryState} state @param {string} type @param {string} oldName @param {string} newName
 */
export function cascadeCategoryRename(state, type, oldName, newName){
  if(oldName===newName) return;
  state.recurring.forEach(r=>{ if(r.type===type && r.category===oldName) r.category=newName; });
  state.autoRules.forEach(r=>{ if(r.type===type && r.category===oldName) r.category=newName; });
  if(type==='expense'){
    const moved=Object.entries(state.budgets).filter(([k])=>k===oldName || k.startsWith(oldName+SUB_SEPARATOR));
    deleteLimits(state, oldName);
    deleteLimits(state, newName);
    for(const [k,v] of moved) state.budgets[newName+k.slice(oldName.length)]=v;
  }
  const oldKey=`${type}:${oldName}`;
  if(state.subcategories[oldKey]!==undefined){
    state.subcategories[`${type}:${newName}`]=state.subcategories[oldKey];
    delete state.subcategories[oldKey];
  }
  const icon=state.categoryIcons[oldName];
  const namesake=Object.entries(state.categories).some(([t,list])=>t!==type && Array.isArray(list) && list.includes(newName));
  if(icon!==undefined && !(namesake && state.categoryIcons[newName]!==undefined)) state.categoryIcons[newName]=icon;
  if(!isListed(state, oldName)) delete state.categoryIcons[oldName];
}

/**
 * Call after the name is out of `state.categories[type]`.
 * @param {CategoryState} state @param {string} type @param {string} name
 */
export function cascadeCategoryDelete(state, type, name){
  if(type==='expense') deleteLimits(state, name);
  delete state.subcategories[`${type}:${name}`];
  if(!isListed(state, name)) delete state.categoryIcons[name];
}
