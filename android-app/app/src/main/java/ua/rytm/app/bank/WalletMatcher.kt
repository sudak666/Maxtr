package ua.rytm.app.bank

import ua.rytm.app.ui.screens.finance.Wallet

/**
 * Which wallet a bank push belongs to: the wallet the user saved this card's
 * operations to before ([learned], "bank|digits" -> wallet id), then card
 * digits in the wallet's name ("ПУМБ 5536"), then the bank's name words
 * ("monobank"), then [currency]. Shared by the pre-filled form and the
 * save-from-notification actions.
 *
 * Two wallets named after one bank («ПУМБ» and «Кредитка Пумб 3151») make the
 * name words a guess: A51, 2026-12-12, the credit card's push (no 3151 in it)
 * recorded its −4 727,70 as the main card's balance. A guess is fine for a
 * form the user checks, never for what Rytm does on its own ([confident]).
 */
object WalletMatcher {
    private fun digits(mask: String?) = mask?.filter { it.isDigit() }?.takeIf { it.length >= 2 }

    /**
     * Cash and «Мені винні» never stand for a bank card. A51, 2026-12-16: the
     * ПУМБ card had been learned as «Готівка», so the card's own balance
     * (20 418,77) was compared with the cash wallet's.
     */
    fun canHoldCard(w: Wallet): Boolean = w.kind != "cash" && w.kind != "receivable"

    /** The key a card is remembered under; null without card digits. */
    fun cardKey(bankPackage: String?, mask: String?): String? = digits(mask)?.let { "${bankPackage.orEmpty()}|$it" }

    /**
     * What saving [prefill]'s form teaches: card key -> wallet id. A credit push
     * saved as a transfer (a card topped up with cash, or from another bank)
     * names the card the money came TO, so it is the target wallet's card.
     */
    fun learnedFrom(prefill: TxPrefill, walletId: String, targetWalletId: String?, wallets: List<Wallet>): Map<String, String> {
        val own = if (prefill.isIncome && !prefill.isTransfer && targetWalletId != null) targetWalletId else walletId
        return listOfNotNull(
            cardKey(prefill.bank, prefill.account)?.let { it to own },
            targetWalletId?.let { target -> cardKey(prefill.targetBank, prefill.targetAccount)?.let { it to target } },
        ).filter { (_, id) -> wallets.any { it.id == id && canHoldCard(it) } }.toMap()
    }

    private fun bankNamed(wallets: List<Wallet>, bankPackage: String?, currency: String? = null): List<Wallet> {
        val words = BankNotificationParser.bankWords(bankPackage)
        // A hryvnia push can't be the dollar card's, however it is named.
        return wallets.filter { w -> (currency == null || w.currency == currency) && words.any { w.name.contains(it, ignoreCase = true) } }
    }

    /** A wallet Rytm can act on alone: learned, named with the card's digits, or the only one named after the bank. */
    fun confident(wallets: List<Wallet>, mask: String?, bankPackage: String?, learned: Map<String, String> = emptyMap(), currency: String? = null): Wallet? {
        cardKey(bankPackage, mask)?.let { learned[it] }?.let { id -> wallets.firstOrNull { it.id == id && canHoldCard(it) } }?.let { return it }
        digits(mask)?.let { d -> wallets.firstOrNull { it.name.contains(d) }?.let { return it } }
        return bankNamed(wallets, bankPackage, currency).singleOrNull()
    }

    /** Several wallets fit the bank's name and nothing settles which: ask the user. */
    fun ambiguous(wallets: List<Wallet>, mask: String?, bankPackage: String?, learned: Map<String, String> = emptyMap(), currency: String? = null): Boolean =
        confident(wallets, mask, bankPackage, learned, currency) == null && bankNamed(wallets, bankPackage, currency).size > 1

    fun forCard(wallets: List<Wallet>, mask: String?, bankPackage: String?, learned: Map<String, String> = emptyMap()): Wallet? =
        confident(wallets, mask, bankPackage, learned) ?: bankNamed(wallets, bankPackage).firstOrNull()

    fun pick(wallets: List<Wallet>, mask: String?, bankPackage: String?, currency: String?, learned: Map<String, String> = emptyMap()): Wallet? =
        forCard(wallets, mask, bankPackage, learned)
            ?: currency?.let { c -> wallets.firstOrNull { it.currency == c } }
            ?: wallets.firstOrNull()
}
