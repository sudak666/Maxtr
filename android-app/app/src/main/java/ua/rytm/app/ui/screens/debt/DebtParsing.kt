package ua.rytm.app.ui.screens.debt

import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val plainPaymentPattern = Regex("^\\d+([.,]\\d+)?$")

/** The PWA's plain-number payment check, plus the decimal comma Ukrainian keyboards type (stored normalized to '.'). */
fun parsePlainDebtAmount(value: String): Double? {
    val trimmed = value.trim()
    if (!plainPaymentPattern.matches(trimmed)) return null
    return trimmed.replace(',', '.').toDoubleOrNull()
}

private val signedPattern = Regex("^[+\\-−]?\\d+([.,]\\d+)?$")

/** An adjustment's amount: a plain number with an optional sign ("+2000", "-1500", "−1500"). */
fun parseSignedDebtAmount(value: String): Double? {
    val trimmed = value.trim()
    if (!signedPattern.matches(trimmed)) return null
    val negative = trimmed.startsWith("-") || trimmed.startsWith("−")
    val n = trimmed.trimStart('+', '-', '−').replace(',', '.').toDoubleOrNull() ?: return null
    return if (negative) -n else n
}

/** "+2000" / "-1500": how an adjustment is stored, so the PWA shows the sign too. */
fun formatSignedDebtNumber(v: Double): String = (if (v > 0) "+" else "") + formatDebtNumber(v)

private val debtDisplayDate = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** An entry's date, stored as dd.MM.yyyy (older data: ISO); null for free text. */
fun parseDebtEntryDate(value: String): LocalDate? {
    val trimmed = value.trim()
    return runCatching { LocalDate.parse(trimmed, debtDisplayDate) }.getOrNull()
        ?: runCatching { LocalDate.parse(trimmed) }.getOrNull()
}

/** Payment dates remain textual dd.MM.yyyy like the PWA; existing free text is preserved. */
fun normalizeDebtEntryDate(value: String): String {
    val trimmed = value.trim()
    return runCatching { LocalDate.parse(trimmed).format(debtDisplayDate) }.getOrDefault(trimmed)
}

/** The balance after [amount]: lower for a payment, higher when [raises] (interest). */
fun autoDebtBalance(currentBalance: Double, amount: String, raises: Boolean = false): String {
    val parsed = parsePlainDebtAmount(amount) ?: return ""
    return formatDebtNumber(if (raises) currentBalance + parsed else currentBalance - parsed)
}

/** The amount a new balance implies; empty unless the balance moved the kind's way (down, or up when [raises]). */
fun autoDebtAmount(currentBalance: Double, balance: String, raises: Boolean = false): String {
    val parsed = parsePlainDebtAmount(balance) ?: return ""
    val moved = if (raises) parsed - currentBalance else currentBalance - parsed
    return if (moved > 0) formatDebtNumber(moved) else ""
}
