package app.conduit.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import app.conduit.android.data.MentionAutocomplete
import app.conduit.android.ui.theme.ConduitColors

/** The bots an `@` in the composer could complete to: name, then the `@tag` it inserts (iOS `MentionSuggestionsOverlay`). */
@Composable
fun MentionSuggestions(
    candidates: List<MentionAutocomplete.Candidate>,
    onPick: (MentionAutocomplete.Candidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ConduitColors.Surface.copy(alpha = 0.95f),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
            candidates.forEachIndexed { index, candidate ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(candidate) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        candidate.title, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "@${candidate.tag}", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (index < candidates.lastIndex) {
                    HorizontalDivider(
                        color = ConduitColors.TextSecondary.copy(alpha = 0.3f),
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                }
            }
        }
    }
}
