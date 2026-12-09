package app.conduit.android.data

import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardHttp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Settings > Skills & tools, after iOS CapabilityCatalogModels.swift and AppState+Capabilities.swift. */
class CapabilitiesTest {

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val skillsAnswer = obj(
        """{"_array":[
          {"name":"web-search","description":"Search the web","category":"research","enabled":true,"provenance":"bundled","usage":5},
          {"name":"Alpha","category":"software-development","enabled":false,"provenance":"agent","usage":5,"locked":true},
          {"name":"zeta","enabled":true},
          {"description":"no name"}
        ]}""",
    )

    @Test
    fun `skills read their fields and skip rows with no name`() {
        val skills = CapabilitiesParse.skills(skillsAnswer)
        assertEquals(listOf("web-search", "Alpha", "zeta"), skills.map { it.name })
        assertEquals(true, skills[1].locked)
        assertEquals("agent", skills[1].provenance)
        assertNull(skills[2].usage)
        assertFalse(skills[1].enabled)
    }

    @Test
    fun `skills are ordered by use, then name`() {
        val skills = CapabilitiesParse.skills(skillsAnswer)
        assertEquals(listOf("Alpha", "web-search", "zeta"), CapabilitiesParse.sorted(skills, true).map { it.name })
        // Least used first: zeta has none, then the tied pair by name.
        assertEquals(listOf("zeta", "Alpha", "web-search"), CapabilitiesParse.sorted(skills, false).map { it.name })
    }

    @Test
    fun `search matches name, description and category`() {
        val skills = CapabilitiesParse.skills(skillsAnswer)
        assertEquals(listOf("web-search"), skills.filter { CapabilitiesParse.matches(it, "the web") }.map { it.name })
        assertEquals(listOf("Alpha"), skills.filter { CapabilitiesParse.matches(it, "software") }.map { it.name })
        assertEquals(3, skills.count { CapabilitiesParse.matches(it, "") })
    }

    @Test
    fun `categories read as words, acronyms in capitals`() {
        assertEquals("Software Development", CapabilitiesParse.prettyCategory("software-development"))
        assertEquals("MCP Tools", CapabilitiesParse.prettyCategory("mcp_tools"))
        assertEquals("General", CapabilitiesParse.prettyCategory(null))
        assertEquals("General", CapabilitiesParse.prettyCategory("  "))
        val skills = CapabilitiesParse.skills(skillsAnswer)
        assertEquals(listOf("", "research", "software-development"), CapabilitiesParse.categories(skills))
    }

    private val toolsetsAnswer = obj(
        """{"_array":[
          {"name":"web","label":"🌐 Web","description":"Search and read pages","enabled":true,"configured":false,"tools":["web_search","web_extract"]},
          {"name":"image_gen","enabled":false,"configured":true},
          {"name":"discord","label":"Discord","enabled":true},
          {"name":"browser","label":"Browser","enabled":true}
        ]}""",
    )

    @Test
    fun `toolsets are sorted by label, platform plumbing hidden, emoji stripped`() {
        val sets = CapabilitiesParse.toolsets(toolsetsAnswer)
        assertEquals(listOf("browser", "discord", "image_gen", "web"), sets.map { it.name })
        assertEquals(listOf("browser", "image_gen", "web"), sets.filter { CapabilitiesParse.isVisible(it) }.map { it.name })
        assertEquals("Web", CapabilitiesParse.label(sets.first { it.name == "web" }))
        assertEquals("Image Gen", CapabilitiesParse.label(sets.first { it.name == "image_gen" }))
        assertEquals(false, sets.first { it.name == "web" }.configured)
    }

    @Test
    fun `a toolset search reaches its tools`() {
        val web = CapabilitiesParse.toolsets(toolsetsAnswer).first { it.name == "web" }
        assertTrue(CapabilitiesParse.matches(web, "web_extract"))
        assertTrue(CapabilitiesParse.matches(web, "pages"))
        assertFalse(CapabilitiesParse.matches(web, "terminal"))
    }

    @Test
    fun `an answer wrapped in a named key reads too`() {
        assertEquals(1, CapabilitiesParse.skills(obj("""{"skills":[{"name":"a"}]}""")).size)
        assertEquals(1, CapabilitiesParse.toolsets(obj("""{"toolsets":[{"name":"a"}]}""")).size)
        assertEquals(0, CapabilitiesParse.skills(obj("""{}""")).size)
    }

    // ---- the routes ----

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun api() = CapabilitiesApi(
        DashboardHttp(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), OkHttpClient()),
    )

    @Test
    fun `lists are read for the profile`() = runBlocking {
        server.enqueue(MockResponse().setBody("""[{"name":"a","enabled":true}]"""))
        server.enqueue(MockResponse().setBody("""[{"name":"t","enabled":true}]"""))
        assertEquals("a", api().skills("work").single().name)
        assertEquals("/api/skills?profile=work", server.takeRequest().path)
        assertEquals("t", api().toolsets("default").single().name)
        assertEquals("/api/tools/toolsets", server.takeRequest().path)
    }

    @Test
    fun `a skill switch puts name, state and profile`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        api().setSkillEnabled("work", "web-search", false)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/skills/toggle", req.path)
        assertEquals("""{"name":"web-search","enabled":false,"profile":"work"}""", req.body.readUtf8())
    }

    @Test
    fun `a skill lock and a toolset switch use their own routes`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        api().setSkillLocked("default", "a", true)
        val lock = server.takeRequest()
        assertEquals("/api/skills/lock", lock.path)
        assertEquals("""{"name":"a","locked":true,"profile":"default"}""", lock.body.readUtf8())
        api().setToolsetEnabled("default", "image gen", true)
        val tool = server.takeRequest()
        assertEquals("PUT", tool.method)
        assertEquals("/api/tools/toolsets/image%20gen", tool.path)
        assertEquals("""{"enabled":true,"profile":"default"}""", tool.body.readUtf8())
    }
}
