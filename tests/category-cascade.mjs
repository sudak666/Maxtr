// Pure Node test of js/category-cascade.js (audit 2026-12-22, MON-3/MON-4).
import assert from 'node:assert/strict';
import { cascadeCategoryDelete, cascadeCategoryRename, cascadeSubcategoryDelete } from '../js/category-cascade.js';

const seed = () => ({
  categories: { income: ['Інше'], expense: ['Інше', 'Їжа'] },
  budgets: { 'Інше': 500, 'Інше › Кава': 100, 'Їжа': 900, 'Їжа › Кафе': 200 },
  subcategories: { 'income:Інше': ['А'], 'expense:Інше': ['Кава'], 'expense:Їжа': ['Кафе'] },
  categoryIcons: { 'Інше': 'gift', 'Їжа': 'cart' },
  recurring: [{ type: 'expense', category: 'Їжа' }, { type: 'income', category: 'Інше' }],
  autoRules: [{ type: 'expense', keyword: 'атб', category: 'Їжа' }, { type: 'income', keyword: 'x', category: 'Інше' }],
});

{ // Expense rename: limits, subcategories, icon, recurring and rules follow.
  const s = seed();
  s.categories.expense[1] = 'Продукти';
  cascadeCategoryRename(s, 'expense', 'Їжа', 'Продукти');
  assert.deepEqual(s.budgets, { 'Інше': 500, 'Інше › Кава': 100, 'Продукти': 900, 'Продукти › Кафе': 200 });
  assert.deepEqual(s.subcategories['expense:Продукти'], ['Кафе']);
  assert.deepEqual(s.categoryIcons, { 'Інше': 'gift', 'Продукти': 'cart' });
  assert.equal(s.recurring[0].category, 'Продукти');
  assert.equal(s.autoRules[0].category, 'Продукти');
}
{ // P3-1: a deleted subcategory takes its limit along; an income namesake has none.
  const s = seed();
  cascadeSubcategoryDelete(s, 'income', 'Інше', 'Кава');
  assert.deepEqual(s.budgets, seed().budgets);
  cascadeSubcategoryDelete(s, 'expense', 'Інше', 'Кава');
  assert.deepEqual(s.budgets, { 'Інше': 500, 'Їжа': 900, 'Їжа › Кафе': 200 });
}
{ // Income rename leaves the expense namesake's limits and icon alone.
  const s = seed();
  s.categories.income[0] = 'Різне';
  cascadeCategoryRename(s, 'income', 'Інше', 'Різне');
  assert.deepEqual(s.budgets, seed().budgets);
  assert.equal(s.categoryIcons['Інше'], 'gift');
  assert.equal(s.categoryIcons['Різне'], 'gift');
  assert.deepEqual(s.subcategories['expense:Інше'], ['Кава']);
  assert.deepEqual(s.subcategories['income:Різне'], ['А']);
}
{ // Saving the same name keeps the limit (it used to be deleted).
  const s = seed();
  cascadeCategoryRename(s, 'expense', 'Їжа', 'Їжа');
  assert.deepEqual(s, seed());
}
{ // Income delete keeps the expense limits and icon; the expense delete drops them.
  const s = seed();
  s.categories.income = [];
  cascadeCategoryDelete(s, 'income', 'Інше');
  assert.deepEqual(s.budgets, seed().budgets);
  assert.equal(s.categoryIcons['Інше'], 'gift');
  s.categories.expense = ['Їжа'];
  cascadeCategoryDelete(s, 'expense', 'Інше');
  assert.deepEqual(s.budgets, { 'Їжа': 900, 'Їжа › Кафе': 200 });
  assert.equal(s.categoryIcons['Інше'], undefined);
}
console.log('5 category cascade checks passed');
