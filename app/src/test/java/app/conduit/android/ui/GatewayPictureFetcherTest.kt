package app.conduit.android.ui

import coil3.toUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which pictures the loader reads through the dashboard: a stored prompt
 * names a gateway picture by a path (`@image:/home/…/upload_x.jpg`), while a
 * staged picture, a link and a `data:` URL are read by the loader's own
 * fetchers.
 */
class GatewayPictureFetcherTest {

    @Test
    fun `a scheme-less absolute path is a gateway picture`() {
        assertEquals(
            "/home/redna/.hermes/images/upload one.jpg",
            gatewayPicturePath("/home/redna/.hermes/images/upload one.jpg".toUri()),
        )
    }

    @Test
    fun `a staged picture, a link and a data URL are not`() {
        assertNull(gatewayPicturePath("file:///data/user/0/cache/attachments/a.jpg".toUri()))
        assertNull(gatewayPicturePath("https://example.com/a.png".toUri()))
        assertNull(gatewayPicturePath("data:image/png;base64,iVBORw0KGgo=".toUri()))
        assertNull(gatewayPicturePath("images/a.png".toUri()))
    }
}
