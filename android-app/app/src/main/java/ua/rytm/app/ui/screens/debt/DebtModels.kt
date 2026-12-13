package ua.rytm.app.ui.screens.debt
import androidx.compose.runtime.Immutable

// 1:1 with js/debt.js's Debt/DebtEntry typedefs.
@Immutable
data class DebtEntry(
    val id: Long,
    val amount: String,
    val balance: Double,
    val date: String,
    /** [DebtEntryKind]: a payment lowers the balance, interest raises it, an adjustment changes it without money moving. */
    val kind: String = DebtEntryKind.PAYMENT,
)

/** Stored as `kind` on the entry; absent (older entries, the PWA) means a payment. */
object DebtEntryKind {
    const val PAYMENT = "payment"
    const val INTEREST = "interest"
    const val ADJUST = "adjust"

    fun of(value: Any?): String = when (value) { INTEREST -> INTEREST; ADJUST -> ADJUST; else -> PAYMENT }
}

val DebtEntry.isPayment: Boolean get() = kind == DebtEntryKind.PAYMENT

data class Debt(
    val id: Long,
    val name: String,
    val note: String,
    val currency: String,
    val startAmount: Double,
    val dueDate: String,
    /** Chronological (push) order, oldest first — same invariant js/debt.js's `entries` array relies on. */
    val entries: List<DebtEntry>,
    val direction: String = "owe",
    /** [dueDate] repeats every month on its day of month. */
    val dueMonthly: Boolean = false,
    /** Annual interest, percent; 0 = none (a loan between people). */
    val rate: Double = 0.0,
)

val Debt.owedToMe: Boolean get() = direction == "owed"

/** Open balances per currency, for one direction; settled debts drop out. */
fun List<Debt>.openTotals(owedToMe: Boolean): Map<String, Double> =
    filter { it.owedToMe == owedToMe && it.currentBalance() > 0 }
        .groupBy { it.currency }.mapValues { (_, list) -> list.sumOf { it.currentBalance() } }

/**
 * The due date that is next, as yyyy-MM-dd ("" when none). A monthly one repeats
 * on [Debt.dueDate]'s day of month, clamped to the month's last day, from
 * [Debt.dueDate] on. Same rule as nextDebtDueDate() in functions/lib/sweep.js,
 * which sends the reminder a day before.
 */
fun Debt.nextDueDate(today: java.time.LocalDate = java.time.LocalDate.now()): String {
    if (!dueMonthly || dueDate.isBlank()) return dueDate
    val first = runCatching { java.time.LocalDate.parse(dueDate) }.getOrNull() ?: return dueDate
    if (!first.isBefore(today)) return dueDate
    val anchor = first.dayOfMonth
    var month = java.time.YearMonth.from(today)
    repeat(2) {
        val candidate = month.atDay(minOf(anchor, month.lengthOfMonth()))
        if (!candidate.isBefore(today)) return candidate.toString()
        month = month.plusMonths(1)
    }
    return dueDate
}

fun Debt.currentBalance(): Double = entries.lastOrNull()?.balance ?: startAmount

/** Each entry with the balance before it (the loan's amount for the first one). */
private inline fun Debt.forEachChange(action: (DebtEntry, Double) -> Unit) {
    var prev = startAmount
    entries.forEach { e -> action(e, e.balance - prev); prev = e.balance }
}

/** What interest and adjustments added to the loan (negative when a discount took more off). */
fun Debt.addedTotal(): Double {
    var sum = 0.0
    forEachChange { e, change -> if (!e.isPayment) sum += change }
    return sum
}

/** Interest charged so far. */
fun Debt.interestTotal(): Double {
    var sum = 0.0
    forEachChange { e, change -> if (e.kind == DebtEntryKind.INTEREST) sum += change }
    return sum
}

/** The loan's amount plus everything charged on top: what the progress bar fills towards. */
fun Debt.totalOwed(): Double = startAmount + addedTotal()

/** Paid (or received) so far: only payments count, not interest or a changed amount. */
fun Debt.paid(): Double = totalOwed() - currentBalance()

/** Payments only; interest and adjustments are not payments. */
val Debt.paymentCount: Int get() = entries.count { it.isPayment }

/**
 * The entry's change to the balance as its amount says it: a payment lowers
 * it, interest raises it, an adjustment carries its own sign. Null for an
 * amount that is not a plain number (older free-text entries).
 */
fun DebtEntry.signedChange(): Double? = when (kind) {
    DebtEntryKind.INTEREST -> parsePlainDebtAmount(amount)
    DebtEntryKind.ADJUST -> parseSignedDebtAmount(amount)
    else -> parsePlainDebtAmount(amount)?.let { -it }
}

/** Pay of a typical shift (UAH) and the rates to convert a loan's currency with. */
@Immutable
data class ShiftScale(val payUah: Double, val rates: Map<String, Double>)

/**
 * How many shifts of work the rest of a loan I owe costs, rounded up; null for
 * money owed to me, a settled loan, or no paid shift type to measure with.
 */
fun Debt.shiftsToRepay(scale: ShiftScale?): Int? {
    if (owedToMe || scale == null || scale.payUah <= 0) return null
    val left = currentBalance().takeIf { it > 0 } ?: return null
    val uah = ua.rytm.app.data.convertCurrencyAmount(left, currency, "UAH", scale.rates)
    return kotlin.math.ceil(uah / scale.payUah).toInt().takeIf { it > 0 }
}

// Mirrors CLAUDE.md's DEBT_COLORS (js/core.js) chip-color rotation.
val DEBT_COLORS = listOf(0xFF1A8BA4, 0xFF10B981, 0xFF3B82F6, 0xFFF59E0B, 0xFFEC4899, 0xFF06B6D4)

/**
 * When every payment's balance was auto-filled from [oldStart] (start minus
 * the running sum of plain amounts, each by its kind), returns the same payments recounted from
 * [newStart]; otherwise null, so balances the user typed by hand stay. This
 * repairs a loan first saved without its amount, whose balances went below
 * zero, as soon as the amount is entered.
 */
fun rechainedEntries(entries: List<DebtEntry>, oldStart: Double, newStart: Double): List<DebtEntry>? {
    if (entries.isEmpty() || kotlin.math.abs(oldStart - newStart) < 0.005) return null
    var old = oldStart
    var new = newStart
    return entries.map { e ->
        val change = e.signedChange() ?: return null
        old += change
        if (kotlin.math.abs(old - e.balance) >= 0.005) return null
        new += change
        e.copy(balance = kotlin.math.round(new * 100) / 100)
    }
}

/** A payment removed by a swipe, kept until its undo bar closes. */
data class DeletedEntry(val debtId: Long, val entry: DebtEntry)
