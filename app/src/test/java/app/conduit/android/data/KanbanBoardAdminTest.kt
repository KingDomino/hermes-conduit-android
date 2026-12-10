package app.conduit.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board editor's pure parts, after iOS KanbanBoardAdministrationSupport.swift. */
class KanbanBoardAdminTest {

    private fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject

    private val projects = listOf(
        KanbanProject(id = "p1", slug = "shop", name = "Shop", primaryPath = "/repos/shop"),
    )

    private fun board(
        name: String? = "Alpha",
        description: String? = "",
        projectId: String? = null,
        defaultWorkdir: String? = null,
    ) = KanbanBoardInfo(
        slug = "alpha",
        name = name,
        total = null,
        isCurrent = false,
        archived = false,
        description = description,
        defaultWorkdir = defaultWorkdir,
        projectId = projectId,
    )

    @Test
    fun `a slug is derived from the name like desktop`() {
        assertEquals("my-board", KanbanBoardSlugPolicy.derivedSlug("  My Board! "))
        assertEquals("hello-world", KanbanBoardSlugPolicy.derivedSlug("Hello -- World"))
        assertEquals("2026-roadmap", KanbanBoardSlugPolicy.derivedSlug("2026 Roadmap"))
        assertEquals("", KanbanBoardSlugPolicy.derivedSlug("!!!"))
        assertEquals("", KanbanBoardSlugPolicy.derivedSlug(""))
    }

    @Test
    fun `a slug must start lowercase alphanumeric and fit 64`() {
        assertTrue(KanbanBoardSlugPolicy.isValid("a"))
        assertTrue(KanbanBoardSlugPolicy.isValid("a_b-1"))
        assertTrue(KanbanBoardSlugPolicy.isValid("a".repeat(64)))
        assertFalse(KanbanBoardSlugPolicy.isValid(""))
        assertFalse(KanbanBoardSlugPolicy.isValid("A"))
        assertFalse(KanbanBoardSlugPolicy.isValid("-a"))
        assertFalse(KanbanBoardSlugPolicy.isValid("_a"))
        assertFalse(KanbanBoardSlugPolicy.isValid("a b"))
        assertFalse(KanbanBoardSlugPolicy.isValid("a".repeat(65)))
    }

    @Test
    fun `a pure name edit never touches project or workdir`() {
        val patch = KanbanBoardPatchPolicy.patch(
            baseline = board(name = "Alpha"),
            draft = KanbanBoardEditorDraft("Beta", "", null, KanbanDefaultWorkspace.None),
            projects = projects,
        )
        assertEquals("Beta", patch["name"]!!.jsonPrimitive.content)
        assertFalse(patch.containsKey("project_id"))
        assertFalse(patch.containsKey("default_workdir"))
        assertFalse(patch.containsKey("description"))
    }

    @Test
    fun `an unchanged draft makes an empty patch`() {
        val baseline = board(name = "Alpha", projectId = "p1", defaultWorkdir = "/repos/shop")
        val patch = KanbanBoardPatchPolicy.patch(
            baseline = baseline,
            draft = KanbanBoardEditorDraft("Alpha", "", "p1", KanbanDefaultWorkspace.ProjectDefault),
            projects = projects,
        )
        assertTrue(patch.isEmpty())
    }

