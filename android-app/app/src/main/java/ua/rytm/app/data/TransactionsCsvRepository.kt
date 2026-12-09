package ua.rytm.app.data

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.TransactionEntity
import java.time.LocalDate
import java.util.UUID

enum class CsvImportErrorReason { TOO_FEW_COLUMNS, UNKNOWN_TYPE, UNKNOWN_WALLET, INVALID_AMOUNT, INVALID_DATE, SAME_WALLETS, INVALID_TRANSFER_AMOUNT, AMOUNT_TOO_LARGE, TEXT_TOO_LONG }

/**
 * The limits firestore.rules enforces on a transaction (and the PWA's import
 * checks via validateTransactionDraft). A row past them would be saved to Room
 * and then rejected by the server together with its whole 450-row batch.
 */
internal fun csvRowLimitError(amount: Double, targetAmount: Double?, category: String, subcategory: String?, comment: String): CsvImportErrorReason? =
    when (ua.rytm.app.ui.screens.finance.validateTransactionDraft(
        ua.rytm.app.ui.screens.finance.TransactionDraft(amount = amount, date = "2000-01-01", walletId = "w", category = category, subcategory = subcategory, comment = comment),
        isTransfer = false,
    )) {
        ua.rytm.app.ui.screens.finance.TxValidationError.AMOUNT_TOO_LARGE -> CsvImportErrorReason.AMOUNT_TOO_LARGE
        ua.rytm.app.ui.screens.finance.TxValidationError.COMMENT_TOO_LONG, ua.rytm.app.ui.screens.finance.TxValidationError.CATEGORY_TOO_LONG -> CsvImportErrorReason.TEXT_TOO_LONG
        else -> if (targetAmount != null && !isStoredAmountValid(targetAmount)) CsvImportErrorReason.AMOUNT_TOO_LARGE else null
    }
data class CsvImportError(val row: Int, val reason: CsvImportErrorReason, val detail: String? = null)
data class CsvImportPreview(
    val transactions: List<TransactionEntity>,
    val errors: List<CsvImportError>,
    val totalsGap: Pair<Double, Double>? = null,
    val wallets: List<ua.rytm.app.ui.screens.finance.Wallet> = emptyList(),
    /** Stored operations a statement gives the bank's real amount (pushed at an estimate). */
    val corrected: List<TransactionEntity> = emptyList(),
    /** The statement itself, so a different wallet chip re-plans it. */
    val statement: Statement? = null,
)

internal data class CsvDialect(val header: List<String>, val income: String, val expense: String, val transfer: String)

internal fun csvDialect(language: String) = if (language == "en") CsvDialect(
    listOf("Date", "Type", "Category", "Subcategory", "Wallet", "Amount", "Currency", "To wallet", "Transfer amount", "Transfer currency", "Comment"),
    "Income", "Expense", "Transfer",
) else CsvDialect(
    listOf("Дата", "Тип", "Категорія", "Підкатегорія", "Гаманець", "Сума", "Валюта", "Куди", "Сума переказу", "Валюта переказу", "Коментар"),
    "Дохід", "Витрата", "Переказ",
)

