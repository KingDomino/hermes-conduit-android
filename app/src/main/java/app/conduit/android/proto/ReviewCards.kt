package app.conduit.android.proto

import app.conduit.android.data.tr
import app.conduit.android.data.HtmlPreviewDocument
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The review card: options Hermes drew for the user to look at and mark, when
 * a choice is easier to see than to describe (iOS `Cards/RichReviewCard.swift`
 * and `RichReviewCardViews.swift`). One decision is a quick pick the user taps
 * in the chat; several open the review sheet, where each decision is marked
 * Approve, Change or Skip with a note, and Send goes. The card carries labels
 * and ids only: the pages the options open are kept on the host, round by
 * round, and read from the plugin's GET /boards/reviews when the card is
 * drawn ([ReviewRounds]). The marks go as a tap (POST /boards/taps, action
 * "review"), then the user's message about them, as a card's tap button does
 * ([ReviewCards.body] and [ReviewCards.message]).
 *
 * The schema's rules are `RichCardSchema.swift:742-795` (an id only the
 * host's, a workstream's ref like W3, two or more options of their own ids, a
 * picture's url https) and the field limits in card-schema.json: six
 * decisions, six options each, twelve settled lines, and the lengths each
 * text keeps.
 *
 * Parsing lives here rather than in `proto/Cards.kt`; only [CardKind] and the
 * branch in `Cards.parseCard` name a new kind there.
 */

// MARK: - The card (`RichReviewCard.swift:20-120`)

/** Options to look at and mark (`RichCard.swift:88, 156`). */
data class ReviewCard(
    override val id: Int,
    override val title: String?,
    override val live: String?,
    override val source: CardSource?,
    val review: CardReview,
) : RichCard {
    override fun withLive(live: String?) = copy(live = live)
}

data class CardReview(
    /** The review on the host: rv- and 16 hex digits. */
    val id: String,
    val round: Int,
    /** The workstream it belongs to, like W3. */
    val forRef: String?,
    val decisions: List<CardReviewDecision>,
    /** Decisions an earlier round settled. */
    val settled: List<CardReviewSettled>,
) {
    /** One decision is picked in the chat; several open the review sheet (`RichReviewCard.swift:42`). */
    val isQuickPick: Boolean get() = decisions.size == 1

    /** Whether any option opens a page the host keeps (pictures don't). */
    val hasPages: Boolean
        get() = decisions.any { decision -> decision.options.any { it.kind == CardReviewOptionKind.Page } }
}

data class CardReviewDecision(
    val id: String,
    val title: String,
    val text: String?,
    val layout: CardReviewLayout,
    val options: List<CardReviewOption>,
) {
    fun option(id: String?): CardReviewOption? = options.firstOrNull { it.id == id }
}

enum class CardReviewLayout(val wire: String) {
    Side("side"),
    Switch("switch"),
    BeforeAfter("before_after"),
}

data class CardReviewOption(
    val id: String,
    val label: String,
    val text: String?,
    /** The one Hermes would pick; one at most. */
    val recommended: Boolean,
    val kind: CardReviewOptionKind,
    /** A picture's https link. */
    val url: String?,
) {
    /** "B · Line", as the user's message names it. */
    val name: String get() = "$id · $label"
}

enum class CardReviewOptionKind(val wire: String) {
    Page("page"),
    Image("image"),
}

data class CardReviewSettled(val title: String, val approved: Boolean, val choice: String?)

/** The user's mark on one decision (`RichReviewCard.swift:122-150`). */
data class CardReviewMark(
    val kind: CardReviewMarkKind,
    /** The option approved, or the one to change from. */
    val option: String? = null,
    val note: String = "",
) {
    /** Whether it can be sent: an approval names its option. */
    val isComplete: Boolean get() = kind != CardReviewMarkKind.Approve || option != null

    /** The note as the host keeps it, counted as it counts: in Unicode scalars. */
    val cappedNote: String get() = capped(note)

    /** The mark as the host reads it. */
    fun json(): JsonObject = buildJsonObject {
        put("mark", kind.wire)
        if (kind != CardReviewMarkKind.Skip) option?.let { put("option", it) }
        val note = note.trim()
        if (note.isNotEmpty()) put("note", cappedNote)
    }

    companion object {
        /** The plugin's cap on a note (card_actions cuts a note at MAX_VALUE_CHARS). */
        const val MaxNote = 2_000

        /** A note cut to the host's cap, counted as it counts: in Unicode scalars. */
        fun capped(text: String): String {
            if (text.codePointCount(0, text.length) <= MaxNote) return text
            return text.substring(0, text.offsetByCodePoints(0, MaxNote))
        }
    }
}

