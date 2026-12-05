package ua.rytm.app.ui.screens.debt

/** Months to pay a loan off and the interest paid on the way. */
data class InterestPayoff(val months: Int, val interest: Double)

/**
 * Interest on a loan with an annual [Debt.rate]: monthly compounding on the
 * balance, a fixed monthly payment. Payments are what the user types as the
 * payment amount (gross), not the balance drop, which already has interest
 * taken out.
 */
object DebtInterest {
    const val DAYS_PER_MONTH = 30.4375
    private const val MAX_MONTHS = 1200

    /** Interest the current balance accrues in one month. */
    fun monthly(balance: Double, ratePct: Double): Double = if (balance <= 0 || ratePct <= 0) 0.0 else balance * ratePct / 1200

    /** Null when the payment never clears the loan (it does not cover the interest). */
    fun payoff(balance: Double, ratePct: Double, monthlyPayment: Double): InterestPayoff? {
        if (balance <= 0) return InterestPayoff(0, 0.0)
        if (monthlyPayment <= 0) return null
        val r = ratePct.coerceAtLeast(0.0) / 1200
        var b = balance
        var interest = 0.0
        var months = 0
        while (b > 0.005) {
            val i = b * r
            if (monthlyPayment <= i || months >= MAX_MONTHS) return null
            interest += i
            b += i - monthlyPayment
            months++
        }
        return InterestPayoff(months, interest)
    }

    /**
     * Median of the last [DebtPaceCalc.WINDOW] payment amounts that are plain
     * numbers, as a monthly sum at the usual gap between payments (30 days
     * when unknown).
     */
    fun typicalMonthlyPayment(entries: List<DebtEntry>, gapDays: Long?): Double? {
        val amounts = entries.filter { it.isPayment }.mapNotNull { parsePlainDebtAmount(it.amount) }.filter { it > 0 }.takeLast(DebtPaceCalc.WINDOW)
        if (amounts.isEmpty()) return null
        val s = amounts.sorted()
        val median = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        return perMonth(median, gapDays)
    }

    fun perMonth(payment: Double, gapDays: Long?): Double = payment * DAYS_PER_MONTH / (gapDays?.takeIf { it > 0 } ?: 30L)

    /** A round monthly sum about twice [monthly], for «what if I paid more». */
    fun whatIfMonthly(monthly: Double): Double = DebtPaceCalc.whatIfPayment(monthly)
}
