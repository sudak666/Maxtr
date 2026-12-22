package ua.rytm.app.data

/**
 * Joins this device's edit of a settings list with what another device wrote
 * meanwhile (audit 2026-12-22, SYN-6). [merge] takes the value the edit started
 * from ([base], null when unknown), the edited one ([mine]) and the server's
 * ([theirs]). js/merge-fields.js is its twin; both run the same cases
 * (ThreeWayMergeTest, tests/merge-fields.mjs), keep them in step.
 *
 * - A list of `{id, …}` (wallets, recurring, goals, tags, rules) joins item by
 *   item and field by field; an item deleted on either side stays deleted.
 * - A map (limits, icons, subcategories) joins key by key.
 * - A list of names (categories) is a set in the server's order.
 * - The same field changed on both sides takes this device's value.
 */
internal object ThreeWayMerge {
    fun merge(base: Any?, mine: Any?, theirs: Any?): Any? = when {
        same(mine, base) -> theirs
        theirs == null || same(theirs, base) && mine !is List<*> && mine !is Map<*, *> -> mine
        mine is Map<*, *> && theirs is Map<*, *> -> mergeMaps(base as? Map<*, *> ?: emptyMap<Any, Any>(), mine, theirs)
        mine is List<*> && theirs is List<*> -> mergeLists(base as? List<*> ?: emptyList<Any>(), mine, theirs)
        else -> mine
    }

    /** Numbers compare by value (Firestore returns 5 as a Long, Room as 5.0); a missing key equals null; a list of names is a set. */
    fun same(a: Any?, b: Any?): Boolean = when {
        a is Number && b is Number -> a.toDouble() == b.toDouble()
        a is Map<*, *> && b is Map<*, *> -> (a.keys + b.keys).all { same(a[it], b[it]) }
        a is List<*> && b is List<*> ->
            if (isNames(a, b)) a.toSet() == b.toSet() else a.size == b.size && a.indices.all { same(a[it], b[it]) }
        else -> a == b
    }

    private fun isNames(vararg lists: List<*>) = lists.all { l -> l.all { it is String } }
    private fun id(item: Any?): String? = (item as? Map<*, *>)?.get("id")?.toString()

    private fun mergeMaps(base: Map<*, *>, mine: Map<*, *>, theirs: Map<*, *>): Map<Any?, Any?> {
        val out = LinkedHashMap<Any?, Any?>()
        (theirs.keys + mine.keys).forEach { k ->
            when {
                k in mine && k in theirs -> out[k] = merge(base[k], mine[k], theirs[k])
                k in theirs -> if (k !in base) out[k] = theirs[k] // else deleted here
                k !in base || !same(mine[k], base[k]) -> out[k] = mine[k] // else deleted there
            }
        }
        return out
    }

    private fun mergeLists(base: List<*>, mine: List<*>, theirs: List<*>): List<Any?> {
        if (isNames(base, mine, theirs)) return theirs.filter { it in mine || it !in base } + mine.filter { it !in base && it !in theirs }
        if ((base + mine + theirs).any { id(it) == null }) return mine
        val b = base.associateBy(::id)
        val m = mine.associateBy(::id)
        val t = theirs.associateBy(::id)
        // The order is this device's only when the user moved something here.
        val moved = mine.map(::id).filter { it in b } != base.map(::id).filter { it in m }
        val order = if (moved) m.keys + t.keys else t.keys + m.keys
        return order.mapNotNull { id ->
            when {
                id in m && id in t -> merge(b[id] ?: emptyMap<Any, Any>(), m[id], t[id])
                id in b -> null // deleted on one side
                else -> m[id] ?: t[id]
            }
        }
    }
}
