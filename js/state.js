// @ts-check
// Shared mutable app state — every field here used to be its own
// top-level `let` binding in the original single-file index.html. Unified
// into one object (rather than individual `export let x`) because ES
// modules only allow a module to reassign bindings it declared itself;
// many of these fields are reassigned from several different files
// (e.g. fbLoadNow() in firebase-sync.js resets almost all of them), which
// plain `export let x` cannot support. A plain property write
// (`AppState.x = value`) has no such restriction.
//
// This file intentionally has no imports of its own (see the
// COLOCATE_CONST_NAMES note in the generator script this was produced by)
// — every other split file transitively depends on state.js, so if IT had
// a circular dependency back on any of them, AppState's top-level
// initialization could run into a temporal-dead-zone ReferenceError
// depending on module evaluation order. Keeping this file dependency-free
// avoids that class of bug entirely rather than relying on getting the
// evaluation order right.
// rates/converter/analytics moved into #tools-modal (see CLAUDE.md's
// Finance-tab-widgets section) and are no longer part of the
// show/hide+reorder widget system. dailyTip/cryptoTop (js/dashboard-widgets.js)
// added alongside goals so the Widgets manager has more than one item.
/** @typedef {{id: string, name: string, color: string, icon: string, currency?: string, kind?: string, openingBalance?: number, inCapital?: boolean, inStats?: boolean}} Wallet */
/** @typedef {{id: string, name: string, short: string, code?: string, color: string, amount: number, hours: number, isOff?: boolean}} ShiftType */
/** @typedef {{id: string, name: string, avatar?: string, createdAt?: number, kind?: 'shared', ownerUid?: string}} ProfileMeta */
/** @typedef {{id: string, name: string, color: string}} Tag */
/** @typedef {{id: string, type: string, keyword: string, category: string}} AutoRule */
/** @typedef {{id: string, walletId: string, targetAmount: number, targetDate: string}} Goal */

export const WIDGET_ORDER_DEFAULT = ['goals', 'dailyTip', 'cryptoTop'];
export const LANG_CALENDAR = {
  uk:{
    months:['Січень','Лютий','Березень','Квітень','Травень','Червень','Липень','Серпень','Вересень','Жовтень','Листопад','Грудень'],
    monthsShort:['Січ','Лют','Бер','Кві','Тра','Чер','Лип','Сер','Вер','Жов','Лис','Гру'],
    weekdays:['Пн','Вт','Ср','Чт','Пт','Сб','Нд'],
  },
  en:{
    months:['January','February','March','April','May','June','July','August','September','October','November','December'],
    monthsShort:['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'],
    weekdays:['Mo','Tu','We','Th','Fr','Sa','Su'],
  }
};

/**
 * The financial month `offset` months back. Mirrors Android's FinancialMonth;
 * `until` is exclusive and dates compare as plain "yyyy-MM-dd" strings.
 * @param {number} [offset]
 * @returns {{from: string, until: string, has: (date: string|undefined) => boolean}}
 */
