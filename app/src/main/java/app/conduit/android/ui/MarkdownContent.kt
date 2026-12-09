package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.ChatDeviceSettings
import app.conduit.android.ui.render.HtmlSegment
import app.conduit.android.ui.render.MarkdownSegment
import app.conduit.android.ui.render.MathSegment
import app.conduit.android.ui.render.MermaidSegment
import app.conduit.android.ui.render.PreviewSegment
import app.conduit.android.ui.render.TextSegment
import app.conduit.android.ui.render.splitMarkdown
import app.conduit.android.data.ReplyPictures
import app.conduit.android.ui.theme.ConduitColors
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import coil3.compose.AsyncImage
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode

/** The body's size and leading at the default text size; Settings › Chat scales both. */
private val MESSAGE_TEXT_SIZE = 17.sp
private val MESSAGE_LINE_HEIGHT = 22.sp
private val CODE_TEXT_SIZE = 13.sp

@Composable
fun MarkdownContent(
    content: String,
    modifier: Modifier = Modifier,
    textColor: Color = ConduitColors.TextPrimary,
    usesAccentSurface: Boolean = false,
    /** Reads a `::preview` page's host file; null draws its file card. */
    readPreview: (suspend (String) -> String?)? = null,
    /** False while the streaming reply may still be writing the line. */
    isComplete: Boolean = true,
    /** Signs the dashboard's own pictures; the platform loader when null. */
    imageLoader: coil3.ImageLoader? = null,
    /** Resolves a picture a reply names against the dashboard. */
    resolvePicture: ((String) -> String?)? = null,
    /** A tap on a reply's picture opens the full-screen viewer. */
    onOpenPicture: ((String) -> Unit)? = null,
) {
    val segments = remember(content) { splitMarkdown(content) }
    Column(modifier = modifier.fillMaxWidth()) {
        segments.forEach { seg ->
            RenderSegment(
                seg,
                textColor = textColor,
                usesAccentSurface = usesAccentSurface,
                readPreview = readPreview,
                isComplete = isComplete,
                imageLoader = imageLoader,
                resolvePicture = resolvePicture,
                onOpenPicture = onOpenPicture,
            )
        }
    }
}