enum class CardReviewMarkKind(val wire: String) {
    Approve("approve"),
    Change("change"),
    Skip("skip"),
}

/**
 * A round as the host keeps it: the pages its options open, by decision and
 * option id ("d1/A"), how many rounds the review has, and the marks sent on
 * it (`RichReviewCard.swift:152-208`).
 */
data class CardReviewRound(
    val round: Int,
    val rounds: Int,
    val pages: Map<String, String>,
    /** What its pages come to, in bytes. */
    val pageBytes: Int,
    val marks: Map<String, CardReviewMark>,
    val note: String?,
    val decisions: List<CardReviewDecision>,
) {
    val wasSent: Boolean get() = marks.isNotEmpty() || note != null

    fun page(decision: String, option: String): String? = pages["$decision/$option"]
}

// MARK: - The tap (`RichReviewCard.swift:210-242`)

/** What a review's Send posts, and the message the user sends with it. */
object ReviewCards {

    /** The tap's action word (`RichReviewTap.action`). */
    const val Action = "review"

    /** "Picked" for a quick pick, "Sent review" otherwise (`RichReviewSender.send`). */
    fun label(review: CardReview): String = if (review.isQuickPick) tr("Picked") else tr("Sent review")

    /**
     * The marks' tap: the round's marks, the round's note, and the words the
     * message starts with, so the plugin hears the message in the user's
     * language. The card goes too, as iOS sends its normalized JSON.
     */
    fun body(
        card: ReviewCard,
        review: CardReview,
        marks: Map<String, CardReviewMark>,
        note: String,
    ): JsonObject {
        val entries = buildJsonArray {
            review.decisions.forEach { decision ->
                val mark = marks[decision.id] ?: return@forEach
                if (!mark.isComplete) return@forEach
                add(
                    buildJsonObject {
                        mark.json().forEach { (key, value) -> put(key, value) }
                        put("decision", decision.id)
                    },
                )
            }
        }
        val given = buildJsonObject {
            put("round", review.round)
            put("marks", entries)
            put("label", label(review))
            val trimmed = note.trim()
            if (trimmed.isNotEmpty()) put("note", CardReviewMark.capped(trimmed))
        }
        return buildJsonObject {
            put("card", cardJson(card))
            put("action", Action)
            put("review", given)
        }
    }

    /**
     * The user's message about the marks: "Picked B · Line" for a quick pick,
     * "Sent review · Recipe app home" otherwise, kept a plain message.
     */
    fun message(review: CardReview, marks: Map<String, CardReviewMark>, title: String?): String {
        val label = label(review)
        if (review.isQuickPick) {
            val decision = review.decisions.first()
            val mark = marks[decision.id]
            val option = mark?.let { decision.option(it.option) }
            // A name a message can't carry (a file's, say) leaves the label
            // alone, as `plain_message` refuses what starts with / or !.
            if (mark?.kind == CardReviewMarkKind.Approve && option != null) {
                val text = "$label ${option.name}"
                // iOS checks the whole message, not the name alone
                // (`RichReviewCard.swift:236-239`).
                return if (isPlainMessage(text)) text else label
            }
        }
        return cardActionMessage(label, title)
    }