export function financialMonth(offset=0){
  const day=AppState.monthStartDay, now=new Date();
  const m=now.getMonth()-offset-(now.getDate()<day?1:0);
  /** @param {number} month */
  const iso=month=>{ const d=new Date(now.getFullYear(),month,day); return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`; };
  const from=iso(m), until=iso(m+1);
  return {from, until, has:date=>{ const d=(date||'').slice(0,10); return !!d&&d>=from&&d<until; }};
}

/**
 * False for entries of a wallet switched out of statistics.
 * @param {{wallet?: string}} t
 */
export function inStats(t){ return !AppState.wallets.some(w=>w.id===t.wallet&&w.inStats===false); }

export const AppState = {
  /** @type {import('firebase/auth').User | null} */
  currentUser: null,
  activeProfileId: 'default',
  // Set only while viewing a *shared* profile (see js/firebase-sync.js's
  // "SHARED PROFILES" section) — the uid of the account that actually owns
  // the data at users/{activeProfileOwnerUid}/max_tracker/{doc}@{activeProfileId}.
  // null for the current account's own profiles (local or 'default'),
  // which is the overwhelmingly common case and always was, pre-sharing.
  /** @type {string | null} */
  activeProfileOwnerUid: null,
  // The current account's permission level on the active profile —
  // 'editor' (full read/write, the default/only behavior before granular
  // permissions existed) or 'viewer' (read-only). Always 'editor' for your
  // own profiles (including 'default'); only ever 'viewer' while
  // activeProfileOwnerUid is set AND the owner explicitly downgraded you.
  // Loaded from shared_members@{profileId}'s roles map on switchProfile()
  // — see js/firebase-sync.js's loadActiveProfileRole().
  activeProfileRole: 'editor',
  /** @type {{list: ProfileMeta[], updatedAt: number}} */
  profilesMeta: {list:[{id:'default', name:''}], updatedAt:0},
  /** @type {Record<string, string[]>} */
  shifts: {},
  /** @type {any[]} */
  transactions: [],
  /** @type {any[]} */
  recurring: [],
  currentFinanceType: 'income',
  /** @type {string | number | null} */
  editingTxId: null,
  /** @type {string | null} */
  selectedDateKey: null,
  financeChartSeries: 'net',
  txFilter: 'all',
  txPeriodFilter: 'all',
  txSearch: '',
  /** @type {ReturnType<typeof setTimeout> | null} */
  fbTimer: null,
  /** @type {ShiftType[]} */
  shiftTypes: [],
  autoFillSchedule: {enabled:false, typeId:'', pattern:'every', anchorDate:''},
  /** @type {Wallet[]} */
  wallets: [],
  /** @type {Record<string, string[]>} */
  categories: {income:[], expense:[]},
  /** @type {Record<string, number>} */
  budgets: {},
  /** @type {Record<string, string[]>} */
  subcategories: {},
  // Manual per-category icon override, keyed by category name (same
  // name-only keying categoryColor/categoryIcon already use — see
  // categoryIcon() in core.js, which checks this before its own
  // exact-name/keyword/hash fallbacks). Set via the icon picker in
  // settings-managers.js.
  /** @type {Record<string, string>} */
  categoryIcons: {},
  /** @type {Record<string, number>} */
  currencyRates: {},
  /** @type {Tag[]} */
  tags: [],
  /** @type {string[]} */
  selectedTagIds: [],
  profile: {nickname:'', avatar:''},
  subscription: {plan:'free', expiresAt:null},
  // Shifts hero-metric earnings target. Used to be a hardcoded constant
  // (core.js's SALARY_GOAL) on both platforms — made editable per
  // ANDROID_MIGRATION.md step 52's design-audit follow-up (§3.10), since
  // it's an obviously personal figure, not a shared default. 20000 is a
  // bootstrap default only (state.js has zero imports of its own, so this
  // can't reference core.js's DEFAULT_SALARY_GOAL directly — kept in sync
  // by convention, same as this file's other duplicated defaults).
  salaryGoal: 20000,
  /** Day the financial month starts; set from Android, read-only here. */
  monthStartDay: 1,
  /** @type {Record<string, boolean>} */
  widgets: {rates:true, converter:true, analytics:true, chart:true, goals:true, dailyTip:true, cryptoTop:false},
  widgetOrder: WIDGET_ORDER_DEFAULT.slice(),
  notifSettings: {enabled:false, time:'21:00', budgetAlerts:false, recurringAlerts:false, debtAlerts:false, weeklySummary:false, timeZone:'UTC'},
  /** @type {string | null} */
  txCategoryFilter: null,
  /** @type {AutoRule[]} */
  autoRules: [],
  /** @type {Goal[]} */
  goals: [],
  catBackfillDone: false,
  catLegacyMerged: false,
  // One-time flag: has the finance doc's legacy `data` array already been
  // copied into the `transactions` Firestore subcollection? See
  // MIGRATION_PLAN_transactions.md / CLAUDE.md's Firebase data model
  // section. Same pattern as catBackfillDone/catLegacyMerged above — persisted
  // in the finance doc so this only ever runs once per account/profile, and
  // (critically) so an account that migrates and then deletes every
  // transaction doesn't get its stale legacy `data` array re-migrated back
  // in on a later load.
  txMigrated: false,
  /** @type {any[]} */
  /** @type {any[]} */
  debts: [],
  /** @type {any} */
  currentDebtId: null,
  MONTHS: LANG_CALENDAR[window.currentLang].months,
  MONTHS_SHORT: LANG_CALENDAR[window.currentLang].monthsShort,
  WEEKDAYS: LANG_CALENDAR[window.currentLang].weekdays,
  /** @type {{kind: string, id: string} | null} */
  colorPickTarget: null,
  /** @type {string | null} */
  avatarPickTargetProfileKey: null,
  /** @type {Record<string, number>} */
  lastKnownUpdatedAt: {shifts:0, finance:0, debt:0},
  authMode: 'login',
  pinUnlocked: false,
  onboardIndex: 0,
  initialized: false,
  activeSettingsGroup: 'all',
  selectsEnhanced: false,
  /** @type {((value: string | boolean | null) => void) | null} */
  __dlgResolve: null,
  /** @type {(HTMLElement & {_returnFocusTo?: HTMLElement | null})[]} */
  openModalStack: [],
  /** @type {string | null} */
  expandedShiftTypeId: null,
  ratesSource: 'nbu',
  catMgrType: 'expense',
  /** @type {number | null} */
  expandedCatIdx: null,
  /** @type {number | null} */
  catActionIdx: null,
  /** @type {string | null} */
  expandedRuleId: null,
  /** @type {string | null} */
  expandedWalletId: null,
  /** @type {string | null} */
  expandedRecurringId: null,
  /** @type {string | null} */
  expandedBudgetCat: null,
  /** @type {string | null} */
  expandedGoalId: null,
  showNewGoalForm: false,
  /** @type {import('firebase/messaging').Messaging | null} */
  messagingInstance: null,
  analyticsPeriod: 'month',
  /** @type {number | null} */
  debtEntryEditId: null,
};

/**
 * A loan's currency as a code. Older PWA loans stored a symbol ("$", "грн");
 * Android stores codes, so both clients read either. Same as Android's
 * debtCurrencyCode() (DebtSyncRepository.kt).
 * @param {string | undefined | null} v
 * @returns {string}
 */
export function debtCurrencyCode(v){
  const s=(v||'').trim();
  if(!s||s==='грн'||s==='₴') return 'UAH';
  if(s==='$') return 'USD';
  if(s==='€') return 'EUR';
  if(s==='£') return 'GBP';
  return s;
}

/**
 * The due date that is next, yyyy-MM-dd ('' when none). A monthly one
 * (`dueMonthly`, set on Android) repeats on dueDate's day of month, clamped to
 * the month's last day. Same rule as nextDebtDueDate() in functions/lib/sweep.js.
 * @param {{dueDate?: string, dueMonthly?: boolean}} d
 * @param {string} today yyyy-MM-dd
 * @returns {string}
 */
export function nextDebtDueDate(d, today){
  const due=typeof d.dueDate==='string'?d.dueDate:'';
  if(!d.dueMonthly||!/^\d{4}-\d{2}-\d{2}$/.test(due)||due>=today) return due;
  const anchor=Number(due.slice(8,10));
  let y=Number(today.slice(0,4)), m=Number(today.slice(5,7));
  for(let i=0;i<2;i++){
    const last=new Date(Date.UTC(y,m,0)).getUTCDate();
    const c=`${y}-${String(m).padStart(2,'0')}-${String(Math.min(anchor,last)).padStart(2,'0')}`;
    if(c>=today) return c;
    m+=1; if(m>12){ m=1; y+=1; }
  }
  return due;
}
