package app.conduit.android.data

import app.conduit.android.proto.Parse
import app.conduit.android.proto.SessionSummary
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scheduled (cron) runs: iOS keeps them out of All and lists them under
 * Scheduled, a pinned run joining All like any pinned chat
 * (`Conduit/Views/SidebarView.swift:3090-3127`,
 * `Conduit/Views/V2/V2ChatsView.swift:242-289`).
 */
class CronFilterTest {

    private fun row(
        id: String,
        source: String? = "desktop",
        pinned: Boolean = false,
        updatedAt: Double? = 100.0,
    ) = SessionSummary(
        id = id,
        title = id,
        preview = null,
        updatedAt = updatedAt,
        profile = null,
        archived = false,
        pinned = pinned,
        source = source,
    )

    @Test
    fun `session rows keep their source`() {
        val json = """
            {"sessions": [
              {"id": "run", "source": "cron"},
              {"id": "chat", "source": "desktop"},
              {"id": "older"}
            ]}
        """.trimIndent()

        val rows = Parse.sessions(Json.parseToJsonElement(json))

        assertEquals(listOf("cron", "desktop", null), rows.map { it.source })
    }

    @Test
    fun `All leaves the cron runs out but keeps a pinned one`() {
        val chats = listOf(row("chat-a"), row("chat-b", pinned = true))
        val runs = listOf(row("run-a", source = "cron"), row("run-b", source = "cron", pinned = true))

        val listed = SessionManagement.filter(chats, runs, emptySet(), SessionsFilter.All)

        assertEquals(listOf("run-b", "chat-a", "chat-b"), listed.map { it.id })
        assertFalse(listed.any { SessionManagement.isCron(it) && !it.pinned })
    }

    @Test
    fun `Scheduled lists the cron runs only`() {
        val chats = listOf(row("chat-a"), row("chat-b"))
        val runs = listOf(row("run-a", source = "cron"), row("run-b", source = "cron"))

        assertEquals(
            listOf("run-a", "run-b"),
            SessionManagement.filter(chats, runs, emptySet(), SessionsFilter.Scheduled).map { it.id },
        )
    }

    @Test
    fun `In progress and Done look through the cron runs too, by recency`() {
        val chats = listOf(row("chat-a", updatedAt = 300.0))
        val runs = listOf(row("run-new", source = "cron", updatedAt = 400.0), row("run-old", source = "cron", updatedAt = 100.0))

        val inProgress = SessionManagement.filter(chats, runs, setOf("run-new"), SessionsFilter.InProgress)
        assertEquals(listOf("chat-a", "run-old"), inProgress.map { it.id })

        val done = SessionManagement.filter(chats, runs, setOf("run-new"), SessionsFilter.Done)
        assertEquals(listOf("run-new"), done.map { it.id })
    }

    @Test
    fun `a row without a time comes after the timed rows`() {
        val chats = listOf(row("chat-a", updatedAt = null))
        val runs = listOf(row("run-a", source = "cron", updatedAt = 50.0))

        assertEquals(
            listOf("run-a", "chat-a"),
            SessionManagement.mergedByRecency(chats, runs).map { it.id },
        )
    }

    @Test
    fun `Scheduled is a source filter, not a progress filter`() {
        assertFalse(SessionsFilter.Scheduled.isProgress)
        assertTrue(SessionManagement.isCron(row("run", source = "cron")))
        assertFalse(SessionManagement.isCron(row("chat", source = "desktop")))
    }
}