@Composable
private fun RenderSegment(
    seg: MarkdownSegment,
    textColor: Color,
    usesAccentSurface: Boolean,
    readPreview: (suspend (String) -> String?)?,
    isComplete: Boolean,
    imageLoader: coil3.ImageLoader?,
    resolvePicture: ((String) -> String?)?,
    onOpenPicture: ((String) -> Unit)?,
) {
    // Settings › Chat's text size and font, read here so a message redraws
    // the moment either moves (a CompositionLocal would need ChatScreen).
    val device by ChatDeviceSettings.values.collectAsStateWithLifecycle()
    val scale = device.textSize.scale
    val bodyFamily = device.fontStyle.fontFamily()
    val bodyWeight = device.fontStyle.bodyFontWeight()
    when (seg) {
        is TextSegment -> Markdown(
            content = seg.text,
            modifier = Modifier.fillMaxWidth(),
            colors = markdownColor(
                text = textColor,
                codeBackground = if (usesAccentSurface) Color.Black.copy(alpha = 0.24f) else ConduitColors.SurfaceVariant,
                // iOS draws inline code as the body's monospace only: no box,
                // no fill (SelectableTextView.swift:795).
                inlineCodeBackground = Color.Transparent,
                dividerColor = if (usesAccentSurface) Color.White.copy(alpha = 0.2f) else ConduitColors.TextTertiary,
                tableBackground = if (usesAccentSurface) Color.Black.copy(alpha = 0.18f) else ConduitColors.SurfaceVariant,
            ),
            typography = markdownTypography(
                text = TextStyle(
                    color = textColor,
                    fontFamily = bodyFamily,
                    fontWeight = bodyWeight,
                    fontSize = MESSAGE_TEXT_SIZE * scale,
                    lineHeight = MESSAGE_LINE_HEIGHT * scale,
                ),
                paragraph = TextStyle(
                    color = textColor,
                    fontFamily = bodyFamily,
                    fontWeight = bodyWeight,
                    fontSize = MESSAGE_TEXT_SIZE * scale,
                    lineHeight = MESSAGE_LINE_HEIGHT * scale,
                ),
                inlineCode = TextStyle(
                    color = textColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = MESSAGE_TEXT_SIZE * scale,
                ),
                code = TextStyle(
                    color = textColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = CODE_TEXT_SIZE * scale,
                ),
            ),
            components = markdownComponents(
                codeFence = { model -> ConduitCodeBlock(model) },
                codeBlock = { model -> ConduitCodeBlock(model) },
                image = { model -> ReplyPictureImage(model, imageLoader, resolvePicture, onOpenPicture) },
            ),
        )
        is MathSegment -> {
            val density = LocalDensity.current
            var heightDp by remember(seg) { mutableStateOf(120.dp) }
            WebRender(
                html = katexHtml(seg.latex, seg.display),
                modifier = Modifier.fillMaxWidth().height(heightDp).heightIn(max = 900.dp),
                javascript = true,
                onHeight = { px ->
                    heightDp = with(density) { px.toDp() }
                    if (heightDp < 60.dp) heightDp = 60.dp
                    if (heightDp > 900.dp) heightDp = 900.dp
                },
            )
        }
        is MermaidSegment -> {
            val density = LocalDensity.current
            var heightDp by remember(seg) { mutableStateOf(200.dp) }
            WebRender(
                html = mermaidHtml(seg.code),
                modifier = Modifier.fillMaxWidth().height(heightDp).heightIn(max = 900.dp),
                javascript = true,
                onHeight = { px ->
                    heightDp = with(density) { px.toDp() }
                    if (heightDp < 60.dp) heightDp = 60.dp
                    if (heightDp > 900.dp) heightDp = 900.dp
                },
            )
        }
        is HtmlSegment -> {
            val density = LocalDensity.current
            var heightDp by remember(seg) { mutableStateOf(280.dp) }
            WebRender(
                html = wrapHtml(seg.html),
                modifier = Modifier.fillMaxWidth().height(heightDp).heightIn(max = 900.dp),
                javascript = true,
                onHeight = { px ->
                    heightDp = with(density) { px.toDp() }
                    if (heightDp < 60.dp) heightDp = 60.dp
                    if (heightDp > 900.dp) heightDp = 900.dp
                },
            )
        }
        is PreviewSegment -> {
            val written = seg.html
            if (written != null) {
                // HTML the reply wrote itself (ReplyHTML), drawn in place.
                val density = LocalDensity.current
                var heightDp by remember(seg) { mutableStateOf(280.dp) }
                WebRender(
                    html = wrapHtml(written),
                    modifier = Modifier.fillMaxWidth().height(heightDp).heightIn(max = 900.dp),
                    javascript = true,
                    onHeight = { px ->
                        heightDp = with(density) { px.toDp() }
                        if (heightDp < 60.dp) heightDp = 60.dp
                        if (heightDp > 900.dp) heightDp = 900.dp
                    },
                )
            } else {
                // `::preview{file="…"}`: the host file read and drawn, or its
                // file card (iOS HTMLPreviewBlock, HTMLPreviewBlock.swift:126-152).
                HTMLPreviewBlock(
                    path = seg.path.orEmpty(),
                    read = readPreview,
                    isComplete = isComplete,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun katexHtml(latex: String, display: Boolean): String {
    val escaped = latex.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    val displayStr = if (display) "true" else "false"
    return """
        <!DOCTYPE html><html><head>
        <meta charset="utf-8">
        <link rel="stylesheet" href="/assets/katex/katex.min.css">
        <script src="/assets/katex/katex.min.js"></script>
        </head><body style="margin:0;padding:8px;">
        <div id="m"></div>
        <script>
        try { katex.render("$escaped", document.getElementById('m'), {displayMode:$displayStr,throwOnError:false}); } catch(e){}
        setTimeout(function(){ if(window.ConduitBridge) window.ConduitBridge.reportHeight(document.body.scrollHeight); }, 100);
        </script>
        </body></html>
    """.trimIndent()
}

private fun mermaidHtml(code: String): String {
    val escaped = code.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return """
        <!DOCTYPE html><html><head>
        <meta charset="utf-8">
        <script src="/assets/mermaid/mermaid.min.js"></script>
        </head><body style="margin:0;padding:8px;">
        <div class="mermaid">$escaped</div>
        <script>
        try { mermaid.initialize({startOnLoad:true}); mermaid.run(); } catch(e){}
        setTimeout(function(){ if(window.ConduitBridge) window.ConduitBridge.reportHeight(document.body.scrollHeight); }, 500);
        </script>
        </body></html>
    """.trimIndent()
}

private fun wrapHtml(html: String): String {
    val bridge = "<script>window.hermes={maxLength:500,send:function(){return Promise.resolve({ok:false,error:'undelivered'})}};setTimeout(function(){if(window.ConduitBridge)window.ConduitBridge.reportHeight(document.body.scrollHeight);},250);</script>"
    return if (html.contains("<html", ignoreCase = true)) {
        if (html.contains("</body", ignoreCase = true)) {
            html.replace("</body>", "$bridge</body>", ignoreCase = true)
        } else {
            html + bridge
        }
    } else {
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>$html$bridge</body></html>"
    }
}

/**
 * A picture a reply names (`![alt](url)`), drawn where its line puts it and
 * opened full screen on a tap. A path on the dashboard loads with the signed
 * client; anything else with the platform one. Port of iOS' Markdown image
 * drawing through `BoundedRemoteImage` (`BoundedRemoteImage.swift:1-30`).
 */
@Composable
private fun ReplyPictureImage(
    model: MarkdownComponentModel,
    imageLoader: coil3.ImageLoader?,
    resolvePicture: ((String) -> String?)?,
    onOpenPicture: ((String) -> Unit)?,
) {
    val raw = remember(model.content, model.node) { imageDestination(model) }
    val url = remember(raw, resolvePicture) { raw?.let { resolvePicture?.invoke(it) ?: it } }
    if (url == null) {
        // A data URL past the bounds is never drawn as its base64 wall.
        if (raw != null && raw.startsWith("data:", ignoreCase = true)) return
        Text(model.content, color = ConduitColors.TextSecondary)
        return
    }
    Box(
        modifier = Modifier
            .padding(vertical = 4.dp)
            .widthIn(max = 300.dp)
            .heightIn(max = 320.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = onOpenPicture != null) { onOpenPicture?.invoke(url) },
    ) {
        if (imageLoader != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                imageLoader = imageLoader,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** A picture's destination: from its Markdown, else from the image node itself. */
private fun imageDestination(model: MarkdownComponentModel): String? {
    ReplyPictures.urls(model.content).firstOrNull()?.let { return it }
    val destination = findMarkdownNode(model.node, MarkdownElementTypes.LINK_DESTINATION) ?: return null
    val raw = model.content.substring(destination.startOffset, destination.endOffset).trim()
    return raw.removeSurrounding("<", ">").takeIf { it.isNotEmpty() }
}

private fun findMarkdownNode(node: ASTNode, type: org.intellij.markdown.IElementType): ASTNode? {
    if (node.type == type) return node
    for (child in node.children) {
        findMarkdownNode(child, type)?.let { return it }
    }
    return null
}

@Composable
private fun ConduitCodeBlock(model: MarkdownComponentModel) {
    val code = remember(model.node, model.content) { extractCode(model) }
    val device by ChatDeviceSettings.values.collectAsStateWithLifecycle()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp)) {
            Text(
                text = code,
                fontFamily = FontFamily.Monospace,
                fontSize = CODE_TEXT_SIZE * device.textSize.scale,
                softWrap = false,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun extractCode(model: MarkdownComponentModel): String {
    val content = model.content
    val node = model.node
    return when (node.type) {
        MarkdownElementTypes.CODE_FENCE -> extractFenced(node, content)
        else -> extractIndented(node, content)
    }
}

private fun extractFenced(node: ASTNode, content: CharSequence): String {
    val sb = StringBuilder()
    var pendingEol = false
    for (child in node.children) {
        when (child.type) {
            MarkdownTokenTypes.CODE_FENCE_CONTENT -> {
                if (pendingEol) { sb.append('\n'); pendingEol = false }
                sb.append(content.subSequence(child.startOffset, child.endOffset))
            }
            MarkdownTokenTypes.EOL -> pendingEol = sb.isNotEmpty()
            else -> {}
        }
    }
    val reconstructed = sb.toString()
    val result = if (reconstructed.isNotBlank()) reconstructed else rawStripFences(node, content)
    return result.trimEnd('\n').trimEnd('\r')
}

private fun rawStripFences(node: ASTNode, content: CharSequence): String {
    val raw = content.subSequence(node.startOffset, node.endOffset).toString()
    val lines = raw.split('\n')
    if (lines.size < 2) return raw
    val body = lines.subList(1, lines.size - if (isFence(lines.last())) 1 else 0)
    return body.joinToString("\n").trimEnd('\n').trimEnd('\r')
}

private fun isFence(line: String): Boolean {
    val t = line.trim()
    return t.startsWith("```") || t.startsWith("~~~")
}

private fun extractIndented(node: ASTNode, content: CharSequence): String {
    val raw = content.subSequence(node.startOffset, node.endOffset).toString()
    return raw.split('\n').joinToString("\n") { line -> line.removePrefix("    ").trimEnd('\r') }.trimEnd('\n')
}