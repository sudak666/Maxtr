package ua.rytm.app.ui.screens.finance

/**
 * The category a pre-filled form asks for may not exist under that exact
 * name: a loan payment asks for «Повернення боргу», the owner's list has
 * «Борг». Before, the wish was dropped and the form kept its frequent pick
 * («Продукти»), so a loan payment was one tap from being saved as groceries
 * (A51, 2026-12-14). An exact name (any case) still wins; otherwise the
 * first category sharing a word with it, in another case allowed
 * («боргу» / «борг»). Pure, so it is unit-tested.
 */
object PrefillCategory {
    fun pick(wanted: String?, options: List<String>): String? {
        val name = wanted?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        options.firstOrNull { it.equals(name, ignoreCase = true) }?.let { return it }
        val wantedWords = words(name)
        if (wantedWords.isEmpty()) return null
        return options.firstOrNull { option -> words(option).any { o -> wantedWords.any { w -> sameWord(w, o) } } }
    }

    private fun words(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 4 }

    /** One word in another case («боргу» / «борг»); same rule as DebtWalletCheck. */
    private fun sameWord(a: String, b: String): Boolean {
        val common = a.zip(b).takeWhile { (x, y) -> x == y }.size
        return common >= maxOf(4, minOf(a.length, b.length) - 2)
    }
}
