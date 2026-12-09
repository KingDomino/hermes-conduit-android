package app.conduit.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Chat's device-only settings (see ChatDeviceSettings.kt). */
class ChatDeviceSettingsTest {

    // --- defaults (iOS keeps these on the device, off or at the default) ---

    @Test
    fun `nothing saved reads as the defaults`() {
        val values = ChatDeviceSettingsValues.read()
        assertEquals(ChatTextSize.Default, values.textSize)
        assertEquals(ChatFontStyle.System, values.fontStyle)
        assertFalse(values.returnKeySends)
        assertTrue(values.autocorrect)
        assertFalse(values.collapseLongReplies)
        assertEquals(ChatLongReplies.DEFAULT_LINES, values.longReplyLines)
        assertEquals(AttachmentSizeLimit.DEFAULT_MEGABYTES, values.attachmentLimitMegabytes)
        assertEquals(ChatStepSummary.Summary, values.stepSummary)
        assertTrue(values.cronReports)
        assertTrue(values.haptics)
    }

    // --- text size ---

    @Test
    fun `each text size keeps its scale`() {
        assertEquals(0.9f, ChatTextSize.Small.scale, 0f)
        assertEquals(1.0f, ChatTextSize.Default.scale, 0f)
        assertEquals(1.15f, ChatTextSize.Large.scale, 0f)
        assertEquals(1.3f, ChatTextSize.ExtraLarge.scale, 0f)
    }

    @Test
    fun `an unknown saved text size falls back to the default`() {
        assertEquals(ChatTextSize.Large, ChatTextSize.fromStored("Large"))
        assertEquals(ChatTextSize.Default, ChatTextSize.fromStored(null))
        assertEquals(ChatTextSize.Default, ChatTextSize.fromStored("Huge"))
        assertEquals(ChatTextSize.Default, ChatTextSize.fromStored(""))
    }

    // --- font style ---

    @Test
    fun `an unknown saved font style falls back to the system font`() {
        assertEquals(ChatFontStyle.Serif, ChatFontStyle.fromStored("Serif"))
        assertEquals(ChatFontStyle.Monospace, ChatFontStyle.fromStored("Monospace"))
        assertEquals(ChatFontStyle.Rounded, ChatFontStyle.fromStored("Rounded"))
        assertEquals(ChatFontStyle.System, ChatFontStyle.fromStored(null))
        assertEquals(ChatFontStyle.System, ChatFontStyle.fromStored("Comic"))
    }

    // --- step summaries ---

    @Test
    fun `an unknown saved step summary falls back to summary`() {
        assertEquals(ChatStepSummary.Detailed, ChatStepSummary.fromStored("Detailed"))
        assertEquals(ChatStepSummary.Hidden, ChatStepSummary.fromStored("Hidden"))
        assertEquals(ChatStepSummary.Summary, ChatStepSummary.fromStored(null))
        assertEquals(ChatStepSummary.Summary, ChatStepSummary.fromStored("Expanded"))
    }

    // --- long replies ---

    @Test
    fun `long reply thresholds are the three choices and clamp at each end`() {
        assertEquals(listOf(15, 30, 60), ChatLongReplies.THRESHOLDS)
        assertEquals(15, ChatLongReplies.clampedLines(1))
        assertEquals(15, ChatLongReplies.clampedLines(15))
        assertEquals(30, ChatLongReplies.clampedLines(30))
        assertEquals(60, ChatLongReplies.clampedLines(60))
        assertEquals(60, ChatLongReplies.clampedLines(500))
    }

    @Test
    fun `a missing or nonsense saved threshold is the default`() {
        assertEquals(30, ChatLongReplies.fromStored(null))
        assertEquals(30, ChatLongReplies.fromStored(0))
        assertEquals(30, ChatLongReplies.fromStored(-4))
        assertEquals(15, ChatLongReplies.fromStored(15))
        assertEquals(60, ChatLongReplies.fromStored(999))
    }

    @Test
    fun `a reply over the threshold collapses only when the setting is on`() {
        val long = (1..31).joinToString("\n") { "line $it" }
        assertTrue(ChatLongReplies.shouldCollapse(long, enabled = true, limitLines = 30))
        assertFalse(ChatLongReplies.shouldCollapse(long, enabled = false, limitLines = 30))
        assertFalse(ChatLongReplies.shouldCollapse("short\nreply", enabled = true, limitLines = 30))
    }

    @Test
    fun `a reply exactly at the threshold stays open`() {
        val atLimit = (1..30).joinToString("\n") { "line $it" }
        assertEquals(30, ChatLongReplies.lineCount(atLimit))
        assertFalse(ChatLongReplies.shouldCollapse(atLimit, enabled = true, limitLines = 30))
    }

    @Test
    fun `the collapsed reply is its first lines only`() {
        val text = (1..40).joinToString("\n") { "line $it" }
        val shown = ChatLongReplies.firstLines(text, 15)
        assertEquals(15, ChatLongReplies.lineCount(shown))
        assertTrue(shown.startsWith("line 1\n"))
        assertTrue(shown.endsWith("\nline 15"))
    }

    @Test
    fun `line counting treats a trailing newline as the end of the last line`() {
        assertEquals(0, ChatLongReplies.lineCount(""))
        assertEquals(1, ChatLongReplies.lineCount("one line"))
        assertEquals(2, ChatLongReplies.lineCount("one\ntwo"))
        assertEquals(2, ChatLongReplies.lineCount("one\ntwo\n"))
    }

    // --- attachment limit ---

    @Test
    fun `the attachment limit clamps to what the composer accepts`() {
        assertEquals(AttachmentSizeLimit.CHOICES, ChatAttachmentLimitPolicy.CHOICES)
        assertEquals(16, ChatAttachmentLimitPolicy.fromStored(null))
        assertEquals(16, ChatAttachmentLimitPolicy.fromStored(0))
        assertEquals(32, ChatAttachmentLimitPolicy.fromStored(32))
        assertEquals(256, ChatAttachmentLimitPolicy.fromStored(1_000))
        assertTrue(ChatAttachmentLimitPolicy.isRisky(32))
        assertFalse(ChatAttachmentLimitPolicy.isRisky(16))
    }

    // --- reading saved preferences ---

    @Test
    fun `saved preferences are decoded together`() {
        val values = ChatDeviceSettingsValues.read(
            textSize = "ExtraLarge",
            fontStyle = "Serif",
            returnKeySends = true,
            autocorrect = false,
            collapseLongReplies = true,
            longReplyLines = 15,
            attachmentLimitMegabytes = 64,
            stepSummary = "Hidden",
            cronReports = false,
            haptics = false,
        )
        assertEquals(ChatTextSize.ExtraLarge, values.textSize)
        assertEquals(ChatFontStyle.Serif, values.fontStyle)
        assertTrue(values.returnKeySends)
        assertFalse(values.autocorrect)
        assertTrue(values.collapseLongReplies)
        assertEquals(15, values.longReplyLines)
        assertEquals(64, values.attachmentLimitMegabytes)
        assertEquals(ChatStepSummary.Hidden, values.stepSummary)
        assertFalse(values.cronReports)
        assertFalse(values.haptics)
    }
}
