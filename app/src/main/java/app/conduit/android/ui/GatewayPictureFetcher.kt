package app.conduit.android.ui

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okio.Buffer

/**
 * A chat picture kept on the gateway, which a stored prompt names by its
 * path (`/home/redna/.hermes/images/upload_x.jpg`, Hermes' `@image:`
 * reference). The phone can't open such a path: the picture is read through
 * the signed-in dashboard, as iOS reads one
 * (`UserImageAttachmentPreview`'s gateway branch, ChatView.swift:2620-2645 →
 * `GatewayMediaDataURLResolver.dataURL(for:)`,
 * GatewayMediaDataURLResolver.swift:206-223).
 *
 * Coil asks this factory first, and every model that isn't a scheme-less
 * absolute path falls through to the loader's other fetchers (a staged
 * `file://` picture, a reply's http(s) or `data:` picture).
 *
 * @param read a gateway path's bytes (`ChatViewModel.pictureBytes`).
 */
class GatewayPictureFetcherFactory(
    private val read: suspend (String) -> ByteArray?,
) : Fetcher.Factory<Uri> {

    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val path = gatewayPicturePath(data) ?: return null
        return GatewayPictureFetcher(path, read, options)
    }
}

/**
 * The gateway path [uri] names, or null when it names something else: a
 * staged picture (`file://`), a reply's link (http/https) or its bytes
 * (`data:`). A scheme-less absolute path is a file on the Hermes host, which
 * only the dashboard can read.
 */
internal fun gatewayPicturePath(uri: Uri): String? {
    if (uri.scheme != null) return null
    val path = uri.path ?: return null
    return path.takeIf { it.startsWith("/") }
}

private class GatewayPictureFetcher(
    private val path: String,
    private val read: suspend (String) -> ByteArray?,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val bytes = read(path) ?: return null
        if (bytes.isEmpty()) return null
        return SourceFetchResult(
            source = ImageSource(
                source = Buffer().apply { write(bytes) },
                fileSystem = options.fileSystem,
            ),
            mimeType = null,
            dataSource = DataSource.NETWORK,
        )
    }
}
