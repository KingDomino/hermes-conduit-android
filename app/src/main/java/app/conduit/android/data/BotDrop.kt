package app.conduit.android.data

/** A tile's or heading's place on screen, in root coordinates. */
data class DragBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

/**
 * Where a dragged portrait was let go on Bots Home (iOS drag and drop): on another portrait it
 * moves before it, on a category heading it files there (Other: takes it out of its category).
 */
sealed interface BotDrop {
    data class Before(val bot: String) : BotDrop
    data class File(val sectionId: String) : BotDrop

    companion object {
        fun botKey(name: String) = "b:$name"
        fun headingKey(sectionId: String) = "h:$sectionId"

        /** The key of the tile or heading under ([x], [y]), other than the dragged portrait's own. */
        fun targetKey(bounds: Map<String, DragBounds>, x: Float, y: Float, dragging: String): String? =
            bounds.entries.firstOrNull { (key, rect) -> key != botKey(dragging) && rect.contains(x, y) }?.key

        fun of(key: String?): BotDrop? = when {
            key == null -> null
            key.startsWith("b:") -> Before(key.removePrefix("b:"))
            key.startsWith("h:") -> File(key.removePrefix("h:"))
            else -> null
        }

        /**
         * The category name a drop on heading [sectionId] files under: the heading's own name,
         * or null (no category) for Other. Null as well when no such heading is drawn.
         */
        fun categoryFor(sectionId: String, sections: List<BotCategorySection<*>>?): Pair<Boolean, String?> {
            val section = sections?.firstOrNull { it.id == sectionId } ?: return false to null
            return true to section.name
        }
    }
}
