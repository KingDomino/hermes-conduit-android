package app.conduit.android.data

import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardHttp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Settings > Models & providers, after iOS AppState+ProfileConfig.swift. */
class ModelDefaultsTest {

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val options = obj(
        """{"providers":[
          {"slug":"openrouter","name":"OpenRouter","models":["a/x","b/y"],"is_current":true},
          {"slug":"anthropic","name":"Anthropic","aliases":["claude"],"models":[{"id":"sonnet","label":"Sonnet","reasoning":true},{"model":"haiku"},{"foo":1}]},
          {"models":["orphan"]}
        ]}""",
    )

    @Test
    fun `provider rows read slug, aliases, labels and the current mark`() {
        val rows = ModelApi.providers(options)
        assertEquals(listOf("openrouter", "anthropic"), rows.map { it.name })
        assertTrue(rows[0].isCurrent)
        assertEquals("Anthropic", rows[1].title)
        assertEquals(listOf("sonnet", "haiku"), rows[1].models.map { it.id })
        assertEquals("Sonnet", rows[1].models[0].label)
        assertTrue(rows[1].models[0].reasoningCapable)
        assertTrue(rows[1].matches("  CLAUDE "))
        assertFalse(rows[1].matches(""))
    }

    @Test
    fun `the saved default comes from config, provider from info`() {
        val d = ModelApi.parse(
            options,
            obj("""{"model":"sonnet","provider":"anthropic"}"""),
            obj("""{"model":"b/y","agent":{"reasoning_effort":"HIGH"}}"""),
        )
        assertEquals("b/y", d.model)
        assertEquals("anthropic", d.provider)
        assertEquals("high", d.reasoning)
    }

    @Test
    fun `a nested config model wins and blank values are skipped`() {
        val d = ModelApi.parse(
            obj("""{"model":"opt-model","provider":"opt-prov"}"""),
            obj("""{"model":" ","provider":""}"""),
            obj("""{"model":{"default":"  m1 ","provider":"p1"}}"""),
        )
        assertEquals("m1", d.model)
        assertEquals("p1", d.provider)
        assertEquals("medium", d.reasoning)
    }

    @Test
    fun `reasoning effort reads the older keys and false means none`() {
        assertEquals("none", ModelApi.reasoningEffort(obj("""{"agent":{"reasoning_effort":false}}""")))
        assertEquals("none", ModelApi.reasoningEffort(obj("""{"reasoning":"off"}""")))
        assertEquals("low", ModelApi.reasoningEffort(obj("""{"reasoning_effort":"low"}""")))
        assertEquals("medium", ModelApi.reasoningEffort(obj("""{}""")))
    }

    @Test
    fun `selection matches the saved provider by alias, then current, then a unique model`() {
        val rows = ModelApi.providers(options)
        assertEquals("anthropic" to "haiku", ProfileModelDefaults(rows, "haiku", "claude", "medium").selection)
        assertEquals("openrouter" to "zzz", ProfileModelDefaults(rows, "zzz", "nope", "medium").selection)
        val noCurrent = rows.map { it.copy(isCurrent = false) }
        assertEquals("anthropic" to "sonnet", ProfileModelDefaults(noCurrent, "sonnet", "nope", "medium").selection)
        // Nothing saved: the first row's first model. An unvouched saved default is shown as saved.
        assertEquals("openrouter" to "a/x", ProfileModelDefaults(noCurrent, "", "", "medium").selection)
        assertEquals("custom" to "mystery", ProfileModelDefaults(noCurrent, "mystery", "custom", "medium").selection)
    }

    @Test
    fun `reasoning levels read and show their words`() {
        assertEquals(ReasoningLevel.OFF, ReasoningLevel.fromWord(""))
        assertEquals(ReasoningLevel.OFF, ReasoningLevel.fromWord("off"))
        assertEquals(ReasoningLevel.XHIGH, ReasoningLevel.fromWord(" XHigh "))
        assertNull(ReasoningLevel.fromWord("turbo-charged"))
        assertEquals("Extra High", ReasoningLevel.displayTitle("xhigh"))
        assertEquals("Turbo Charged", ReasoningLevel.displayTitle("turbo-charged"))
    }

    @Test
    fun `the write sets model default and provider, the effort, and drops the old reasoning key`() {
        val out = ModelApi.withMainModel(
            obj("""{"model":"old","reasoning":"low","agent":{"max_turns":9},"other":1}"""),
            provider = "anthropic", model = "sonnet", reasoning = "high",
        )
        assertEquals("sonnet", out["model"]!!.jsonObject["default"]!!.jsonPrimitive.content)
        assertEquals("anthropic", out["model"]!!.jsonObject["provider"]!!.jsonPrimitive.content)
        assertEquals("high", out["agent"]!!.jsonObject["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals("9", out["agent"]!!.jsonObject["max_turns"]!!.jsonPrimitive.content)
        assertNull(out["reasoning"])
        assertEquals("1", out["other"]!!.jsonPrimitive.content)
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

    private fun api(): ModelApi {
        val http = DashboardHttp(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), OkHttpClient())
        return ModelApi(http, ProfileConfigApi(http))
    }

    @Test
    fun `load reads options, info and config for the profile`() = runBlocking {
        val paths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.path.orEmpty()
                return MockResponse().setBody(
                    when {
                        request.path!!.startsWith("/api/model/options") -> """{"providers":[{"slug":"p","models":["m"]}]}"""
                        request.path!!.startsWith("/api/model/info") -> """{"model":"m","provider":"p"}"""
                        else -> """{"agent":{"reasoning_effort":"low"}}"""
                    },
                )
            }
        }
        val d = api().load("work")
        assertEquals(
            listOf(
                "/api/model/options?explicit_only=true&profile=work",
                "/api/model/info?profile=work",
                "/api/config?profile=work",
            ),
            paths,
        )
        assertEquals("m", d.model)
        assertEquals("low", d.reasoning)
    }

    @Test
    fun `saving posts the model then writes the config`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setBody("""{"model":"old"}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        api().setMain("default", "anthropic", "sonnet", "high")
        val set = server.takeRequest()
        assertEquals("POST", set.method)
        assertEquals("/api/model/set", set.path)
        assertEquals(
            """{"model":"sonnet","provider":"anthropic","scope":"main","profile":"default"}""",
            set.body.readUtf8(),
        )
        assertEquals("GET", server.takeRequest().method)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        val body = Json.parseToJsonElement(put.body.readUtf8()).jsonObject
        assertEquals("sonnet", body["config"]!!.jsonObject["model"]!!.jsonObject["default"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a model Hermes wants confirmed is not saved`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"confirm_required":true,"confirm_message":"Costs more. Sure?"}"""))
        try {
            api().setMain("default", "p", "m", "low")
            fail("expected a confirmation request")
        } catch (e: ModelConfirmRequired) {
            assertEquals("Costs more. Sure?", e.message)
        }
        assertEquals(1, server.requestCount)
    }
}
