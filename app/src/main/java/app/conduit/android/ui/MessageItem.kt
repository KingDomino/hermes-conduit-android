package app.conduit.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.proto.ToolStep

/** One transcript row. */
@Composable
fun MessageItem(message: ChatMessage, modifier: Modifier = Modifier) {
    when (message.role) {
        Role.User -> UserBubble(message.text, modifier)
        Role.Assistant -> AssistantMessage(message, modifier)
        Role.System -> SystemMessage(message.text, modifier)
    }
}

/** User bubble: right-aligned, tonal. */
@Composable
private fun UserBubble(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.widthIn(max = 320.dp).padding(vertical = 4.dp),
        ) {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/** Assistant text full-width Markdown + collapsed reasoning + tool steps. */
@Composable
private fun AssistantMessage(message: ChatMessage, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        message.reasoning?.takeIf { it.isNotBlank() }?.let { CollapsibleRow(label = "Thinking", body = it, monospace = false) }
        message.tools.forEach { tool -> ToolStepRow(tool) }
        if (message.text.isNotEmpty()) {
            MarkdownContent(content = message.text, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SystemMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

/** Tool step: collapsed "🔧 <tool name>" row; expands on tap. */
@Composable
private fun ToolStepRow(tool: ToolStep) {
    val label = "🔧 " + tool.name.ifEmpty { "tool" } + if (!tool.done) " …" else ""
    CollapsibleRow(
        label = label,
        body = buildString {
            tool.input?.takeIf { it.isNotBlank() }?.let { append("in: "); append(it); append('\n') }
            tool.output?.takeIf { it.isNotBlank() }?.let { append("out: "); append(it) }
        }.trim(),
        monospace = true,
    )
}

/** Collapsed row that expands on tap. */
@Composable
private fun CollapsibleRow(label: String, body: String, monospace: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Text(text = if (expanded) "▾" else "▸", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(visible = expanded) {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                Text(
                    text = body.ifEmpty { "…" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (monospace) FontFamily.Monospace else null,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
    }
}
