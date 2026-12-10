package app.conduit.android.data

/**
 * The Pulse screen's order (iOS `PulseLayout`, Services/PulseFeed.swift):
 * the newest morning brief with the cards it brought (or its summary
 * alone), then what's still open, then what's done or swiped away.
 */
data class PulseLayout(
    /** The newest brief, even when it's all handled; older ones a kept card opened stay whole. */
    val briefs: List<Brief> = emptyList(),
    /** What's still open, older briefs' open cards among it. */
    val open: List<PulseCard> = emptyList(),
    /** Done or swiped away, newest first, with older briefs' handled cards. */
    val cleared: List<PulseCard> = emptyList(),
    val clearedBriefs: List<Brief> = emptyList(),
) {
    /** A morning brief and the held cards it brought, oldest first. */
    data class Brief(
        val card: PulseCard,
        val items: List<PulseCard>,
    ) {
        val id: Int get() = card.id

        /** Brought no held cards: the brief is its summary alone. */
        val isSummary: Boolean get() = items.isEmpty()

        val left: Int get() = items.count { !it.isCleared }

        /** Every card it brought is done or swiped away. */
        val isHandled: Boolean get() = left == 0
    }

    /** Done or swiped away, counting a brief that brought nothing as one. */
    val clearedCount: Int
        get() = cleared.size + clearedBriefs.sumOf { maxOf(1, it.items.size) }

    /** Nothing left on the screen to act on. */
    val isCaughtUp: Boolean
        get() = open.isEmpty() && briefs.all { it.isHandled && !it.isSummary }

    companion object {
        /** [keeping] holds cards that stay where they are though cleared (one opened here). */
        fun of(cards: List<PulseCard>, keeping: Set<Int> = emptySet()): PulseLayout {
            val grouped = LinkedHashMap<String, MutableList<PulseCard>>()
            // A suggestion is always a card of its own, never held for a brief.
            for (card in cards) {
                if (card.brief.isNotEmpty() && card.kind != "brief" && !card.isProposal) {
                    grouped.getOrPut(card.brief) { mutableListOf() }.add(card)
                }
            }
            val briefs = mutableListOf<Brief>()
            val clearedBriefs = mutableListOf<Brief>()
            val taken = mutableSetOf<Int>()
            var newest = true
            for (card in cards) {
                if (card.kind != "brief" || card.brief.isEmpty()) continue
                var items = (grouped[card.brief].orEmpty())
                    .sortedWith(compareBy<PulseCard> { it.createdAt ?: Long.MIN_VALUE }.thenBy { it.id })
                taken.add(card.id)
                // One a Pulse mark opened, at it or at one of its cards, stays whole while kept.
                if (newest || card.id in keeping || items.any { it.id in keeping }) {
                    briefs.add(Brief(card, items))
                } else {
                    // A newer brief came: this one goes to Done with what it
                    // brought that's handled, and the rest stay as cards.
                    items = items.filter { it.isCleared }
                    clearedBriefs.add(Brief(card, items))
                }
                items.forEach { taken.add(it.id) }
                newest = false
            }
            val open = mutableListOf<PulseCard>()
            val cleared = mutableListOf<PulseCard>()
            for (card in cards) {
                if (card.id in taken) continue
                if (card.isCleared && card.id !in keeping) cleared.add(card) else open.add(card)
            }
            return PulseLayout(
                briefs = briefs,
                open = open,
                cleared = cleared,
                clearedBriefs = clearedBriefs,
            )
        }
    }
}

/**
 * Whether [card] links a chat to open (iOS `pulseCardHasChat`,
 * PulseFeed.swift): not Pulse's own hidden home chat, nor a Kanban task's
 * worker, which Hermes won't reopen as a chat.
 */
fun pulseCardHasChat(card: PulseCard, homeChatId: String?): Boolean =
    card.chatId.isNotEmpty() && card.chatId != homeChatId && card.kanbanTask == null

/**
 * A filter on the Pulse screen (iOS `PulseFilter`): the cards under one
 * heading, with a status card in trouble under Warning or Failing apart
 * from its heading's. A brief counts once, as Morning brief.
 */
data class PulseFilter(
    val key: String,
    val title: String,
    var count: Int,
    /** A status card's state, drawn in its colour. */
    val tone: PulseLookState? = null,
) {
    companion object {
        /** The filter a card falls under. */
        fun of(card: PulseCard): PulseFilter {
            val status = card.look?.body as? PulseLookBody.Status
            if (!card.isProposal && status != null && status.state != PulseLookState.OK) {
                val title = if (status.state == PulseLookState.WARN) tr("Warning") else tr("Failing")
                return PulseFilter("status:${status.state.wire}", title, 1, status.state)
            }
            // Keyed by kind and topic, not the words, which change with the language.
            val key = if (card.isNoticed) "topic:${card.topic}" else "kind:${card.kind}"
            return PulseFilter(key, card.heading, 1)
        }

        /** The filters for what's up, in the order their first card comes; none while all share one. */
        fun filters(layout: PulseLayout): List<PulseFilter> {
            val found = mutableListOf<PulseFilter>()
            for (card in layout.briefs.map { it.card } + layout.open) {
                val filter = of(card)
                val at = found.indexOfFirst { it.key == filter.key }
                if (at >= 0) found[at].count += 1 else found.add(filter)
            }
            return if (found.size > 1) found else emptyList()
        }
    }
}
