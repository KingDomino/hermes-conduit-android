package app.conduit.android.ui

import app.conduit.android.data.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.conduit.android.proto.SlashCommand
import app.conduit.android.ui.theme.ConduitColors

/**
 * Which slash commands the composer's list offers. Copied from the iOS
 * composer (`ComposerBar.swift:296-347`): a `/` first (leading whitespace
 * aside), then the command prefix, or a command's argument word.
 */
object SlashSuggest {

    /** Whether a draft reads as a slash command: a `/` first, leading whitespace aside. */
    fun readsAsSlashCommand(text: String): Boolean = text.trimStart().startsWith("/")

    /** The command name being typed, or null once the cursor moved past it. */
    fun slashPrefix(text: String): String? {
        if (!readsAsSlashCommand(text)) return null
        val trimmed = text.trimStart()
        val prefix = trimmed.drop(1)
        if (prefix.any { it.isWhitespace() }) return null
        return prefix.lowercase()
    }

    /** `/fast ul` -> ("fast", "ul"): the command typed and its first argument word so far. */
    fun slashArgumentQuery(text: String): Pair<String, String>? {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("/") || trimmed.contains('\n')) return null
        val body = trimmed.dropWhile { it == '/' }
        val space = body.indexOf(' ')
        if (space < 0) return null
        val command = body.substring(0, space)
        val partial = body.substring(space).trimStart(' ')
        if (command.isEmpty() || partial.contains(' ')) return null
        return command.lowercase() to partial.lowercase()
    }

    /** Hermes' subcommands for the command being typed, as `command sub` rows. */
    fun argumentSuggestions(
        text: String,
        commands: List<SlashCommand>,
        subcommands: Map<String, List<String>>,
    ): List<SlashCommand> {
        val (query, partial) = slashArgumentQuery(text) ?: return emptyList()
        val command = commands.firstOrNull { it.name == query || query in it.aliases } ?: return emptyList()
        val subs = subcommands[command.name] ?: return emptyList()
        return subs
            .filter { it.lowercase().startsWith(partial) && it.lowercase() != partial }
            .map { SlashCommand(name = "${query} $it", description = "") }
    }

    /** The rows for `text`: command names for a prefix, a command's words after a space. */
    fun suggestions(
        text: String,
        commands: List<SlashCommand>,
        subcommands: Map<String, List<String>>,
    ): List<SlashCommand> {
        val prefix = slashPrefix(text)
        if (prefix == null) return argumentSuggestions(text, commands, subcommands)
        if (prefix.isEmpty()) return commands
        return commands.filter { command ->
            command.name.lowercase().startsWith(prefix) ||
                command.aliases.any { it.lowercase().startsWith(prefix) }
        }
    }
}

/**
 * The list over the composer, copied from iOS `SlashSuggestionsOverlay`
 * (`ComposerBar.swift:3615`): command name, its description, its category
 * badge; up to 280 dp tall.
 */
@Composable
fun SlashSuggestions(
    commands: List<SlashCommand>,
    onPick: (SlashCommand) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ConduitColors.Surface.copy(alpha = 0.95f),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Column(modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
            commands.forEachIndexed { index, command ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(command) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Command name: "/" quiet, the name in monospace semibold.
                    Row(modifier = Modifier.width(120.dp)) {
                        Text("/", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = command.name,
                            color = ConduitColors.TextPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (command.description.isNotEmpty()) {
                        Text(
                            text = tr(command.description),
                            color = ConduitColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    command.category?.takeIf { it.isNotEmpty() }?.let { category ->
                        Surface(shape = CircleShape, color = ConduitColors.Accent.copy(alpha = 0.12f)) {
                            Text(
                                text = tr(category),
                                color = ConduitColors.Accent,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (index < commands.lastIndex) {
                    HorizontalDivider(
                        color = ConduitColors.TextSecondary.copy(alpha = 0.3f),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 0.dp),
                    )
                }
            }
        }
    }
}
