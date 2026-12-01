package app.conduit.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader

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
    val assetLoader = remember {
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
                    addJavascriptInterface(HeightBridge(onHeight), "ConduitBridge")
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        return assetLoader.shouldInterceptRequest(request.url)
                    }
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url
                        val scheme = url.scheme?.lowercase()
                        if (scheme == "http" || scheme == "https") {
                            val intent = Intent(Intent.ACTION_VIEW, url)
                            ctx.startActivity(intent)
                        }
                        return true
                    }
                }
            }
        },
        update = { webView ->
            val base = "https://appassets.androidplatform.net/"
            webView.loadDataWithBaseURL(base, html, "text/html", "UTF-8", null)
        },
        modifier = modifier,
    )
}