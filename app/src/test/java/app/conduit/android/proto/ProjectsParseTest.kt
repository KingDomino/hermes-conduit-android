package app.conduit.android.proto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2 task 2.7 slice B: `projects.tree`, `projects.project_sessions` and
 * `projects.create` (plan2.md §11), normalized as iOS does
 * (`HermesClient.swift:6187-6280`).
 */
class ProjectsParseTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/plan2/$name")!!.readText()

    private fun frame(text: String): JsonObject = json.parseToJsonElement(text).jsonObject

    // --- projects.tree (projects_tree.json) ---

    @Test
    fun `tree from fixture reads home, discovered and declared projects`() {
        val projects = ProjectsParse.tree(json.parseToJsonElement(fixture("projects_tree.json")), profile = "default")
        assertEquals(3, projects.size)
        val home = projects[0]
        assertEquals("__no_project__", home.id)
        assertTrue(home.isHome)
        assertFalse(home.isAuto)
        assertNull(home.primaryPath)
        assertEquals(29, home.sessionCount)
        assertEquals(3, home.previewSessions.size)
        assertEquals("default", home.previewSessions.first().profile)
        assertTrue(home.previewSessions.first().updatedAt!! > 0.0)
        val declared = projects[1]
        assertTrue(declared.isAuto)
        assertTrue(declared.primaryPath != null)
        assertEquals(5, declared.sessionCount)
        assertEquals("default", declared.listedProfile)
        // A repo Hermes found with no chats still lists.
        assertEquals(1, projects[2].sessionCount)
        assertTrue(projects[2].previewSessions.isEmpty())
    }

    @Test
    fun `tree without an id is dropped and an unknown flag falls back by id prefix`() {
        val projects = ProjectsParse.tree(
            frame(
                """
                {"projects":[
                  {"label":"No id"},
                  {"id":"p_abc","title":"Made here"},
                  {"id":"/tmp/repo","label":"Found"},
                  {"id":"__no_project__","label":"Home","isNoProject":true}
                ]}
                """.trimIndent(),
            ),
        )
        assertEquals(3, projects.size)
        assertEquals("Made here", projects[0].title)
        assertFalse(projects[0].isAuto)
        assertTrue(projects[1].isAuto)
        assertTrue(projects[2].isHome)
    }

    // --- projects.project_sessions (projects_project_sessions.json) ---

    @Test
    fun `project sessions from fixture reads the empty project`() {
        val detail = ProjectsParse.projectSessions(
            json.parseToJsonElement(fixture("projects_project_sessions.json")),
        )
        assertNotNull(detail)
        assertEquals("p_70778c7b", detail!!.id)
        assertEquals("Plan2TestProject", detail.title)
        assertTrue(detail.lanes.isEmpty())
    }

    @Test
    fun `lanes come from repos and their groups with a repo prefix when there are two`() {
        val detail = ProjectsParse.projectSessions(
            frame(
                """
                {"project":{"id":"p_1","label":"Work","repos":[
                  {"label":"app","path":"/src/app","groups":[
                    {"id":"g1","label":"master","path":"/src/app","sessions":[
                      {"id":"s1","title":"One","started_at":10},
                      {"id":"s2","title":"Two","started_at":20}
                    ]},
                    {"id":"g2","label":"empty","path":"/src/app/empty","sessions":[]}
                  ]},
                  {"label":"lib","path":"/src/lib","groups":[
                    {"id":"g3","label":"voice","path":"/src/lib/.worktrees/voice","sessions":[
                      {"id":"s3","title":"Three","started_at":30}
                    ]}
                  ]}
                ]}}
                """.trimIndent(),
            ),
        )
        assertNotNull(detail)
        assertEquals(2, detail!!.lanes.size)
        assertEquals("app · master", detail.lanes[0].title)
        assertEquals("/src/app", detail.lanes[0].path)
        assertEquals(2, detail.lanes[0].sessions.size)
        assertEquals("lib · voice", detail.lanes[1].title)
        assertEquals("/src/lib/.worktrees/voice", detail.lanes[1].path)
    }

    @Test
    fun `a project with no lanes falls back to its recent chats`() {
        val detail = ProjectsParse.projectSessions(
            frame(
                """
                {"project":{"id":"p_2","label":"Solo","repos":[],
                  "previewSessions":[{"id":"s1","title":"One","started_at":10}]}}
                """.trimIndent(),
            ),
        )!!
        assertEquals(1, detail.lanes.size)
        assertEquals("Recent", detail.lanes.single().title)
        assertEquals("s1", detail.lanes.single().sessions.single().id)
    }

    // --- projects.create (projects_create.json) ---

    @Test
    fun `a created project reads from its answer`() {
        val created = ProjectsParse.createdProject(json.parseToJsonElement(fixture("projects_create.json")))
        assertNotNull(created)
        assertEquals("p_70778c7b", created!!.id)
        assertEquals("Plan2TestProject", created.title)
        assertFalse(created.isAuto)
        assertFalse(created.isHome)
        assertNull(created.primaryPath)
    }

    // --- unread on session rows (plan2.md §12) ---

    @Test
    fun `session rows carry hermes unread flag`() {
        val sessions = Parse.sessions(
            frame(
                """
                {"sessions":[
                  {"id":"a","title":"A","unread":true},
                  {"id":"b","title":"B","unread":false},
                  {"id":"c","title":"C"}
                ]}
                """.trimIndent(),
            ),
        )
        assertEquals(true, sessions[0].unread)
        assertEquals(false, sessions[1].unread)
        assertNull(sessions[2].unread)
    }
}
