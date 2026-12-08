package app.conduit.android.proto

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/*
 * The media card: photos, videos and audio Hermes found, with where they're
 * from (iOS `Cards/RichMediaCard.swift:17-45`, drawn in
 * `RichMediaCardViews.swift:50-188`). A card keeps only direct links the
 * phone can load, so an item whose url isn't https is dropped, and a card
 * that keeps none is dropped with it (`RichCardSchema.swift:439-452`,
 * `RichCard.swift:146`). The field limits are card-schema.json's `media`:
 * twelve items, a url, artwork and page of 500, a title of 120, who made it
 * of 80, a caption of 300, and a duration of 1 to 86400 seconds.
 *
 * Parsing lives here rather than in `proto/Cards.kt`; only [CardKind] and
 * the branch in `Cards.parseCard` name a new kind there.
 */

// MARK: - The card (`RichMediaCard.swift:17-45`)

/** Photos, videos and audio to look at or play (`RichCard.swift:76`). */
data class MediaCard(
    override val id: Int,
    override val title: String?,
    override val live: String?,
    override val source: CardSource?,
    val media: List<CardMedia>,
) : RichCard {
    override fun withLive(live: String?) = copy(live = live)
}

data class CardMedia(
    val kind: CardMediaKind,
    /** A direct https link to the file or stream. */
    val url: String,
    val title: String?,
    /** Who made it: the artist, channel or photographer. */
    val by: String?,
    /** A line about it. */
    val caption: String?,
    /** Seconds, for video and audio. */
    val duration: Int?,
    /** A still or cover, for video and audio. */
    val artwork: String?,
    /** The page it's on. */
    val page: String?,
) {
    /** The still a tile shows: a photo itself, or a video's cover. */
    val picture: String? get() = if (kind == CardMediaKind.Image) url else artwork
}

enum class CardMediaKind(val wire: String) {
    Image("image"),
    Video("video"),
    Audio("audio"),
}

// MARK: - Parsing

/** The schema's `maxItems` for a card's media. */
private const val MaxMediaItems = 12

internal fun mediaCard(
    obj: JsonObject,
    id: Int,
    title: String?,
    live: String?,
    source: CardSource?,
): MediaCard? {
    // A media card always says where it's from (`RichCard.swift:146`).
    source ?: return null
    val list = obj["media"] as? JsonArray ?: return null
    val media = mutableListOf<CardMedia>()
    for (element in list) {
        if (media.size == MaxMediaItems) break
        val item = (element as? JsonObject)?.let(::media) ?: continue
        media += item
    }
    // The phone loads media over https only (`RichCardSchema.swift:441-443`).
    val kept = media.filter { it.url.lowercase().startsWith("https://") }
    if (kept.isEmpty()) return null
    return MediaCard(id = id, title = title, live = live, source = source, media = kept)
}

/** One item, or nil when the schema would drop it (card-schema.json's `media`). */
private fun media(obj: JsonObject): CardMedia? {
    val kind = obj.text("kind")?.lowercase()
        ?.let { wire -> CardMediaKind.entries.firstOrNull { it.wire == wire } }
        ?: return null
    val url = obj.webUrl("url") ?: return null
    val image = kind == CardMediaKind.Image
    return CardMedia(
        kind = kind,
        url = url,
        title = obj.text("title", 120),
        by = obj.text("by", 80),
        caption = obj.text("caption", 300),
        // An image keeps no duration, and its artwork goes with it
        // (`RichCardSchema.swift:444-449`).
        duration = if (image) null else obj.integer("duration")?.takeIf { it in 1..86_400 },
        artwork = if (image) null else https(obj.webUrl("artwork")),
        page = obj.webUrl("page"),
    )
}

/** A link the phone may load, only when it's https (`RichCardSchema.swift:445-447`). */
private fun https(value: String?): String? =
    value?.takeIf { it.lowercase().startsWith("https://") }
