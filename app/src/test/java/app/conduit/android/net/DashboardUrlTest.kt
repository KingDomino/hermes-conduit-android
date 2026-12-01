package app.conduit.android.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardUrlTest {

    @Test
    fun `normalize adds https scheme and strips trailing slash`() {
        assertEquals("https://example.com", DashboardUrl.normalize("example.com/"))
    }

    @Test
    fun `normalize keeps http scheme and strips trailing slash`() {
        assertEquals("http://100.1.2.3:9119", DashboardUrl.normalize("http://100.1.2.3:9119/"))
    }

    @Test
    fun `normalize keeps https scheme`() {
        assertEquals("https://example.com", DashboardUrl.normalize("https://example.com"))
    }

    @Test
    fun `normalize preserves path prefix`() {
        assertEquals("https://example.com/hermes", DashboardUrl.normalize("https://example.com/hermes/"))
    }

    @Test
    fun `normalize rejects non-http scheme`() {
        assertThrows(IllegalArgumentException::class.java) { DashboardUrl.normalize("ftp://x") }
    }

    @Test
    fun `endpoint appends path to base with path prefix`() {
        assertEquals(
            "https://e.com/hermes/api/status",
            DashboardUrl.endpoint("https://e.com/hermes", "/api/status").toString(),
        )
    }

    @Test
    fun `endpoint works on bare host base`() {
        assertEquals(
            "https://e.com/api/status",
            DashboardUrl.endpoint("https://e.com", "/api/status").toString(),
        )
    }

    @Test
    fun `endpoint tolerates trailing slash on base`() {
        assertEquals(
            "https://e.com/hermes/api/status",
            DashboardUrl.endpoint("https://e.com/hermes/", "/api/status").toString(),
        )
    }

    @Test
    fun `webSocket uses wss for https`() {
        assertEquals(
            "wss://e.com/hermes/api/ws?ticket=t1",
            DashboardUrl.webSocket("https://e.com/hermes", "t1"),
        )
    }

    @Test
    fun `webSocket uses ws for http`() {
        assertTrue(DashboardUrl.webSocket("http://h:9119", "t").startsWith("ws://"))
    }

    @Test
    fun `webSocket preserves path prefix`() {
        assertEquals(
            "ws://h:9119/hermes/api/ws?ticket=t1",
            DashboardUrl.webSocket("http://h:9119/hermes", "t1"),
        )
    }
}
