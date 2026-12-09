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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Skill Hub, after iOS SkillHub.swift and CapabilitiesStore's hub routes. */
class SkillHubTest {

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `a hub skill without a readable name takes its identifier's last part`() {
        val skill = SkillHubParse.skill(obj("""{"identifier":"official/security/sherlock","name":"---","description":" d ","trust_level":"trusted","repo":"owner/repo"}""")
        )!!
        assertEquals("sherlock", skill.name)
        assertEquals("d", skill.description)
        assertEquals("trusted", skill.trustLevel)
        assertEquals("https://github.com/owner/repo", skill.repoUrl)
        assertNull(SkillHubParse.skill(obj("""{"description":"no id"}""")))
        assertEquals("community", SkillHubParse.skill(obj("""{"name":"x"}"""))!!.trustLevel)
    }

    @Test
    fun `a repo is a link only when it is a web address or owner slash name`() {
        fun repo(r: String) = HubSkill("n", "i", "", "", "community", r, emptyList()).repoUrl
        assertEquals("https://example.com/x", repo("https://example.com/x"))
        assertNull(repo("javascript:alert(1)"))
        assertNull(repo("a/b/c"))
        assertNull(repo("owner name/x"))
        assertNull(HubSkill("n", "i", "", "", "community", null, emptyList()).repoUrl)
    }

    @Test
    fun `the snapshot reads sources, featured skills without repeats and installed names`() {
        val hub = SkillHubParse.snapshot(
            obj(
                """{"sources":[{"id":"official","label":"Official"},{"id":"skills-sh","label":"skills.sh","searchable":false,"rate_limited":true},{"label":"no id"}],
                  "index_available":true,
                  "featured":[{"identifier":"a/b","name":"B"},{"identifier":"a/b","name":"B again"},{"identifier":"c","name":"C"}],
                  "installed":{"a/b":{"name":"b-skill"},"c":{}}}""",
            ),
        )
        assertEquals(listOf("official"), hub.searchableSources.map { it.id })
        assertTrue(hub.sources[1].rateLimited)
        assertEquals(listOf("B", "C"), hub.featured.map { it.name })
        assertEquals(mapOf("a/b" to "b-skill", "c" to "c"), hub.installed)
        assertTrue(hub.indexAvailable)
        assertEquals("skills.sh", hub.sourceLabel("skills-sh"))
        assertEquals("unknown", hub.sourceLabel("unknown"))
    }

    @Test
    fun `search results keep the sources that timed out`() {
        val r = SkillHubParse.results(obj("""{"results":[{"identifier":"x"}],"timed_out":["github"," "],"installed":{"x":{"name":"x"}}}"""))
        assertEquals(1, r.results.size)
        assertEquals(listOf("github"), r.timedOut)
        assertEquals("x", r.installed["x"])
    }

    @Test
    fun `a scan lists the worst findings first and defaults to asking`() {
        val scan = SkillHubParse.scan(
            obj(
                """{"verdict":"caution","policy":"block","policy_reason":"bad",
                  "findings":[{"severity":"low","file":"a.py","line":3,"description":"l"},
                              {"severity":"CRITICAL","category":"exec","description":"c"},
                              {"severity":"low","description":"l2"}]}""",
            ),
        )
        assertEquals(SkillHubScan.Policy.BLOCK, scan.policy)
        assertEquals(listOf("critical", "low", "low"), scan.findings.map { it.severity })
        assertEquals(listOf(1, 0, 2), scan.findings.map { it.id })
        assertEquals("a.py:3", scan.findings[1].location)
        assertNull(scan.findings[0].location)
        assertEquals(SkillHubScan.Policy.ASK, SkillHubParse.scan(obj("""{"policy":"weird"}""")).policy)
        assertEquals(SkillHubScan.Policy.ALLOW, SkillHubParse.scan(obj("""{"policy":"allow"}""")).policy)
    }

    @Test
    fun `updates need a name or an identifier`() {
        val updates = SkillHubParse.updates(obj("""{"updates":[{"identifier":"a/b","source":"github"},{"name":"n"},{"source":"x"}]}"""))
        assertEquals(listOf("a/b", "n"), updates.map { it.name })
        assertEquals("a/b", updates[0].id)
        assertEquals("n", updates[1].id)
    }

