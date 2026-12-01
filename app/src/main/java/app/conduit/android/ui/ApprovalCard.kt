package app.conduit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.conduit.android.ui.theme.ConduitColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.conduit.android.proto.Approval

/** Choice emitted by the approval buttons. */
sealed interface ApprovalChoice {
    val choice: String

    data object Once : ApprovalChoice { override val choice = "once" }
    data object Session : ApprovalChoice { override val choice = "session" }
    data object Always : ApprovalChoice { override val choice = "always" }
    data object Deny : ApprovalChoice { override val choice = "deny" }

    companion object {
        /** Exactly once / session / always / deny. */
        val ALL = listOf(Once, Session, Always, Deny)
    }
}

/**
 * Pending command approval. Buttons:
 * Once / This session / Always / Deny → `"once"` / `"session"` / `"always"` / `"deny"`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApprovalCard(
    approval: Approval,
    onChoice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ConduitColors.Surface),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text(text = "Approval required", style = MaterialTheme.typography.titleSmall)
            approval.description?.takeIf { it.isNotBlank() }?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
            if (approval.command.isNotBlank()) {
                Text(
                    text = approval.command,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { onChoice("once") }) { Text("Once") }
                FilledTonalButton(onClick = { onChoice("session") }) { Text("This session") }
                FilledTonalButton(onClick = { onChoice("always") }) { Text("Always") }
                Button(onClick = { onChoice("deny") }) { Text("Deny") }
            }
        }
    }
}
