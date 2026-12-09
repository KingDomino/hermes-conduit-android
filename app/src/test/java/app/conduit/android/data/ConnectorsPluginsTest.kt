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

/** Connectors and Plugins, after iOS CapabilityCatalogModels.swift and CapabilitiesStore. */
class ConnectorsPluginsTest {

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val servers = ConnectorsParse.servers(
        obj(
            """{"servers":[
              {"name":"fs","transport":"stdio","command":"npx","args":["-y","pkg",8080,true],"enabled":true},
              {"name":"remote","transport":"http","url":"https://x.test/mcp","auth":"oauth","enabled":true},
              {"name":"off","url":"","enabled":false},
              {"name":"fromplug","source":"plugin","plugin":"p","enabled":true},
              {"transport":"http"}
            ]}""",
        ),
    )

    @Test
    fun `servers read their fields, numbers and booleans as written, and skip rows with no name`() {
        assertEquals(listOf("fs", "remote", "off", "fromplug"), servers.map { it.name })
        assertEquals(listOf("-y", "pkg", "8080", "true"), servers[0].args)
        assertEquals("unknown", servers[2].transport)
        assertNull(servers[2].url)
        assertEquals("oauth", servers[1].auth)
        assertTrue(servers[3].isFromPlugin)
        assertFalse(servers[0].isFromPlugin)
        assertFalse(servers[2].enabled)
    }

    @Test
    fun `a probe error shaped like auth means sign in, not broken`() {
        val s = servers[1]
        fun state(p: ConnectorProbe?, probing: Boolean = false) = ConnectorState.of(s, p, probing)
        assertEquals(ConnectorState.Unknown, state(null))
        assertEquals(ConnectorState.Checking, state(null, true))
        assertEquals(ConnectorState.On(2), state(ConnectorProbe(true, null, listOf(ConnectorProbe.Tool("a", ""), ConnectorProbe.Tool("b", "")))))
        assertEquals(ConnectorState.NeedsSignIn, state(ConnectorProbe(false, "HTTP 401 Unauthorized", emptyList())))
        assertEquals(ConnectorState.Failed("spawn ENOENT"), state(ConnectorProbe(false, "spawn ENOENT", emptyList())))
        assertEquals(ConnectorState.Off, ConnectorState.of(servers[2], null, false))
    }

    @Test
    fun `groups put broken servers first, hide installed catalog entries and match a search`() {
        val catalog = ConnectorsParse.catalog(
            obj(
                """{"entries":[
                  {"name":"zeta","description":"Zeta tools","auth_type":"api_key","required_env":[{"name":"KEY","prompt":"","required":true}]},
                  {"name":"alpha","description":"Alpha","installed":true},
                  {"name":"fs","description":"already configured"},
                  {"name":"beta","description":"Beta","needs_install":true}
                ]}""",
            ),
        )
        assertEquals("KEY", catalog[0].requiredEnv.single().prompt)
        val states = mapOf(
            "fs" to ConnectorState.On(3),
            "remote" to ConnectorState.NeedsSignIn,
            "fromplug" to ConnectorState.Failed("x"),
        )
        val groups = ConnectorsParse.groups(servers, catalog, states, "")
        assertEquals(listOf("fromplug", "remote", "fs"), groups.connected.map { it.name })
        assertEquals(listOf("off"), groups.off.map { it.name })
        assertEquals(listOf("beta", "zeta"), groups.available.map { it.name })
        assertEquals(listOf("zeta"), ConnectorsParse.groups(servers, catalog, states, "tools").available.map { it.name })
        assertEquals(listOf("remote"), ConnectorsParse.groups(servers, catalog, states, "x.test").connected.map { it.name })
    }

    @Test
    fun `plugins hide plumbing and bundled ones except two, sorted by name`() {
        val rows = PluginsParse.installed(
            obj(
                """{"plugins":[
                  {"name":"zed","source":"user","runtime_status":"enabled","can_remove":true,"path":"/home/x/plugins/zed-dir"},
                  {"name":"disk-cleanup","source":"bundled"},
                  {"name":"other-bundled","source":"bundled"},
                  {"name":"platforms/discord","source":"user"},
                  {"name":"Alpha","source":"git","can_update_git":true,"auth_required":true,"auth_command":"login"}
                ]}""",
            ),
        )
        assertEquals(listOf("Alpha", "disk-cleanup", "zed"), rows.map { it.name })
        assertEquals("zed-dir", rows[2].folderName)
        assertEquals("Alpha", rows[0].folderName)
        assertTrue(rows[2].isEnabled)
        assertEquals("inactive", rows[0].runtimeStatus)
        assertTrue(rows[0].canUpdate)
        assertEquals("login", rows[0].authCommand)
    }