    @Test
    fun `an action succeeds only when it stopped with exit code 0, and the last real log line is the reason`() {
        val ok = SkillHubParse.actionStatus(obj("""{"running":false,"exit_code":0,"lines":["done"]}"""))
        assertTrue(ok.succeeded)
        assertFalse(SkillHubParse.actionStatus(obj("""{"running":true,"exit_code":0}""")).succeeded)
        val failed = SkillHubParse.actionStatus(obj("""{"running":false,"exit_code":1,"lines":["boom"," ","=== end ==="]}"""))
        assertFalse(failed.succeeded)
        assertEquals("boom", failed.failureReason)
    }

    @Test
    fun `a missing hub route is a 405 or the bare not found`() {
        assertTrue(SkillHubParse.isMissingRoute(app.conduit.android.net.DashboardHttpException(405, "")))
        assertTrue(SkillHubParse.isMissingRoute(app.conduit.android.net.DashboardHttpException(404, "Not Found")))
        assertFalse(SkillHubParse.isMissingRoute(app.conduit.android.net.DashboardHttpException(404, "Profile missing")))
        assertFalse(SkillHubParse.isMissingRoute(java.io.IOException("x")))
    }

    // --- routes ---

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun api() = SkillHubApi(
        DashboardHttp(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), OkHttpClient()),
        pollMillis = 0,
    )

    @Test
    fun `search asks every source or one, with the limit and profile`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"results":[]}"""))
        api().search("work", "pdf tools", "github")
        val path = server.takeRequest().path!!
        assertTrue(path, path.startsWith("/api/skills/hub/search?"))
        assertTrue(path, "q=pdf%20tools" in path || "q=pdf+tools" in path)
        assertTrue(path, "limit=50" in path && "source=github" in path && "profile=work" in path)
    }

    @Test
    fun `a scan and a preview ask by identifier`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"policy":"allow"}"""))
        server.enqueue(MockResponse().setBody("""{"skill_md":"# Hi"}"""))
        assertEquals(SkillHubScan.Policy.ALLOW, api().scan("default", "a/b").policy)
        assertEquals("/api/skills/hub/scan?identifier=a%2Fb", server.takeRequest().path)
        assertEquals("# Hi", api().preview("default", "a/b"))
        assertEquals("/api/skills/hub/preview?identifier=a%2Fb", server.takeRequest().path)
    }

    @Test
    fun `an install posts the identifier and waits for the action to stop`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"name":"skill-install-1"}"""))
        server.enqueue(MockResponse().setBody("""{"running":true}"""))
        server.enqueue(MockResponse().setBody("""{"running":false,"exit_code":0,"lines":[]}"""))
        api().install("default", "a/b")
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/api/skills/hub/install", post.path)
        assertEquals("""{"identifier":"a/b","profile":"default"}""", post.body.readUtf8())
        assertEquals("/api/actions/skill-install-1/status?lines=200", server.takeRequest().path)
        server.takeRequest()
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a failed install says why`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"name":"x"}"""))
        server.enqueue(MockResponse().setBody("""{"running":false,"exit_code":2,"lines":["blocked by scan"]}"""))
        try {
            api().install("default", "a/b")
            fail("expected a failure")
        } catch (e: HubActionFailed) {
            assertEquals("blocked by scan", e.message)
        }
    }

    @Test
    fun `an install Hermes never started is refused`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{}"""))
        try {
            api().install("default", "a/b")
            fail("expected a failure")
        } catch (e: HubActionFailed) {
            assertTrue(e.message!!.isNotEmpty())
        }
    }

    @Test
    fun `update all uses the fixed action name when Hermes names none`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{}"""))
        server.enqueue(MockResponse().setBody("""{"running":false,"exit_code":0}"""))
        api().updateAll("work")
        assertEquals("/api/skills/hub/update?profile=work", server.takeRequest().path)
        assertEquals("/api/actions/skills-update/status?lines=200", server.takeRequest().path)
    }

    @Test
    fun `uninstall posts the skill name`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"name":"rm-1"}"""))
        server.enqueue(MockResponse().setBody("""{"running":false,"exit_code":0}"""))
        api().uninstall("default", "b-skill")
        assertEquals("""{"name":"b-skill","profile":"default"}""", server.takeRequest().also { assertEquals("/api/skills/hub/uninstall", it.path) }.body.readUtf8())
    }
}
