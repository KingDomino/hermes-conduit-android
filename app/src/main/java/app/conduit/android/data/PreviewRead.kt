package app.conduit.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * A gateway file read for a `::preview` page: its data URL, or why there's
 * none. Ported from iOS `GatewayMediaRead` (`GatewayMediaDataURLResolver.swift:28`).
 */
sealed interface PreviewRead {
    data class DataUrl(val dataUrl: String) : PreviewRead

    /** Hermes answered and can't give it: gone, unreadable or too large. */
    data object Gone : PreviewRead

    /** Hermes couldn't be asked just now; a later ask may read it. */
    data object Failed : PreviewRead
}

/**
 * The preview pages read lately, so a row scrolled away and back shows its
 * page without reading and decoding the file again (iOS
 * `HTMLPreviewDocuments`, `HTMLPreviewBlock.swift:518`). Keyed by the file on
 * the connected Hermes, so another server's same-named file never lends its
 * page.
 *
 * A page this young is shown without asking the host again, a file that
 * couldn't be read waits before being asked again, and a kept page whose file
 * Hermes says is gone is dropped. A page Hermes only couldn't be asked for is
 * kept, and the next appearance asks again (iOS issues 1961, 2003, 2015).
 */
class PreviewDocuments(private val now: () -> Long = System::currentTimeMillis) {

    data class Kept(val html: String, val readAt: Long)

    private val lock = Any()
    private val pages = LinkedHashMap<String, Kept>()
    private val failedAt = mutableMapOf<String, Long>()
    private val inFlight = mutableMapOf<String, CompletableDeferred<String?>>()

    /** The kept page, which counts as just used: the page dropped at capacity is the one shown longest ago. */
    fun kept(key: String): Kept? = synchronized(lock) {
        val page = pages[key] ?: return null
        pages.remove(key)
        pages[key] = page
        page
    }

    fun isFresh(kept: Kept): Boolean = now() - kept.readAt < freshFor

    /**
     * The file's page from [fetch], decoded off the caller's thread. Nil when
     * there's no page: a kept page stays when Hermes only couldn't be asked,
     * and goes when it says the file is gone. A read already running for
     * [key] is joined, not repeated (iOS `HTMLPreviewDocuments.read`,
     * `HTMLPreviewBlock.swift:568-598`).
     */
    suspend fun read(key: String, fetch: suspend () -> PreviewRead): String? {
        val selection = synchronized(lock) {
            val kept = pages[key]
            if (kept != null && isFresh(kept)) {
                // Shown again: this page is the last to go.
                pages.remove(key)
                pages[key] = kept
                return kept.html
            }
            if (failedAt[key]?.let { now() - it < freshFor } == true) return null
            val running = inFlight[key]
            if (running != null) {
                false to running
            } else {
                true to CompletableDeferred<String?>().also { inFlight[key] = it }
            }
        }
        val leader = selection.first
        val mine = selection.second
        if (!leader) return mine.await()
        try {
            val html = when (val answer = fetch()) {
                is PreviewRead.DataUrl -> {
                    val decoded = HtmlPreviewDocument.decodedDocument(answer.dataUrl)
                    if (decoded != null) {
                        keep(decoded, key)
                    } else {
                        // A file that reads but is no page is dropped, as the
                        // file card's is (issue 2003).
                        synchronized(lock) {
                            dropLocked(key)
                            failedAt[key] = now()
                        }
                    }
                    decoded
                }
                PreviewRead.Gone -> {
                    // The file is gone: a page kept from before goes with it,
                    // so no row shows the dead file again (issue 2003).
                    synchronized(lock) {
                        dropLocked(key)
                        failedAt[key] = now()
                    }
                    null
                }
                PreviewRead.Failed -> {
                    // A blip isn't a deleted file: a page read before it stays.
                    synchronized(lock) { failedAt[key] = now() }
                    null
                }
            }
            mine.complete(html)
            return html
        } catch (e: CancellationException) {
            mine.complete(null)
            throw e
        } catch (t: Throwable) {
            mine.complete(null)
            throw t
        } finally {
            synchronized(lock) { inFlight.remove(key, mine) }
        }
    }

    fun keep(html: String, key: String) {
        synchronized(lock) {
            failedAt.remove(key)
            pages.remove(key)
            pages[key] = Kept(html = html, readAt = now())
            var bytes = pages.values.sumOf { it.html.toByteArray(Charsets.UTF_8).size }
            while (pages.size > 1 && (pages.size > capacity || bytes > byteBudget)) {
                val eldest = pages.keys.first()
                bytes -= pages.remove(eldest)?.html?.toByteArray(Charsets.UTF_8)?.size ?: 0
            }
        }
    }

    fun drop(key: String) {
        synchronized(lock) { dropLocked(key) }
    }

    private fun dropLocked(key: String) {
        pages.remove(key)
    }

    fun clear() {
        synchronized(lock) {
            pages.clear()
            failedAt.clear()
            inFlight.clear()
        }
    }

    companion object {
        /** A kept page this young is shown without asking the host again. */
        const val freshFor: Long = 30_000

        /** The pages kept, at most, and their size together. */
        const val capacity = 8
        const val byteBudget = 16 * 1024 * 1024

        /** The app's one store, as iOS's `HTMLPreviewDocuments.shared`. */
        val shared = PreviewDocuments()
    }
}
