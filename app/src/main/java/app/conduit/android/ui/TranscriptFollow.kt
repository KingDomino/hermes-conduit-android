package app.conduit.android.ui

/**
 * The transcript's scroll rule, ported from iOS `TranscriptScroller`
 * (`Conduit/Services/TranscriptScroller.swift`): the reader is either
 * *following* the newest row or *browsing* older ones (TranscriptScroller.swift:133-148).
 *
 * - Following: every layout pass puts the newest row back at the end, so a row
 *   that grows after it is drawn (a picture, a web preview, a card) never
 *   leaves the reader short of the bottom (`layoutChanged`, :442-478, and
 *   `pin`, :1234-1285).
 * - Browsing: nothing moves them. Rows changing height above or below leave
 *   the list where the reader put it (:145-148).
 *
 * Only the reader leaves following, and only the end brings them back
 * (:145-148): a finger takes over on touch-down (`userDragBegan`, :560-575),
 * letting go at the end follows again (`userDragEnded`, :577-607), and
 * momentum carried past the end is browsing too (`surfaceScrolled`,
 * :490-515). A browsing reader who settles back at the end follows again
 * (:503-509).
 *
 * A pass never changes the mode: a transcript first laid out at its top while
 * a chat opens must still land on the newest row. Seeding following from the
 * first layout's near-bottom read is what opened chats at their oldest
 * message.
 */
internal data class TranscriptFollow(
    /** iOS `mode == .following` (TranscriptScroller.swift:370). */
    val followsNewest: Boolean = true,
    /** A finger is on the transcript (iOS `isDragging`, :563). */
    val dragging: Boolean = false,
) {

    /** A finger came down: the reader takes the list over (iOS `userDragBegan`, :560-575). */
    fun dragBegan(): TranscriptFollow = copy(followsNewest = false, dragging = true)

    /**
     * The finger let go (iOS `userDragEnded`, :577-607): at the end the reader
     * follows again, above it they stay browsing. A release with no touch-down
     * first is nothing at all, so the screen's drag watcher running once with
     * no finger down can't turn following off.
     */
    fun dragEnded(atEnd: Boolean): TranscriptFollow =
        if (!dragging) this else copy(dragging = false, followsNewest = followsNewest || atEnd)

    /**
     * Momentum carrying the rows toward older ones (iOS `deceleratingAway`,
     * :490-515): past the end the reader is browsing. A finger still down is
     * [dragBegan]'s business.
     */
    fun flingingUp(atEnd: Boolean): TranscriptFollow =
        if (!dragging && followsNewest && !atEnd) copy(followsNewest = false) else this

    /**
     * The list came to rest (iOS `surfaceScrolled`'s relatch, :503-509): a
     * browsing reader at the end follows again. Following is never taken away
     * here, wherever the rest is.
     */
    fun restedAtEnd(atEnd: Boolean): TranscriptFollow =
        if (!dragging && !followsNewest && atEnd) copy(followsNewest = true) else this

    /** This pass puts the newest row at the very end (iOS `layoutChanged`, :455-460). */
    fun pinToNewest(): Boolean = followsNewest
}
