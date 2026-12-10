package app.conduit.android.ui

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader

private const val ASSETS_BASE_URL = "https://appassets.androidplatform.net/"
private const val HEIGHT_BRIDGE_NAME = "ConduitBridge"

/**
 * Height-only JS bridge. The only method exposed to JavaScript.
 */
class HeightBridge(private val onHeight: (Int) -> Unit) {
    @JavascriptInterface
    fun reportHeight(height: Int) {
        if (height > 0) onHeight(height)
    }
}

/**
 * Sandboxed WebView host for bundled renderers (KaTeX, Mermaid) and HTML
 * previews. Loads via WebViewAssetLoader (https://appassets.androidplatform.net/).
 * JS enabled only for bundled renderers; no file/content access; external
 * links open via ACTION_VIEW; all other navigation is blocked.
 */
@Composable
fun WebRender(
    html: String,
    modifier: Modifier = Modifier,
    javascript: Boolean = true,
    onHeight: ((Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val latestOnHeight by rememberUpdatedState(onHeight)
    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                settings.javaScriptEnabled = javascript
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.setSupportZoom(false)
                if (onHeight != null) {
                    val main = Handler(Looper.getMainLooper())
                    addJavascriptInterface(
                        HeightBridge { height -> main.post { latestOnHeight?.invoke(height) } },
                        HEIGHT_BRIDGE_NAME,
                    )
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        return assetLoader.shouldInterceptRequest(request.url)
                    }
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url
                        val scheme = url.scheme?.lowercase()
                        if (scheme == "http" || scheme == "https") {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                        }
                        return true
                    }
                }
                tag = html
                loadDataWithBaseURL(ASSETS_BASE_URL, html, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            if (webView.tag != html) {
                webView.tag = html
                webView.loadDataWithBaseURL(ASSETS_BASE_URL, html, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            webView.removeJavascriptInterface(HEIGHT_BRIDGE_NAME)
            webView.stopLoading()
            webView.destroy()
        },
        modifier = modifier,
    )
}