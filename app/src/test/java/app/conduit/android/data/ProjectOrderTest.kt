package app.conduit.android.data

import app.conduit.android.proto.ProjectSummary
import app.conduit.android.proto.SessionSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectOrderTest {
    private fun project(id: String, title: String, last: Double? = null, home: Boolean = false, path: String? = null) =
        ProjectSummary(id = id, title = title, primaryPath = path, isHome = home, lastActive = last)

    private val home = project("home", "Home", home = true)
    private val alpha = project("a", "Alpha", last = 10.0)
    private val beta = project("b", "beta", last = 30.0)
    private val gamma = project("c", "Gamma", last = null)

    @Test
    fun `recent puts the newest chat first, none last, and Home leads`() {
        val shown = ProjectOrder.arranged(listOf(gamma, alpha, home, beta), ProjectSort.Recent)
        assertEquals(listOf("home", "b", "a", "c"), shown.map { it.id })
    }

    @Test
    fun `name sorts case-insensitively with Home first`() {
        val shown = ProjectOrder.arranged(listOf(gamma, beta, home, alpha), ProjectSort.Name)
        assertEquals(listOf("home", "a", "b", "c"), shown.map { it.id })
    }

    @Test
    fun `a newest preview chat stands in for a missing last active`() {
        val preview = SessionSummary("s1", "t", null, updatedAt = 99.0, profile = null, archived = false)
        val withPreview = project("p", "Preview").copy(previewSessions = listOf(preview))
        assertEquals(99.0, ProjectOrder.lastActivity(withPreview)!!, 0.0)
    }

    @Test
    fun `a project's key is its main folder, else its id`() {
        assertEquals("/srv/app", ProjectOrder.key(project("x", "X", path = "/srv/app/")))
        assertEquals("x", ProjectOrder.key(project("x", "X")))
    }

    @Test
    fun `search matches titles and preview chats ignoring case and accents`() {
        val cafe = project("d", "Café").copy(
            previewSessions = listOf(SessionSummary("s", "Fix login", null, null, null, false)),
        )
        val all = listOf(home, alpha, cafe)
        assertEquals(listOf("d"), ProjectOrder.search(all, "cafe").map { it.id })
        assertEquals(listOf("d"), ProjectOrder.search(all, "LOGIN").map { it.id })
        assertEquals(all, ProjectOrder.search(all, "  "))
        assertEquals(emptyList<ProjectSummary>(), ProjectOrder.search(all, "zzz"))
    }
}
