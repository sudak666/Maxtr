package ua.rytm.app.ui.screens.finance

import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import ua.rytm.app.R
import ua.rytm.app.data.local.AutoRuleEntity
import java.time.LocalDate

/**
 * The new/edit transaction sheet's draft: every field the user types, its
 * validation error, the split parts, and their survival across process death
 * (SavedStateHandle). Split out of FinanceViewModel, which keeps what needs the
 * loaded data or the repositories (wallet resolution, balance-after, saving).
 *
 * Mirrors setFinanceType()/readTransactionForm() in js/finance.js
 * (FINANCE_SCREEN_SPEC.md §9).
 */
class TransactionFormState(
    private val savedState: SavedStateHandle,
    /** The type's category list. */
    private val categoriesOf: (TxType) -> List<String>,
    /** The type's most used categories, first = the default pick. */
    private val frequentOf: (TxType) -> List<String>,
    private val autoRules: () -> List<AutoRuleEntity>,
    private val onMessage: (FinanceMessage) -> Unit,
    /** «percent|walletId» of the last pass-through income (Passthrough.parseLast). */
    private val passthroughLast: () -> String = { "" },
) {
    var sheetVisible by mutableStateOf(false)
        private set
    var editingTxId by mutableStateOf<String?>(null)
        private set
    var type by mutableStateOf(TxType.EXPENSE)
        private set
    var walletId by mutableStateOf("")
        private set
    var targetWalletId by mutableStateOf("")
        private set
    var amountText by mutableStateOf("")
        private set
    /**
     * What reached the target wallet in its own currency, for a transfer
     * between currencies. Blank = today's rate. Editing an old transfer keeps
     * its saved sum here, so changing only the comment no longer re-prices it.
     */
    var receivedText by mutableStateOf("")
        private set
    var category by mutableStateOf<String?>(null)
        private set
    var subcategory by mutableStateOf<String?>(null)
        private set
    var date by mutableStateOf(LocalDate.now().toString())
        private set
    var comment by mutableStateOf("")
        private set
    var selectedTagIds by mutableStateOf<List<String>>(emptyList())
        private set
    @get:StringRes
    var errorRes by mutableStateOf<Int?>(null)
        private set
    /** Which field [errorRes] belongs to, so the form can mark it; null = a form-level error. */
    var errorField by mutableStateOf<TxFormField?>(null)
        private set
    /** Extra categories of a split entry (new income/expense only). Empty = an ordinary entry. */
    var splits by mutableStateOf<List<SplitPart>>(emptyList())
        private set

    val canSplit: Boolean get() = editingTxId == null && type != TxType.TRANSFER

    /** Part of a new income is someone else's money (Passthrough). */
    var passthroughOn by mutableStateOf(false)
        private set
    /** The user's own share, in percent. */
    var passthroughPercentText by mutableStateOf(Passthrough.DEFAULT_PERCENT)
        private set
    /** The credit wallet that holds what is owed; blank = create «До віддачі» on save. */
    var holdWalletId by mutableStateOf("")
        private set
    val canPassthrough: Boolean get() = editingTxId == null && type == TxType.INCOME
    val passthroughPercent: Double? get() = Passthrough.parsePercent(passthroughPercentText)

    fun setPassthrough(on: Boolean) {
        passthroughOn = on && canPassthrough
        if (passthroughOn) {
            splits = emptyList()
            val (percent, wallet) = Passthrough.parseLast(passthroughLast())
            passthroughPercentText = percent
            if (holdWalletId.isEmpty()) holdWalletId = wallet
        }
        clearError()
        persist()
    }
    fun onPassthroughPercentChange(text: String) {
        passthroughPercentText = text.filter { it.isDigit() || it == ',' || it == '.' }.take(5)
        clearError()
        persist()
    }
    fun onHoldWalletChange(id: String) { holdWalletId = id; persist() }

    /** What stays in the form's own category: total minus the parts; null without a split. */
    val splitRemainder: Double? by derivedStateOf {
        if (splits.isEmpty()) null
        else (amountValue ?: 0.0) - splits.sumOf { parseMoneyInput(it.amountText) ?: 0.0 }
    }

    /** The amount, with a typed sum like «2 × 70» already worked out; null while unfinished. */
    val amountValue: Double? get() = AmountExpression.evaluate(amountText)

    init { restore() }

    fun openNew(type: TxType, walletId: String, targetWalletId: String, amountText: String) {
        editingTxId = null
        this.type = type
        this.walletId = walletId
        this.targetWalletId = targetWalletId
        this.amountText = amountText
        receivedText = ""
        // The type's most-used category, not the alphabetically first one.
        category = frequentOf(type).firstOrNull() ?: categoriesOf(type).firstOrNull()
        subcategory = null
        date = LocalDate.now().toString()
        comment = ""
        selectedTagIds = emptyList()
        splits = emptyList()
        passthroughOn = false
        holdWalletId = ""
        clearError()
        sheetVisible = true
        persist()
    }

    fun openEdit(tx: Transaction, fallbackTargetWalletId: String) {
        editingTxId = tx.id
        type = tx.type
        walletId = tx.walletId
        targetWalletId = tx.targetWalletId ?: fallbackTargetWalletId
        amountText = plainNumber(tx.amount)
        receivedText = tx.targetAmount?.takeIf { tx.type == TxType.TRANSFER && tx.targetCurrency != null && tx.targetCurrency != tx.currency }?.let(::plainNumber).orEmpty()
        category = tx.category
        subcategory = tx.subcategory
        date = tx.date
        comment = tx.comment.orEmpty()
        selectedTagIds = tx.tags
        splits = emptyList()
        passthroughOn = false
        clearError()
        sheetVisible = true
        persist()
    }

    fun close() { sheetVisible = false; persist() }

    /** After a successful save. */
    fun finishSaved() { splits = emptyList(); passthroughOn = false; sheetVisible = false; persist() }

    fun onTypeChange(type: TxType) {
        this.type = type
        category = frequentOf(type).firstOrNull() ?: categoriesOf(type).firstOrNull()
        subcategory = null
        // Parts were picked from the other type's categories.
        splits = emptyList()
        if (type != TxType.INCOME) passthroughOn = false
        persist()
    }

    // A new amount or another wallet makes the saved received sum stale.
    fun onWalletChange(id: String) { if (id != walletId) receivedText = ""; walletId = id; persist() }
    fun onTargetWalletChange(id: String) { if (id != targetWalletId) receivedText = ""; targetWalletId = id; persist() }
    fun onReceivedChange(text: String) { receivedText = text.filter { it.isDigit() || it == ',' || it == '.' || it == ' ' }; clearError(); persist() }
    /** The typed received sum, or null for "use the rate". */
    val receivedValue: Double? get() = parseMoneyInput(receivedText)?.takeIf { it > 0 && it.isFinite() }
    fun onAmountChange(text: String) {
        // Pasted/hardware-keyboard text could put letters into the amount field.
        val filtered = text.filter(AmountExpression::isAllowed)
        if (filtered != amountText) receivedText = ""
        amountText = filtered
        clearError()
        persist()
    }
    fun appendOperator(op: Char) {
        amountText = AmountExpression.append(amountText, op)
        clearError()
        persist()
    }
    fun onCategoryChange(category: String) {
        this.category = category
        subcategory = null
        persist()
    }
    fun onSubcategoryChange(sub: String?) { subcategory = sub; persist() }
    fun onDateChange(date: String) { this.date = date; persist() }
    fun onCommentChange(text: String) {
        if (text.length <= TX_COMMENT_MAX) {
            comment = text
            if (type != TxType.TRANSFER) {
                val rule = autoRules().firstOrNull { it.type.equals(type.name, true) && it.keyword.isNotEmpty() && text.lowercase().contains(it.keyword.lowercase()) }
                if (rule != null && rule.category in categoriesOf(type) && category != rule.category) {
                    category = rule.category
                    subcategory = null
                    onMessage(FinanceMessage(R.string.transaction_auto_category, listOf(rule.category)))
                }
            }
        }
        persist()
    }
    fun setDateToday() { date = LocalDate.now().toString(); persist() }
    fun setAmount(value: Double) {
        amountText = plainNumber(value)
        clearError()
        persist()
    }
    fun toggleTag(id: String) {
        selectedTagIds = if (id in selectedTagIds) selectedTagIds - id else selectedTagIds + id
        persist()
    }

    fun addSplitPart() {
        val cats = categoriesOf(type)
        passthroughOn = false
        val used = splits.map { it.category }.toSet() + listOfNotNull(category)
        splits = splits + SplitPart(cats.firstOrNull { it !in used } ?: cats.firstOrNull().orEmpty(), "")
        clearError()
        persist()
    }
    fun updateSplitPart(index: Int, part: SplitPart) {
        splits = splits.toMutableList().also { if (index in it.indices) it[index] = part.copy(amountText = part.amountText.filter { c -> c.isDigit() || c == '.' || c == ',' || c == ' ' }) }
        clearError()
        persist()
    }
    fun removeSplitPart(index: Int) {
        splits = splits.filterIndexed { i, _ -> i != index }
        persist()
    }

    fun showError(field: TxFormField?, @StringRes res: Int) { errorField = field; errorRes = res }
    fun clearError() { errorRes = null; errorField = null }

    /** «102,50», the way the app shows money (it opened an edit as «102.5»). */
    private fun plainNumber(v: Double): String {
        if (v == v.toLong().toDouble()) return v.toLong().toString()
        val separator = java.text.DecimalFormatSymbols.getInstance().decimalSeparator
        return java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', separator)
    }

    /**
     * The half-typed transaction survives process death, not just rotation.
     *
     * A ViewModel without a SavedStateHandle dies with its process, and
     * Android OEMs kill backgrounded processes aggressively — losing a
     * half-entered expense is exactly the kind of thing Play Console tracks
     * as a quality signal. Only the draft is persisted (all Strings), never
     * the loaded data, which is re-read from Room anyway.
     */
    private fun persist() {
        savedState[DRAFT_KEY] = arrayListOf(
            if (sheetVisible) "1" else "0",
            editingTxId.orEmpty(),
            type.name,
            walletId,
            targetWalletId,
            amountText,
            category.orEmpty(),
            subcategory.orEmpty(),
            date,
            comment,
            selectedTagIds.joinToString("\u001f"),
            splits.joinToString("\u001d") { it.category + "\u001e" + it.amountText },
            receivedText,
            if (passthroughOn) "1" else "0",
            passthroughPercentText,
            holdWalletId,
        )
    }

    private fun restore() {
        val saved: ArrayList<String> = savedState[DRAFT_KEY] ?: return
        if (saved.size < 11) return
        sheetVisible = saved[0] == "1"
        editingTxId = saved[1].takeIf { it.isNotEmpty() }
        type = runCatching { TxType.valueOf(saved[2]) }.getOrDefault(TxType.EXPENSE)
        walletId = saved[3]
        targetWalletId = saved[4]
        amountText = saved[5]
        category = saved[6].takeIf { it.isNotEmpty() }
        subcategory = saved[7].takeIf { it.isNotEmpty() }
        date = saved[8]
        comment = saved[9]
        selectedTagIds = saved[10].split("\u001f").filter { it.isNotEmpty() }
        splits = saved.getOrNull(11).orEmpty().split("\u001d").filter { it.isNotEmpty() }
            .map { it.split("\u001e").let { p -> SplitPart(p[0], p.getOrElse(1) { "" }) } }
        receivedText = saved.getOrNull(12).orEmpty()
        passthroughOn = saved.getOrNull(13) == "1"
        passthroughPercentText = saved.getOrNull(14)?.takeIf { it.isNotEmpty() } ?: Passthrough.DEFAULT_PERCENT
        holdWalletId = saved.getOrNull(15).orEmpty()
    }

    private companion object { const val DRAFT_KEY = "tx_draft" }
}