    /**
     * The card as the tap carries it: the parsed card written back as the
     * normalized JSON iOS sends (`RichCard.normalizedJSON`, `RichCard.swift:132-134`).
     */
    internal fun cardJson(card: ReviewCard): JsonObject {
        val review = card.review
        return buildJsonObject {
            put("type", CardKind.Review.wire)
            card.title?.let { put("title", it) }
            card.live?.let { put("live", it) }
            card.source?.let { source ->
                put(
                    "source",
                    buildJsonObject {
                        put("name", source.name)
                        source.url?.let { put("url", it) }
                    },
                )
            }
            put(
                "review",
                buildJsonObject {
                    put("id", review.id)
                    put("round", review.round)
                    review.forRef?.let { put("for", it) }
                    put(
                        "decisions",
                        buildJsonArray {
                            review.decisions.forEach { decision -> add(decisionJson(decision)) }
                        },
                    )
                    if (review.settled.isNotEmpty()) {
                        put(
                            "settled",
                            buildJsonArray {
                                review.settled.forEach { settled ->
                                    add(
                                        buildJsonObject {
                                            put("title", settled.title)
                                            put("mark", if (settled.approved) "approve" else "skip")
                                            settled.choice?.let { put("choice", it) }
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }
    }

    private fun decisionJson(decision: CardReviewDecision): JsonObject = buildJsonObject {
        put("id", decision.id)
        put("title", decision.title)
        decision.text?.let { put("text", it) }
        put("layout", decision.layout.wire)
        put(
            "options",
            buildJsonArray {
                decision.options.forEach { option ->
                    add(
                        buildJsonObject {
                            put("id", option.id)
                            put("label", option.label)
                            option.text?.let { put("text", it) }
                            if (option.recommended) put("recommended", true)
                            put("kind", option.kind.wire)
                            option.url?.let { put("url", it) }
                        },
                    )
                }
            },
        )
    }

    // MARK: A round the host kept (`RichReviewCard.swift:155-208, 315-321`)

    /**
     * A round as the host answered it, its decisions checked as a review
     * card's are (the schema's caps on decisions, options and their text);
     * nil when it isn't one.
     */
    fun round(value: JsonElement?, id: String): CardReviewRound? {
        val obj = value as? JsonObject ?: return null
        val round = obj.integer("round") ?: return null
        val rounds = obj.integer("rounds") ?: return null
        // Host text, bounded as every other page Conduit previews: a page
        // over the preview's 4 MB ceiling isn't drawn, nor pages past the
        // round's own budget (the plugin keeps a round under 6 MB).
        var bytes = 0
        val pages = linkedMapOf<String, String>()
        val given = obj["pages"] as? JsonObject
        for (key in given?.keys?.sorted().orEmpty()) {
            val page = given?.string(key) ?: continue
            val size = page.toByteArray(Charsets.UTF_8).size
            if (size > HtmlPreviewDocument.maxDocumentBytes) continue
            if (bytes + size > MaxPageBytes) continue
            bytes += size
            pages[key] = page
        }
        val marks = mutableMapOf<String, CardReviewMark>()
        val sent = obj["marks"] as? JsonObject
        val entries = sent?.get("decisions") as? JsonArray ?: JsonArray(emptyList())
        for (raw in entries) {
            val entry = raw as? JsonObject ?: continue
            val decision = entry.string("decision") ?: continue
            val kind = entry.string("mark")
                ?.let { wire -> CardReviewMarkKind.entries.firstOrNull { it.wire == wire } }
                ?: continue
            marks[decision] = CardReviewMark(
                kind = kind,
                option = entry.string("option"),
                note = CardReviewMark.capped(entry.string("note") ?: ""),
            )
        }
        return CardReviewRound(
            round = round,
            rounds = rounds,
            pages = pages,
            pageBytes = bytes,
            marks = marks,
            note = sent?.string("note")?.let(CardReviewMark::capped),
            // Only a kept review's id has its decisions checked, as iOS
            // normalizes them through a card of that id.
            decisions = if (isReviewId(id)) reviewDecisions(obj["decisions"]) else emptyList(),
        )
    }

    /** The most page text a round keeps (iOS `RichReviewRound.maxPageBytes`). */
    const val MaxPageBytes = 8 * 1024 * 1024
}

/**
 * The message a card's tap sends: what the user tapped and on what
 * (`RichCardActionContext.message`, `RichComposedCard.swift:246-249`). The
 * title goes only while the message stays a plain one.
 */
internal fun cardActionMessage(label: String, title: String?): String {
    if (title.isNullOrEmpty()) return label
    val both = "$label · $title"
    return if (isPlainMessage(both)) both else label
}

// MARK: - Reading a round from the host

/**
 * Reads a review's round from the host (GET /boards/reviews), kept for the
 * launch: a card drawn again shows its pages without asking again (iOS
 * `RichReviewLoader`, `RichReviewCard.swift:244-339`).
 *
 * A round read once is shown without asking again unless the caller asks for
 * a fresh one; a row redrawn within [rowFreshFor] of its last read takes the
 * round it just read (issue 2149), while the review sheet, where marking
 * happens, always asks again.
 */
class ReviewRounds(private val now: () -> Long = System::currentTimeMillis) {

    /**
     * A Hermes' answer for a review's id and round, the round under
     * `review`; nil while none is connected. Set by the open chat, as iOS'
     * `AppState.installRichReviewReader` sets it (`AppState+Boards.swift:212-219`).
     */
    var read: (suspend (id: String, round: Int?) -> JsonObject?)? = null

    /** Rounds kept, least recently read first. */
    private val rounds = LinkedHashMap<String, CardReviewRound>()
    /** When each kept round was read from the host. */
    private val readAt = mutableMapOf<String, Long>()

    /**
     * A round, or nil when the host has none or couldn't be asked. [fresh]
     * asks again (its marks may have gone since), unless it was read within
     * [freshFor].
     */
    suspend fun round(
        id: String,
        number: Int,
        fresh: Boolean = false,
        freshFor: Long? = null,
    ): CardReviewRound? {
        val key = key(id, number)
        rounds[key]?.let { kept ->
            if (!fresh) return kept
            val at = readAt[key]
            if (freshFor != null && at != null && now() - at < freshFor) return kept
        }
        val read = read ?: return null
        if (!isReviewId(id)) return null
        val answer = try {
            read(id, number)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        val round = ReviewCards.round(answer?.get("review"), id) ?: return null
        rounds.remove(key)
        rounds[key] = round
        readAt[key] = now()
        // The newest rounds stay, a dozen at most and their pages within
        // the budget; the one just read always does.
        while (rounds.size > 1 &&
            (rounds.size > KeptRounds || rounds.values.sumOf { it.pageBytes } > KeptPageBytes)
        ) {
            val dropped = rounds.keys.first()
            rounds.remove(dropped)
            readAt.remove(dropped)
        }
        return round
    }

    /** A round already read this launch, without asking the host. */
    fun kept(id: String, number: Int): CardReviewRound? = rounds[key(id, number)]

    /** Forgets a round, after the user sent marks on it. */
    fun forget(id: String, number: Int) {
        val key = key(id, number)
        rounds.remove(key)
        readAt.remove(key)
    }

    fun clear() {
        rounds.clear()
        readAt.clear()
    }

    private fun key(id: String, number: Int): String = "$id#$number"

    companion object {
        /** The plugin's review rounds (`RichReviewLoader.path`, `RichReviewCard.swift:251`). */
        const val Path = "/api/plugins/conduit_push/boards/reviews"

        private const val KeptRounds = 12

        /** The most page text the kept rounds hold together (iOS `keptPageBytes`). */
        private const val KeptPageBytes = 24 * 1024 * 1024

        /**
         * How long a card's row takes a round it read as fresh: the row is
         * drawn again each time it scrolls back, and a round can be
         * megabytes (`RichReviewLoader.rowFreshFor`, issue 2149).
         */
        const val rowFreshFor: Long = 30_000

        /** The app's one store, as iOS's `RichReviewLoader.shared`. */
        val shared = ReviewRounds()
    }
}

// MARK: - Parsing

/** The schema's `maxItems` for a review's decisions. */
private const val MaxDecisions = 6

/** The schema's `maxItems` for a decision's options, and its `minItems`. */
private const val MaxOptions = 6
private const val MinOptions = 2

/** The schema's `maxItems` for a review's settled lines. */
private const val MaxSettled = 12

private val reviewIdPattern = Regex("^rv-[0-9a-f]{16}$")
private val workRefPattern = Regex("^W[0-9]{1,6}$")

/** Whether an id names a review the host keeps (`RichCardSchema.swift:744-750`). */
internal fun isReviewId(text: String): Boolean = reviewIdPattern.matches(text)

/** Whether text is a workstream's ref, like W3 (`RichCardSchema.swift:752-755`). */
internal fun isWorkRef(text: String): Boolean = workRefPattern.matches(text)

/**
 * A review card, or nil when the schema would drop it: its id is the host's,
 * its round is 1 to 99, and at least one decision survives
 * (`RichCardSchema.swift:760-793`).
 */
internal fun reviewCard(
    obj: JsonObject,
    id: Int,
    title: String?,
    live: String?,
    source: CardSource?,
): ReviewCard? {
    val review = obj.obj("review") ?: return null
    val reviewId = review.text("id", 40) ?: return null
    if (!isReviewId(reviewId)) return null
    val round = review.integer("round")?.takeIf { it in 1..99 } ?: return null
    val decisions = reviewDecisions(review["decisions"])
    if (decisions.isEmpty()) return null
    return ReviewCard(
        id = id,
        title = title,
        live = live,
        source = source,
        review = CardReview(
            id = reviewId,
            round = round,
            // A ref the schema doesn't know is dropped, not the card.
            forRef = review.text("for", 8)?.takeIf(::isWorkRef),
            decisions = decisions,
            settled = settled(review["settled"]),
        ),
    )
}

/**
 * A round's decisions, checked as a card's are: one per id, each with two or
 * more options of their own ids, and a picture only with an https link
 * (`RichCardSchema.swift:760-793`).
 */
private fun reviewDecisions(value: JsonElement?): List<CardReviewDecision> {
    val list = value as? JsonArray ?: return emptyList()
    // The schema's maxItems counts valid decisions before its rules drop a
    // repeated id (`RichCardSchema.swift:233-242, 766-770`).
    val normalized = mutableListOf<CardReviewDecision>()
    for (raw in list) {
        if (normalized.size == MaxDecisions) break
        val decision = (raw as? JsonObject)?.let(::reviewDecision) ?: continue
        normalized += decision
    }
    val kept = mutableListOf<CardReviewDecision>()
    val seen = mutableSetOf<String>()
    // Only a decision kept holds its id: a later one may still use it.
    for (decision in normalized) if (seen.add(decision.id)) kept += decision
    return kept
}

private fun reviewDecision(obj: JsonObject): CardReviewDecision? {
    val id = obj.text("id", 40) ?: return null
    val title = obj.text("title", 80) ?: return null
    val options = reviewOptions(obj["options"]) ?: return null
    return CardReviewDecision(
        id = id,
        title = title,
        text = obj.text("text", 300),
        layout = obj.text("layout")?.lowercase()
            ?.let { wire -> CardReviewLayout.entries.firstOrNull { it.wire == wire } }
            ?: CardReviewLayout.Side,
        options = options,
    )
}

/** A decision's options, or nil when fewer than two survive. */
private fun reviewOptions(value: JsonElement?): List<CardReviewOption>? {
    val list = value as? JsonArray ?: return null
    // As with decisions, maxItems counts normalized options before the
    // rules drop a repeated id or a picture without an https link
    // (`RichCardSchema.swift:766-790`).
    val normalized = mutableListOf<CardReviewOption>()
    for (raw in list) {
        if (normalized.size == MaxOptions) break
        val obj = raw as? JsonObject ?: continue
        val id = obj.text("id", 40) ?: continue
        val label = obj.text("label", 60) ?: continue
        val kind = obj.text("kind")?.lowercase()
            ?.let { wire -> CardReviewOptionKind.entries.firstOrNull { it.wire == wire } }
            ?: continue
        normalized += CardReviewOption(
            id = id,
            label = label,
            text = obj.text("text", 200),
            recommended = obj.boolean("recommended") == true,
            kind = kind,
            url = obj.webUrl("url"),
        )
    }
    val kept = mutableListOf<CardReviewOption>()
    val seen = mutableSetOf<String>()
    var recommended = false
    for (option in normalized) {
        if (option.id in seen) continue
        // The phone loads pictures over https only; a page opens from the host.
        if (option.kind == CardReviewOptionKind.Image && option.url?.lowercase()?.startsWith("https://") != true) continue
        val isRecommended = option.recommended && !recommended
        if (isRecommended) recommended = true
        seen += option.id
        kept += option.copy(
            recommended = isRecommended,
            url = if (option.kind == CardReviewOptionKind.Image) option.url else null,
        )
    }
    return kept.takeIf { it.size >= MinOptions }
}

/** Decisions an earlier round settled, each an approve or a skip. */
private fun settled(value: JsonElement?): List<CardReviewSettled> {
    val list = value as? JsonArray ?: return emptyList()
    val kept = mutableListOf<CardReviewSettled>()
    for (raw in list) {
        if (kept.size == MaxSettled) break
        val obj = raw as? JsonObject ?: continue
        val title = obj.text("title", 80) ?: continue
        // Enums match without regard to case (`RichCardSchema.swift:264-266`).
        val approved = when (obj.string("mark")?.lowercase()) {
            "approve" -> true
            "skip" -> false
            else -> continue
        }
        kept += CardReviewSettled(
            title = title,
            approved = approved,
            choice = obj.text("choice", 60),
        )
    }
    return kept
}
