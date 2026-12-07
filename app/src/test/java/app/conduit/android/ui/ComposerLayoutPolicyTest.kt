package app.conduit.android.ui

import app.conduit.android.data.ComposerAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerLayoutPolicyTest {

    // --- resting vs in use (iOS ComposerBar.swift:1146-1178) ---

    @Test
    fun `an idle empty composer rests`() {
        assertTrue(rests(action = ComposerAction.Unavailable))
        assertTrue(rests(action = ComposerAction.Send))
        // V2 keeps Stop in the resting bar so the big voice button can start a call.
        assertTrue(rests(action = ComposerAction.Stop))
    }

    @Test
    fun `a draft or focus expands the composer`() {
        assertFalse(rests(hasText = true))
        assertFalse(rests(hasFocus = true))
        assertFalse(rests(hasReply = true))
    }

    @Test
    fun `a staged attachment expands the composer`() {
        // ComposerBar.swift:1146-1153: an attachment is part of the draft.
        assertFalse(rests(hasAttachments = true))
    }

    @Test
    fun `steer, interrupt and queue expand the composer`() {
        assertFalse(rests(action = ComposerAction.Steer))
        assertFalse(rests(action = ComposerAction.Interrupt))
        assertFalse(rests(action = ComposerAction.Queue))
    }

    @Test
    fun `round controls keep iOS' twelve point visual gap`() {
        // ComposerBar.swift:1245-1248: 32 pt faces, 12 pt apart.
        assertEquals(12f, ComposerLayoutPolicy.CONTROL_SPACING.value, 0.001f)
    }

    private fun rests(
        hasText: Boolean = false,
        hasFocus: Boolean = false,
        hasReply: Boolean = false,
        action: ComposerAction = ComposerAction.Unavailable,
        hasAttachments: Boolean = false,
    ): Boolean = ComposerLayoutPolicy.rests(
        hasText = hasText,
        hasFocus = hasFocus,
        hasReply = hasReply,
        action = action,
        hasAttachments = hasAttachments,
    )
}
