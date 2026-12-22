package ua.rytm.app.ui.screens.finance

data class BudgetExceededFeedback(val category: String, val spent: Double, val limit: Double)

fun budgetExceededFeedback(category: String, limit: Double?, existingMonthAmountsUah: List<Double>, savedAmountUah: Double): BudgetExceededFeedback? {
    if (limit == null || limit <= 0) return null
    val spent = existingMonthAmountsUah.sum() + savedAmountUah
    return if (isOverBudget(spent, limit)) BudgetExceededFeedback(category, spent, limit) else null
}

/**
 * The first limit the just [saved] expenses broke: each category, then its
 * subcategory. A split entry is several operations, so all its parts count.
 * [counted] is every stored operation of the wallets that count in statistics
 * and [countsIn] says whether a saved one does; [inMonth] is the current
 * financial month. (Until 2026-12-22 the subcategory check sat behind an
 * `else null ?:` and never ran: audit MON-2.)
 */
fun brokenLimit(
    saved: List<Transaction>,
    counted: List<Transaction>,
    budgets: Map<String, Double>,
    countsIn: (Transaction) -> Boolean,
    inMonth: (String) -> Boolean,
    toUah: (Double, String) -> Double,
): BudgetExceededFeedback? {
    val fresh = saved.filter { it.type == TxType.EXPENSE && countsIn(it) && inMonth(it.date) }
    val savedIds = saved.mapTo(HashSet()) { it.id }
    val before = counted.filter { it.id !in savedIds && it.type == TxType.EXPENSE && inMonth(it.date) }
    fun check(label: String, key: String, same: (Transaction) -> Boolean) = budgetExceededFeedback(
        label, budgets[key], before.filter(same).map { toUah(it.amount, it.currency) }, fresh.filter(same).sumOf { toUah(it.amount, it.currency) },
    )
    return fresh.firstNotNullOfOrNull { t -> check(t.category, t.category) { it.category == t.category } }
        ?: fresh.firstNotNullOfOrNull { t ->
            val sub = t.subcategory ?: return@firstNotNullOfOrNull null
            check("${t.category}: $sub", ua.rytm.app.data.subBudgetKey(t.category, sub)) { it.category == t.category && it.subcategory == sub }
        }
}

/** Compared in kopecks: 16.10 + 70.20 as Doubles is 86.30000000000001, not over an 86.30 limit. Same rule as the PWA and the push sweep. */
fun isOverBudget(spent: Double, limit: Double): Boolean = Math.round(spent * 100) > Math.round(limit * 100)

enum class BudgetPace { ON_TRACK, AHEAD, OVER }

/**
 * Colour by pace, not by a fixed share: 78 % spent on day 26 of 30 is on
 * track, 60 % on day 5 is not. Amber when spending runs ten points ahead of
 * the month and is past half the limit, or from 90 % whatever the day; red
 * once over. [elapsed] is the share of the budget month gone, 0..1.
 */
fun budgetPace(spent: Double, limit: Double, elapsed: Double): BudgetPace {
    if (limit <= 0) return BudgetPace.ON_TRACK
    if (isOverBudget(spent, limit)) return BudgetPace.OVER
    val share = spent / limit
    return if (share >= 0.9 || (share >= 0.5 && share > elapsed + 0.1)) BudgetPace.AHEAD else BudgetPace.ON_TRACK
}

/** Share of the current budget month gone by the end of [today], 0..1. */
fun budgetMonthElapsed(today: java.time.LocalDate): Double {
    val month = ua.rytm.app.data.FinancialMonth.of(today)
    val total = java.time.temporal.ChronoUnit.DAYS.between(ua.rytm.app.data.FinancialMonth.firstDay(month), ua.rytm.app.data.FinancialMonth.lastDay(month)) + 1
    return (ua.rytm.app.data.FinancialMonth.dayNumber(today).toDouble() / total).coerceIn(0.0, 1.0)
}
