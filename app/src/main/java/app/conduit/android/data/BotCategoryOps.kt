package app.conduit.android.data

/**
 * Category management on Bots Home (iOS `BotCategories.moving/renaming/refolding` and
 * `AppState+BotCategories`): a heading moves one place, is renamed (keeping its place and its
 * fold) or deleted. The order of the headings is a [BotOrder] of category names, synced as
 * `bots.categories`; folded headings are kept on this device only.
 */
object BotCategoryOps {
    const val SYNC_KEY = "bots.categories"

    /** The categories' order after [name] moves one place ([step] -1 or 1) among the [shown] ones. */
    fun moving(order: BotOrder, name: String, step: Int, shown: List<String>): BotOrder {
        val index = shown.indexOfFirst { BotCategories.same(it, name) }
        if (index < 0) return order
        val target = index + step
        if (target !in shown.indices) return order
        // Down: before the one after the neighbour (or at the end).
        val before = if (step < 0) shown[target] else shown.getOrNull(target + 1)
        return order.moving(name, before, shown)
    }

    /** The order with a renamed category in its old name's place; a name merged into an ordered one keeps that one's place. */
    fun renaming(order: BotOrder, old: String, new: String): BotOrder {
        if (order.names.none { BotCategories.same(it, old) }) return order
        val names = order.names.mapNotNull { name ->
            when {
                BotCategories.same(name, old) -> new
                BotCategories.same(name, new) -> null
                else -> name
            }
        }
        return BotOrder(names)
    }

    /**
     * The folded headings (keys) after [old] became [new]: a folded heading stays folded under
     * its new name, and a merge into a folded name lists it once, so one tap unfolds it.
     */
    fun refolding(folded: Set<String>, old: String, new: String): Set<String> =
        folded.map { if (it == BotCategories.key(old)) BotCategories.key(new) else it }.toCollection(LinkedHashSet())

    /** [folded] with the heading [key] folded or unfolded. */
    fun toggled(folded: Set<String>, key: String): Set<String> = if (key in folded) folded - key else folded + key

    /** The headings' names that can be moved or filed under, in their drawn order (Other has none). */
    fun names(sections: List<BotCategorySection<*>>?): List<String> = sections.orEmpty().mapNotNull { it.name }
}

/** Where the category order and folds are kept (device-only except the order's host sync). */
interface BotCategoryStore {
    fun loadOrder(): List<String>
    fun saveOrder(names: List<String>)
    fun loadFolded(): Set<String>
    fun saveFolded(keys: Set<String>)
}
