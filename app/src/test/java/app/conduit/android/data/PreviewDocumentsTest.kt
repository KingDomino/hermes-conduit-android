package app.conduit.android.data

import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pages kept between appearances, ported from iOS `HTMLPreviewDocuments`
 * (`HTMLPreviewBlock.swift:518`) and its tests
 * (`ConduitTests/HTMLPreviewDocumentsTests.swift`).
 */
class PreviewDocumentsTest {

    private var clock = 1_000_000L

    private fun documents() = PreviewDocuments(now = { clock })

    private fun dataUrl(html: String): PreviewRead =
        PreviewRead.DataUrl(
            "data:text/html;base64," + Base64.getEncoder().encodeToString(html.toByteArray(Charsets.UTF_8)),
        )

    @Test
    fun `a page read is kept and fresh for a while`() = runBlocking {
        val store = documents()
        var reads = 0
        val html = store.read("a") { reads += 1; dataUrl("<p>one</p>") }
        assertEquals("<p>one</p>", html)
        assertEquals(1, reads)
        val kept = store.kept("a")
        assertNotNull(kept)
        assertTrue(store.isFresh(kept!!))

        // A kept page is answered without asking the host again.
        assertEquals("<p>one</p>", store.read("a") { reads += 1; dataUrl("<p>two</p>") })
        assertEquals(1, reads)

        clock += PreviewDocuments.freshFor + 1
        assertTrue(!store.isFresh(kept))
        assertEquals("<p>two</p>", store.read("a") { reads += 1; dataUrl("<p>two</p>") })
        assertEquals(2, reads)
    }

    @Test
    fun `two rows naming one file share one read`() = runBlocking {
        val store = documents()
        var reads = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val fetch: suspend () -> PreviewRead = {
            reads += 1
            started.complete(Unit)
            release.await()
            dataUrl("<p>shared</p>")
        }
        coroutineScope {
            val first = async { store.read("a", fetch) }
            val second = async { store.read("a", fetch) }
            started.await()
            release.complete(Unit)
            assertEquals(
                listOf("<p>shared</p>", "<p>shared</p>"),
                listOf(first.await(), second.await()),
            )
        }
        assertEquals(1, reads)
    }

    @Test
    fun `a file that could not be read waits before asking again`() = runBlocking {
        val store = documents()
        var reads = 0
        val failing: suspend () -> PreviewRead = { reads += 1; PreviewRead.Gone }
        assertNull(store.read("a", failing))
        assertNull(store.read("a", failing))
        assertEquals(1, reads)

        clock += PreviewDocuments.freshFor + 1
        assertNull(store.read("a", failing))
        assertEquals(2, reads)
    }

    @Test
    fun `a kept page whose file no longer reads is dropped`() = runBlocking {
        val store = documents()
        store.read("a") { dataUrl("<p>one</p>") }
        assertNotNull(store.kept("a"))

        clock += PreviewDocuments.freshFor + 1
        assertNull(store.read("a") { PreviewRead.Gone })
        assertNull(store.kept("a"))

        clock += PreviewDocuments.freshFor + 1
        assertEquals("<p>two</p>", store.read("a") { dataUrl("<p>two</p>") })
        assertEquals("<p>two</p>", store.kept("a")?.html)
    }

    @Test
    fun `a kept page outlasts a Hermes that could not be asked`() = runBlocking {
        val store = documents()
        store.read("a") { dataUrl("<p>one</p>") }

        clock += PreviewDocuments.freshFor + 1
        assertNull(store.read("a") { PreviewRead.Failed })
        assertEquals("<p>one</p>", store.kept("a")?.html)

        // Not asked again at once.
        var reads = 0
        assertNull(store.read("a") { reads += 1; PreviewRead.Failed })
        assertEquals(0, reads)
        assertEquals("<p>one</p>", store.kept("a")?.html)
    }

    @Test
    fun `a file that reads but is no page is dropped`() = runBlocking {
        val store = documents()
        store.read("a") { dataUrl("<p>one</p>") }

        clock += PreviewDocuments.freshFor + 1
        assertNull(store.read("a") { PreviewRead.DataUrl("data:text/html;base64,%%%") })
        assertNull(store.kept("a"))
    }

    @Test
    fun `only the latest pages are kept, the one shown longest ago goes`() = runBlocking {
        val store = documents()
        for (index in 0..PreviewDocuments.capacity) {
            store.keep("<p>$index</p>", "page$index")
        }
        assertNull(store.kept("page0"))
        assertNotNull(store.kept("page${PreviewDocuments.capacity}"))

        // Showing a page again keeps it over one shown longer ago.
        val fresh = documents()
        for (index in 0 until PreviewDocuments.capacity) {
            fresh.keep("<p>$index</p>", "page$index")
        }
        assertNotNull(fresh.kept("page0"))
        fresh.keep("<p>new</p>", "new")
        assertNotNull(fresh.kept("page0"))
        assertNull(fresh.kept("page1"))
    }
}
