package ua.rytm.app.bank

/**
 * A transaction guessed from a bank app's push. Never saved on its own — it
 * only pre-fills the new-transaction form the user confirms.
 */
data class BankSuggestion(
    val isIncome: Boolean,
    val amount: Double,
    val currency: String,
    val merchant: String?,
    val account: String? = null,
    /** What the bank says is on the account after this payment («Доступно: 460.13UAH»), in [currency]. */
    val balance: Double? = null,
)

/**
 * Format-tolerant parser for Ukrainian bank pushes (Monobank, ПУМБ, Privat,
 * A-Bank, Sense, Oschad…). Banks change their wording often and we have no
 * sample corpus, so instead of per-bank templates it looks for:
 *  - the first money amount with a currency (₴, грн, UAH, $, USD, €, EUR);
 *    an amount right after "баланс"/"залишок"/"доступно" is the balance: never
 *    the payment, kept as [BankSuggestion.balance] (a credit "ліміт" is dropped);
 *  - direction from the sign (−/-/+) or keywords (списання, оплата, покупка
 *    → expense; зарахування, поповнення, надходження, переказ від → income);
 *  - the merchant: the first remaining line that is not an amount, balance
 *    or card mask.
 * Anything it can't place returns null — no guess is better than a wrong one.
 */
object BankNotificationParser {
    /** Packages whose notifications are read; nothing else ever is. */
    val BANK_PACKAGES = setOf(
        "com.ftband.mono",                 // monobank
        "com.fuib.android.spot.online",    // ПУМБ
        "ua.privatbank.ap24",              // Приват24
        "ua.com.abank",                    // A-Bank
        "com.sensebank.mobile",            // Sense Bank
        "ua.oschadbank.online",            // Ощад 24/7
        "ua.raiffeisen.myraif",            // Raiffeisen
        "com.izibank.app",                 // izibank
    )

    /**
     * Google Pay's tap-to-pay pushes come from Play services, which posts much
     * else too: only its payment channels are read ([isPaymentNotification]).
     */
    const val GPAY_PACKAGE = "com.google.android.gms"

    /**
     * The Google Wallet app posts the same purchase itself on newer phones
     * («MAHAZYN 257» / «1 023,37 грн – PUMB Visa ••7343», channel
     * `tapandpay.transactions.low`, seen on the owner's A51 2026-12-11);
     * Play services' `gms.pay` channel stayed silent there.
     */
    const val WALLET_PACKAGE = "com.google.android.apps.walletnfcrel"

    /** Google Pay / Wallet: pushes only what the phone itself paid. */
    fun isPhonePay(packageName: String): Boolean = packageName == GPAY_PACKAGE || packageName == WALLET_PACKAGE

    /** A bank app's push, or Google Pay's payment one; nothing else is ever read. */
    fun isPaymentNotification(packageName: String, channelId: String?): Boolean =
        packageName in BANK_PACKAGES ||
            (packageName == GPAY_PACKAGE && channelId?.startsWith("gms.pay") == true) ||
            (packageName == WALLET_PACKAGE && channelId?.startsWith("tapandpay.transactions") == true)

    /** Words a user is likely to put in a wallet's name for each bank ("monobank", "Картка ПУМБ"). */
    private val bankNameWords = mapOf(
        "com.ftband.mono" to listOf("mono", "моно"),
        "com.fuib.android.spot.online" to listOf("пумб", "pumb", "fuib"),
        "ua.privatbank.ap24" to listOf("приват", "privat"),
        "ua.com.abank" to listOf("a-bank", "а-банк", "абанк", "abank"),
        "com.sensebank.mobile" to listOf("sense", "сенс"),
        "ua.oschadbank.online" to listOf("ощад", "oschad"),
        "ua.raiffeisen.myraif" to listOf("райф", "raif"),
        "com.izibank.app" to listOf("izi", "ізі"),
    )

    fun bankWords(packageName: String?): List<String> = bankNameWords[packageName].orEmpty()

