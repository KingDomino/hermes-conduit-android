package app.conduit.android.data

/**
 * The order of the bots on Bots Home, by profile name (iOS `BotOrder`, bots
 * only). Until it is set the bots follow Hermes' order (pinned, then recent
 * activity). A bot the order doesn't name yet goes at the end; a hidden or
 * deleted bot keeps its name in the order, so it returns to its place.
 *
 * The same type orders category headings by name.
 */
class BotOrder(names: List<String> = emptyList()) {
    val names: List<String>

    init {
        val seen = HashSet<String>()
        this.names = names.filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }

    val isEmpty: Boolean get() = names.isEmpty()

    private fun same(a: String, b: String) = a.lowercase() == b.lowercase()

    /** [bots] in this order: the ones it names as it names them, the rest after, as they came. */
    fun <T> arrange(bots: List<T>, name: (T) -> String): List<T> {
        if (names.isEmpty()) return bots
        val place = HashMap<String, Int>()
        names.forEachIndexed { index, value -> place[value.lowercase()] = index }
        return bots.withIndex()
            .sortedBy { (offset, bot) -> place[name(bot).lowercase()] ?: (names.size + offset) }
            .map { it.value }
    }

    /** The order with every shown name in it: the ones it doesn't name yet where [arrange] shows them. */
    private fun filled(shown: List<String>): List<String> =
        names + shown.filter { value -> names.none { same(it, value) } }

    /**
     * The order after [moved] is dropped before [target] (or at the end when
     * null), among the bots [shown]. Names not shown keep their places.
     */
    fun moving(moved: String, before: String?, shown: List<String>): BotOrder {
        if (before != null && same(moved, before)) return this
        val full = filled(shown).filterNot { same(it, moved) }.toMutableList()
        val at = before?.let { b -> full.indexOfFirst { same(it, b) } } ?: -1
        if (at >= 0) {
            full.add(at, moved)
        } else {
            val last = shown.lastOrNull { !same(it, moved) }
            val lastAt = last?.let { l -> full.indexOfFirst { same(it, l) } } ?: -1
            if (lastAt >= 0) full.add(lastAt + 1, moved) else full.add(moved)
        }
        return BotOrder(full)
    }

    override fun equals(other: Any?): Boolean = other is BotOrder && other.names == names
    override fun hashCode(): Int = names.hashCode()
}