    @Test
    fun `the catalog reads capabilities and offers official entries first`() {
        val entries = PluginsParse.catalog(
            obj(
                """{"entries":[
                  {"name":"c1","title":"Community","tier":"community","capabilities":{"provides_tools":["t"],"requires_env":["K"]}},
                  {"name":"o1","tier":"bundled"},
                  {"name":"v1","tier":"verified","installed":true},
                  {"name":"v2","tier":"verified"}
                ]}""",
            ),
        )
        assertEquals(listOf("K"), entries[0].requiresEnv)
        assertEquals("Community", entries[0].displayName)
        assertEquals(listOf("o1", "v2", "c1"), PluginsParse.available(entries, "").map { it.name })
        assertEquals(listOf("c1"), PluginsParse.available(entries, "commun").map { it.name })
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

    private fun http() = DashboardHttp(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), OkHttpClient())

    @Test
    fun `a connector switch puts enabled and profile`() = runBlocking {
        server.enqueue(MockResponse().setBody("{}"))
        ConnectorsApi(http(), SkillHubApi(http(), 0)).setEnabled("work", "fs", false)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/mcp/servers/fs/enabled?profile=work", req.path)
        assertEquals("""{"enabled":false,"profile":"work"}""", req.body.readUtf8())
    }

    @Test
    fun `a connector test posts and reads the tools`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true,"tools":[{"name":"read","description":"Reads"}]}"""))
        val probe = ConnectorsApi(http(), SkillHubApi(http(), 0)).test("default", "fs")
        assertEquals("POST", server.takeRequest().method)
        assertTrue(probe.ok)
        assertEquals("read", probe.tools.single().name)
    }

    @Test
    fun `a catalog install sends the keys and waits when Hermes builds it in the background`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"background":true,"action":"mcp-build"}"""))
        server.enqueue(MockResponse().setBody("""{"running":false,"exit_code":0}"""))
        val entry = ConnectorsParse.catalog(obj("""{"entries":[{"name":"gh"}]}""")).single()
        ConnectorsApi(http(), SkillHubApi(http(), 0)).install("default", entry, mapOf("TOKEN" to "abc"))
        val body = server.takeRequest().body.readUtf8()
        assertEquals("""{"name":"gh","env":{"TOKEN":"abc"},"enable":true,"profile":"default"}""", body)
        assertEquals("/api/actions/mcp-build/status?lines=200", server.takeRequest().path)
    }

    @Test
    fun `plugins change only for the default profile`() = runBlocking {
        val api = PluginsApi(http())
        val plugin = AgentPluginRow("zed", null, "", "user", "disabled", true, false, "/p/zed-dir", false, null)
        try {
            api.setEnabled("work", plugin, true)
            org.junit.Assert.fail("expected a refusal")
        } catch (e: java.io.IOException) {
            assertEquals(0, server.requestCount)
        }
        server.enqueue(MockResponse().setBody("""{"restart_required":true}"""))
        assertTrue(api.setEnabled("default", plugin, true).restartRequired)
        assertEquals("/api/dashboard/agent-plugins/zed/enable", server.takeRequest().path)
    }

    @Test
    fun `a plugin update asks for consent, then reports up to date or a restart`() = runBlocking {
        val api = PluginsApi(http())
        val plugin = AgentPluginRow("zed", null, "", "git", "enabled", false, true, "/p/zed-dir", false, null)
        server.enqueue(MockResponse().setBody("""{"consent_required":true,"delta_lines":["+ network"]}"""))
        assertEquals(PluginUpdate.NeedsConsent(listOf("+ network")), api.update("default", plugin))
        assertEquals("/api/dashboard/agent-plugins/zed-dir/update", server.takeRequest().path)
        server.enqueue(MockResponse().setBody("""{"unchanged":true}"""))
        assertEquals(PluginUpdate.UpToDate, api.update("default", plugin))
        server.takeRequest()
        server.enqueue(MockResponse().setBody("""{}"""))
        assertEquals(PluginUpdate.Updated(true), api.update("default", plugin, true))
        assertEquals("""{"accept_capabilities":true}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun `a plugin install names the catalog entry and reads missing keys`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"missing_env":["A",{"name":"B"}],"restart_required":true}"""))
        val entry = PluginsParse.catalog(obj("""{"entries":[{"name":"cat-1"}]}""")).single()
        val change = PluginsApi(http()).install("default", entry)
        assertEquals(listOf("A", "B"), change.missingEnv)
        assertTrue(change.restartRequired)
        assertEquals("""{"identifier":"","catalog_name":"cat-1","enable":true}""", server.takeRequest().body.readUtf8())
    }
}