    private val currencyMap = mapOf("₴" to "UAH", "грн" to "UAH", "uah" to "UAH", "$" to "USD", "usd" to "USD", "€" to "EUR", "eur" to "EUR")
    private const val CUR = "(₴|грн\\.?|uah|usd|eur|\\$|€)"
    // sign? number (spaces/nbsp as thousands, , or . decimals) currency — or currency before the number.
    private val amountAfter = Regex("([−\\-+]?)\\s*(\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)[ \\u00A0\\u202F]*$CUR", RegexOption.IGNORE_CASE)
    // Number and currency on one line: «MAHAZYN 257⏎UAH 474.67» read 257 (Google Pay, 2026-12-09).
    private val amountBefore = Regex("([−\\-+]?)\\s*$CUR[ \\u00A0\\u202F]*(\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val balanceWords = Regex("(баланс|залишок|доступно|ліміт|balance|available|limit)\\s*:?\\s*$", RegexOption.IGNORE_CASE)
    private val limitWords = Regex("(ліміт|limit)\\s*:?\\s*$", RegexOption.IGNORE_CASE)
    private val expenseWords =Regex("списан|оплат|покупк|купівл|платіж|зняття|переказ на|withdraw|purchase|payment", RegexOption.IGNORE_CASE)
    private val incomeWords = Regex("зарахуван|поповнен|надходжен|переказ від|повернен|refund|received", RegexOption.IGNORE_CASE)
    private val senderLine = Regex("(^|\\n)\\s*від\\s*:", RegexOption.IGNORE_CASE)
    private val declinedWords = Regex("відхилен|не вдалося|не пройш|недостатньо коштів|declined|failed|unsuccessful|insufficient", RegexOption.IGNORE_CASE)
    private val cashbackWords =Regex("кешбек|cashback", RegexOption.IGNORE_CASE)
    private val cardMask = Regex("\\*{1,4}\\d{2,4}|\\d{4}\\s?\\*{2,}|[•∙]{2,}\\s?\\d{2,4}")
    // Banks write «*5536»; Google Pay «Mastercard •••• 5536».
    private val accountMask = Regex("\\*(\\d{2,4})|[•∙]{2,}\\s?(\\d{4})")
    private val cardBrand = Regex("^(visa|mastercard|maestro|google pay|гаманець|wallet)\\b.*", RegexOption.IGNORE_CASE)

    fun parse(packageName: String, title: String?, text: String?): BankSuggestion? {
        if (packageName !in BANK_PACKAGES && !isPhonePay(packageName)) return null
        val full = listOfNotNull(title, text).joinToString("\n").trim()
        if (full.isEmpty()) return null

        var sign = ""; var number: String? = null; var cur: String? = null; var start = -1; var end = -1
        var balance: Pair<Double, String>? = null
        val candidates = (amountAfter.findAll(full).map { m -> Triple(m, m.groupValues[1], m.groupValues[2] to m.groupValues[3]) } +
            amountBefore.findAll(full).map { m -> Triple(m, m.groupValues[1], m.groupValues[3] to m.groupValues[2]) })
            .sortedBy { it.first.range.first }
        for ((m, s, numCur) in candidates) {
            val before = full.substring(0, m.range.first)
            if (balanceWords.containsMatchIn(before.takeLast(30))) {
                if (balance == null && !limitWords.containsMatchIn(before.takeLast(30))) {
                    toNumber(numCur.first)?.let { v -> balance = (if (s == "-" || s == "−") -v else v) to numCur.second }
                }
                continue
            }
            if (number == null) { sign = s; number = numCur.first; cur = numCur.second; start = m.range.first; end = m.range.last + 1 }
        }
        val amount = number?.let(::toNumber)?.takeIf { it > 0 } ?: return null
        val currency = currencyOf(cur)
        // A declined payment moved no money.
        if (declinedWords.containsMatchIn(full)) return null

        val isIncome = when {
            sign == "+" -> true
            sign == "-" || sign == "−" -> false
            incomeWords.containsMatchIn(full) -> true
            // monobank incoming transfer: "👉💳 1.00₴" / "Від: Ім'я Прізвище" (seen live 07.10).
            senderLine.containsMatchIn(full) -> true
            // "Кешбек 1.50₴" under a purchase is not income; only a push that leads with cashback is.
            cashbackWords.containsMatchIn(full.substring(0, end)) -> true
            expenseWords.containsMatchIn(full) -> false
            // Google Pay pushes only what the phone paid: «KOLO · 260,50 грн».
            isPhonePay(packageName) -> false
            else -> return null
        }

        // Replaced by a line break, not removed: "АТБ 250 грн. Баланс…" must not glue the merchant to the balance.
        val rest = full.replaceRange(start, end, "\n")
        val merchant = rest.split(Regex("[\\n·|]|\\.\\s"))
            .map { cleanMerchant(it.trim().trim(',', '.', ':', '—', '-').trim()) }
            .firstOrNull { line ->
                line.length in 2..60 &&
                    !line.contains(Regex("баланс|залишок|доступно|ліміт|кешбек|cashback|balance|available", RegexOption.IGNORE_CASE)) &&
                    !amountAfter.containsMatchIn(line) && !amountBefore.containsMatchIn(line) &&
                    !cardMask.containsMatchIn(line) && !line.startsWith("Картка", ignoreCase = true) &&
                    !cardBrand.matches(line) &&
                    line.any { it.isLetter() }
            }
        // Card/account mask ("*5536"), shown on transfer suggestions as "*5536 → *3924".
        val account = accountMask.find(full)?.let { m -> "*" + m.groupValues[1].ifEmpty { m.groupValues[2] } }
        // A balance in another currency than the payment can't be checked against one wallet.
        val bal = balance?.takeIf { currencyOf(it.second) == currency }?.first
        return BankSuggestion(isIncome, amount, currency, merchant, account, bal)
    }

    private fun toNumber(raw: String): Double? = raw.replace(Regex("[ \\u00A0\\u202F]"), "").replace(',', '.').toDoubleOrNull()

    private fun currencyOf(raw: String?): String = raw?.lowercase()?.trimEnd('.')?.let { currencyMap[it] } ?: "UAH"

    /** Drops leading verbs ("Оплата", "Покупка в") so the comment reads as a place. */
    private fun cleanMerchant(s: String): String =
        s.replace(Regex("^(оплата|покупка|купівля|списання|надходження|зарахування|поповнення|платіж|переказ)\\s*(в|у|на|від)?\\s*:?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^(від|в|у)\\s*:?\\s+", RegexOption.IGNORE_CASE), "").trim()
}