/** The Android counterpart of analytics-csv.js's deliberately small CSV dialect. */
class TransactionsCsvRepository(
    private val db: RytmDatabase,
    private val firestore: FirebaseFirestore,
) {
    suspend fun export(language: String): String {
        val wallets = db.walletDao().getAllOnce().associateBy { it.id }
        val transactions = db.transactionDao().getAllOnce()
        require(transactions.isNotEmpty()) { "Немає транзакцій для експорту" }
        val dialect = csvDialect(language)
        val rows = transactions.sortedBy { it.date }.map { tx ->
            listOf(
                tx.date,
                when (tx.type.uppercase()) { "INCOME" -> dialect.income; "EXPENSE" -> dialect.expense; else -> dialect.transfer },
                tx.category,
                tx.subcategory.orEmpty(),
                wallets[tx.walletId]?.name.orEmpty(),
                tx.amount.toCsvNumber(),
                tx.currency,
                tx.targetWalletId?.let { wallets[it]?.name }.orEmpty(),
                tx.targetAmount?.toCsvNumber().orEmpty(),
                tx.targetCurrency.orEmpty(),
                tx.comment.orEmpty(),
            )
        }
        return "\uFEFF" + (listOf(dialect.header) + rows).joinToString("\r\n") { row -> row.joinToString(";") { csvEscape(it) } }
    }

    /**
     * The same columns as [export] in a real Excel file: dates and sums as
     * numbers (sortable, summable), plus a sheet of totals per month and currency.
     */
    suspend fun exportXlsx(language: String): ByteArray {
        val wallets = db.walletDao().getAllOnce().associateBy { it.id }
        val transactions = db.transactionDao().getAllOnce()
        require(transactions.isNotEmpty()) { "Немає транзакцій для експорту" }
        val dialect = csvDialect(language)
        val sorted = transactions.sortedWith(compareBy({ it.date }, { it.createdAt }))
        val rows = sorted.map { tx ->
            val date = runCatching { LocalDate.parse(tx.date.take(10)) }.getOrNull()
            listOf(
                date?.let { XlsxWriter.Day(it) } ?: XlsxWriter.Text(tx.date),
                XlsxWriter.Text(when (tx.type.uppercase()) { "INCOME" -> dialect.income; "EXPENSE" -> dialect.expense; else -> dialect.transfer }),
                XlsxWriter.Text(tx.category),
                XlsxWriter.Text(tx.subcategory.orEmpty()),
                XlsxWriter.Text(wallets[tx.walletId]?.name.orEmpty()),
                XlsxWriter.Money(tx.amount),
                XlsxWriter.Text(tx.currency),
                XlsxWriter.Text(tx.targetWalletId?.let { wallets[it]?.name }.orEmpty()),
                tx.targetAmount?.let { XlsxWriter.Money(it) } ?: XlsxWriter.Empty,
                XlsxWriter.Text(tx.targetCurrency.orEmpty()),
                XlsxWriter.Text(tx.comment.orEmpty()),
            )
        }
        val en = language == "en"
        val monthly = sorted.filter { it.type.uppercase() != "TRANSFER" }
            .groupBy { it.date.take(7) to it.currency }
            .toSortedMap(compareBy<Pair<String, String>>({ it.first }, { it.second }))
            .map { (key, list) ->
                val income = list.filter { it.type.uppercase() == "INCOME" }.sumOf { it.amount }
                val expense = list.filter { it.type.uppercase() == "EXPENSE" }.sumOf { it.amount }
                listOf(XlsxWriter.Text(key.first), XlsxWriter.Text(key.second), XlsxWriter.Money(income), XlsxWriter.Money(expense), XlsxWriter.Money(income - expense))
            }
        return XlsxWriter.write(listOf(
            XlsxWriter.Sheet(if (en) "Transactions" else "Операції", dialect.header, rows, listOf(12, 10, 18, 18, 16, 12, 8, 16, 14, 10, 36)),
            XlsxWriter.Sheet(
                if (en) "By month" else "По місяцях",
                if (en) listOf("Month", "Currency", "Income", "Expense", "Balance") else listOf("Місяць", "Валюта", "Дохід", "Витрати", "Різниця"),
                monthly, listOf(10, 8, 14, 14, 14),
            ),
        ))
    }

    suspend fun parse(text: String): CsvImportPreview = parseRows(parseCsv(text))

    /** Rytm's own xlsx export: its first sheet starts with the same header as the CSV. */
    fun isOwnTable(rows: List<List<String>>): Boolean {
        val header = rows.firstOrNull()?.map { it.trim() } ?: return false
        return header == csvDialect("uk").header || header == csvDialect("en").header
    }

    suspend fun parseRows(table: List<List<String>>): CsvImportPreview {
        // xlsx leaves empty trailing cells out; a row without a comment is still a row.
        val rows = table.mapIndexed { i, r -> if (i > 0 && r.size in 6 until 11) r + List(11 - r.size) { "" } else r }
        require(rows.isNotEmpty()) { "Файл порожній" }
        require(rows.first().size == 11) { "Невірний формат CSV: очікується 11 колонок" }
        val wallets = db.walletDao().getAllOnce()
        val walletByName = wallets.associateBy { it.name }
        val valid = mutableListOf<TransactionEntity>()
        val errors = mutableListOf<CsvImportError>()
        rows.drop(1).forEachIndexed { index, row ->
            val rowNumber = index + 2
            fun reject(reason: CsvImportErrorReason, detail: String? = null) { errors += CsvImportError(rowNumber, reason, detail) }
            if (row.size < 11) { reject(CsvImportErrorReason.TOO_FEW_COLUMNS); return@forEachIndexed }
            val type = when (row[1].trim().lowercase()) {
                "дохід", "income" -> "INCOME"
                "витрата", "expense" -> "EXPENSE"
                "переказ", "transfer" -> "TRANSFER"
                else -> { reject(CsvImportErrorReason.UNKNOWN_TYPE, row[1]); return@forEachIndexed }
            }
            val wallet = walletByName[row[4].trim()]
            if (wallet == null) { reject(CsvImportErrorReason.UNKNOWN_WALLET, row[4]); return@forEachIndexed }
            val amount = row[5].csvNumber()
            if (amount == null || amount <= 0.0) { reject(CsvImportErrorReason.INVALID_AMOUNT); return@forEachIndexed }
            // An xlsx cell holds the day number (46000), a CSV the ISO date.
            val date = runCatching { LocalDate.parse(row[0].trim()) }.getOrNull() ?: XlsxWriter.dateOf(row[0])
            if (date == null) { reject(CsvImportErrorReason.INVALID_DATE); return@forEachIndexed }
            val targetWallet = if (type == "TRANSFER") walletByName[row[7].trim()] else null
            if (type == "TRANSFER" && targetWallet == null) { reject(CsvImportErrorReason.UNKNOWN_WALLET, row[7]); return@forEachIndexed }
            if (targetWallet?.id == wallet.id) { reject(CsvImportErrorReason.SAME_WALLETS); return@forEachIndexed }
            val targetAmount = if (type == "TRANSFER") row[8].csvNumber() else null
            if (type == "TRANSFER" && (targetAmount == null || targetAmount <= 0.0)) { reject(CsvImportErrorReason.INVALID_TRANSFER_AMOUNT); return@forEachIndexed }
            csvRowLimitError(amount, targetAmount, row[2].trim(), row[3].trim().ifBlank { null }, row[10].trim())?.let { reject(it); return@forEachIndexed }
            val now = System.currentTimeMillis()
            valid += TransactionEntity(
                id = "tx_${now}_${UUID.randomUUID()}", createdAt = now + index, type = type,
                amount = amount, currency = row[6].trim().ifBlank { wallet.currency }, date = date.toString(),
                walletId = wallet.id, targetWalletId = targetWallet?.id, targetAmount = targetAmount,
                targetCurrency = if (type == "TRANSFER") row[9].trim().ifBlank { wallet.currency } else null,
                category = row[2].trim(), subcategory = row[3].trim().ifBlank { null },
                comment = row[10].trim(), tags = "",
            )
        }
        return CsvImportPreview(valid, errors)
    }

    suspend fun import(uid: String, profileId: String, transactions: List<TransactionEntity>) {
        val collection = firestore.collection("users").document(uid).collection("max_tracker")
            .document(profileDocName("finance", profileId)).collection("transactions")
        transactions.chunked(450).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.set(collection.document(it.id), it.toRemoteMap()) }
            batch.commit().enqueue()
        }
        db.transactionDao().insertAll(transactions)
    }
}

private fun csvEscape(value: String): String =
    if (value.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"${value.replace("\"", "\"\"")}\"" else value

// Plain digits, never Kotlin's 1.5E7 scientific form (spreadsheets show it as text).
internal fun Double.toCsvNumber(): String = java.math.BigDecimal.valueOf(this).stripTrailingZeros().toPlainString().replace('.', ',')
private fun String.csvNumber(): Double? = replace(',', '.').trim().toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun parseCsv(input: String): List<List<String>> {
    val text = input.removePrefix("\uFEFF")
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>(); val field = StringBuilder(); var quoted = false; var i = 0
    while (i < text.length) {
        val c = text[i]
        if (quoted) {
            if (c == '"' && i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ }
            else if (c == '"') quoted = false else field.append(c)
        } else when (c) {
            '"' -> quoted = true
            ';' -> { row += field.toString(); field.clear() }
            '\r' -> Unit
            '\n' -> { row += field.toString(); field.clear(); rows += row; row = mutableListOf() }
            else -> field.append(c)
        }
        i++
    }
    if (field.isNotEmpty() || row.isNotEmpty()) { row += field.toString(); rows += row }
    return rows.filterNot { it.size == 1 && it[0].isBlank() }
}
