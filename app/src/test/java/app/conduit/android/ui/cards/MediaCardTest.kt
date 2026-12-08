package app.conduit.android.ui.cards

import app.conduit.android.proto.CardMedia
import app.conduit.android.proto.CardMediaKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice D: the media card's clock and its spoken label (iOS
 * `RichMediaClock` and `RichMediaText.spoken`, `RichMediaCardViews.swift:176-188`).
 */
class MediaCardTest {

    private fun item(
        kind: CardMediaKind = CardMediaKind.Video,
        url: String = "https://example.com/clip.mp4",
        title: String? = null,
        by: String? = null,
        caption: String? = null,
    ) = CardMedia(kind = kind, url = url, title = title, by = by, caption = caption, duration = null, artwork = null, page = null)

    // --- the clock (`RichMediaClock.text`, RichMediaCardViews.swift:181-188) ---

    @Test
    fun `the clock reads minutes and seconds`() {
        assertEquals("0:00", mediaClock(0))
        assertEquals("0:05", mediaClock(5))
        assertEquals("3:05", mediaClock(185))
        assertEquals("59:59", mediaClock(3599))
    }

    @Test
    fun `an hour adds the hours`() {
        assertEquals("1:00:00", mediaClock(3600))
        assertEquals("1:02:09", mediaClock(3729))
        assertEquals("24:00:00", mediaClock(86_400))
    }

    @Test
    fun `a negative length reads as zero`() {
        assertEquals("0:00", mediaClock(-5))
    }

    // --- the spoken label (`RichMediaText.spoken`, RichMediaCardViews.swift:176-178) ---

    @Test
    fun `the spoken label joins the title maker and caption`() {
        assertEquals(
            "The bridge, Ana, Just after sunrise",
            mediaSpoken(item(title = "The bridge", by = "Ana", caption = "Just after sunrise")),
        )
    }

    @Test
    fun `without a title the spoken label names the file`() {
        assertEquals("clip.mp4, Ana", mediaSpoken(item(url = "https://example.com/clip.mp4", by = "Ana")))
    }

    @Test
    fun `the spoken label leaves out what it has not`() {
        assertEquals("clip.mp4", mediaSpoken(item()))
        assertEquals("A clip", mediaSpoken(item(title = "A clip")))
        assertEquals("clip.mp4, A line", mediaSpoken(item(caption = "A line")))
    }
}