    @Test
    fun `clearing the project and the workdir is sent as empty strings`() {
        val patch = KanbanBoardPatchPolicy.patch(
            baseline = board(name = "Alpha", projectId = "p1", defaultWorkdir = "/repos/shop"),
            draft = KanbanBoardEditorDraft("Alpha", "", null, KanbanDefaultWorkspace.None),
            projects = projects,
        )
        assertEquals("", patch["project_id"]!!.jsonPrimitive.content)
        assertEquals("", patch["default_workdir"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a scratch board sends no workdir`() {
        val patch = KanbanBoardPatchPolicy.patch(
            baseline = board(name = "Alpha"),
            draft = KanbanBoardEditorDraft("Alpha", "", null, KanbanDefaultWorkspace.None),
            projects = projects,
        )
        assertTrue(patch.isEmpty())
    }

    @Test
    fun `a changed custom path is sent and an unchanged one is not`() {
        val baseline = board(name = "Alpha", defaultWorkdir = "/old")
        val changed = KanbanBoardPatchPolicy.patch(
            baseline = baseline,
            draft = KanbanBoardEditorDraft("Alpha", "", null, KanbanDefaultWorkspace.Custom(" /new ")),
            projects = projects,
        )
        assertEquals("/new", changed["default_workdir"]!!.jsonPrimitive.content)

        val same = KanbanBoardPatchPolicy.patch(
            baseline = baseline,
            draft = KanbanBoardEditorDraft("Alpha", "", null, KanbanDefaultWorkspace.Custom("/old")),
            projects = projects,
        )
        assertTrue(same.isEmpty())
    }

    @Test
    fun `a project change carries the custom path even when it did not change`() {
        val patch = KanbanBoardPatchPolicy.patch(
            baseline = board(name = "Alpha", defaultWorkdir = "/old"),
            draft = KanbanBoardEditorDraft("Alpha", "", "p1", KanbanDefaultWorkspace.Custom("/old")),
            projects = projects,
        )
        assertEquals("p1", patch["project_id"]!!.jsonPrimitive.content)
        assertEquals("/old", patch["default_workdir"]!!.jsonPrimitive.content)
    }

    @Test
    fun `project default re-sends the project when the workdir drifted`() {
        val drifted = KanbanBoardPatchPolicy.patch(
            baseline = board(name = "Alpha", projectId = "p1", defaultWorkdir = "/elsewhere"),
            draft = KanbanBoardEditorDraft("Alpha", "", "p1", KanbanDefaultWorkspace.ProjectDefault),
            projects = projects,
        )
        assertEquals("p1", drifted["project_id"]!!.jsonPrimitive.content)
        assertFalse(drifted.containsKey("default_workdir"))

        val following = KanbanBoardPatchPolicy.patch(
            baseline = board(name = "Alpha", projectId = "p1", defaultWorkdir = "/repos/shop"),
            draft = KanbanBoardEditorDraft("Alpha", "", "p1", KanbanDefaultWorkspace.ProjectDefault),
            projects = projects,
        )
        assertTrue(following.isEmpty())
    }

    @Test
    fun `a new board never moves the server board pointer`() {
        val request = KanbanBoardPatchPolicy.createRequest(
            slug = "beta",
            name = "Beta",
            description = "",
            projectId = "p1",
            workspace = KanbanDefaultWorkspace.Custom(" /repos/shop "),
        )
        assertEquals("beta", request["slug"]!!.jsonPrimitive.content)
        assertEquals("Beta", request["name"]!!.jsonPrimitive.content)
        assertEquals("p1", request["project_id"]!!.jsonPrimitive.content)
        assertEquals("/repos/shop", request["default_workdir"]!!.jsonPrimitive.content)
        assertEquals("false", request["switch"]!!.jsonPrimitive.content)
        assertFalse(request.containsKey("description"))
    }

    @Test
    fun `a project default board sends no workdir`() {
        val request = KanbanBoardPatchPolicy.createRequest(
            slug = "beta",
            name = "",
            description = "Some words",
            projectId = null,
            workspace = KanbanDefaultWorkspace.ProjectDefault,
        )
        assertFalse(request.containsKey("name"))
        assertFalse(request.containsKey("project_id"))
        assertFalse(request.containsKey("default_workdir"))
        assertEquals("Some words", request["description"]!!.jsonPrimitive.content)
    }

    @Test
    fun `the workspace rows follow the project's primary repo`() {
        assertEquals(
            KanbanDefaultWorkspace.ProjectDefault,
            KanbanBoardWorkspacePresentation.derive(projectId = "p1", defaultWorkdir = null, projects = projects),
        )
        assertEquals(
            KanbanDefaultWorkspace.ProjectDefault,
            KanbanBoardWorkspacePresentation.derive(projectId = "p1", defaultWorkdir = "/repos/shop", projects = projects),
        )
        assertEquals(
            KanbanDefaultWorkspace.Custom("/elsewhere"),
            KanbanBoardWorkspacePresentation.derive(projectId = "p1", defaultWorkdir = "/elsewhere", projects = projects),
        )
        assertEquals(
            KanbanDefaultWorkspace.Custom("/solo"),
            KanbanBoardWorkspacePresentation.derive(projectId = null, defaultWorkdir = "/solo", projects = projects),
        )
        assertEquals(
            KanbanDefaultWorkspace.None,
            KanbanBoardWorkspacePresentation.derive(projectId = "", defaultWorkdir = "", projects = projects),
        )
    }

    @Test
    fun `the effective directory previews the current draft`() {
        assertEquals(
            "/repos/shop",
            KanbanBoardWorkspacePresentation.previewDirectory(
                KanbanDefaultWorkspace.ProjectDefault, "p1", projects,
            ),
        )
        assertEquals(
            "/typed",
            KanbanBoardWorkspacePresentation.previewDirectory(
                KanbanDefaultWorkspace.Custom(" /typed "), null, projects,
            ),
        )
        assertNull(
            KanbanBoardWorkspacePresentation.previewDirectory(
                KanbanDefaultWorkspace.None, "p1", projects,
            ),
        )
    }

    @Test
    fun `board metadata carries what the editor seeds from`() {
        val boards = KanbanParse.boards(
            obj(
                """{"boards":[{"slug":"alpha","name":"Alpha","description":"Words",
                    "default_workdir":"/repos/shop","project_id":"p1"}],"current":"alpha"}""",
            ),
        )
        val info = boards.boards.single()
        assertEquals("Words", info.description)
        assertEquals("/repos/shop", info.defaultWorkdir)
        assertEquals("p1", info.projectId)
        assertNull(KanbanParse.boardInfo(obj("""{"name":"no slug"}""")))
    }

    @Test
    fun `the project roster reads ids and primary paths`() {
        val roster = KanbanParse.projects(
            obj(
                """{"projects":[{"id":"p1","slug":"shop","name":"Shop","primary_path":"/repos/shop"},
                    {"slug":"broken"},{"id":"p2","name":""}]}""",
            ),
        )
        assertEquals(listOf("p1", "p2"), roster.map { it.id })
        assertEquals("/repos/shop", roster[0].primaryPath)
        assertEquals("p2", roster[1].slug)
        assertEquals("p2", roster[1].name)
        assertNull(roster[1].primaryPath)
    }
}
