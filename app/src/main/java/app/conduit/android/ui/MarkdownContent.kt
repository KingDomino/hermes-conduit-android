package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode

/**
 * Assistant text: full-width Markdown via `com.mikepenz.markdown.m3`.
 * Code blocks are monospace + horizontal scroll.
 */
@Composable
fun MarkdownContent(
    content: String,
    modifier: Modifier = Modifier,
) {
    Markdown(
        content = content,
        modifier = modifier.fillMaxWidth(),
        components = markdownComponents(
            codeFence = { model -> ConduitCodeBlock(model) },
            codeBlock = { model -> ConduitCodeBlock(model) },
        ),
    )
}

@Composable
private fun ConduitCodeBlock(model: MarkdownComponentModel) {
    val code = remember(model.node, model.content) { extractCode(model) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        // horizontal scroll; no soft wrap
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp)) {
            Text(
                text = code,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                softWrap = false,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Pull raw code text out of a `CODE_FENCE` / `CODE_BLOCK` node. */
internal fun extractCode(model: MarkdownComponentModel): String {
    val content = model.content
    val node = model.node
    return when (node.type) {
        MarkdownElementTypes.CODE_FENCE -> extractFenced(node, content)
        else -> extractIndented(node, content)
    }
}

private fun extractFenced(node: ASTNode, content: CharSequence): String {
    // reconstruct from children: content tokens + newlines between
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
    // Fallback to raw span if reconstruction produced nothing.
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
    // strip up-to-4 leading spaces per line
    return raw.split('\n').joinToString("\n") { line -> line.removePrefix("    ").trimEnd('\r') }.trimEnd('\n')
}
