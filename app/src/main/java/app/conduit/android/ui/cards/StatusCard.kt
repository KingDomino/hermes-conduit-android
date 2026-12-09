package app.conduit.android.ui.cards

import app.conduit.android.data.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.proto.CardStatusPhase
import app.conduit.android.proto.StatusCard
import app.conduit.android.ui.ConduitIcons
import app.conduit.android.ui.theme.ConduitColors

/**
 * Where something in progress stands (`RichStatusCard`,
 * `RichMediaCardViews.swift:748-848`). Hermes keeps it up to date by showing
 * it again under the same live name.
 */
@Composable
fun StatusCardView(card: StatusCard) {
    val status = card.status
    val tint = phaseColor(status.phase)
    CardFrame(title = card.title, source = card.source) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = status.state,
                    color = ConduitColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                PhaseBadge(status.phase)
            }
            status.shownProgress?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                    color = tint,
                    trackColor = tint.copy(alpha = 0.20f),
                )
            }
            if (status.detail != null || status.eta != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    status.detail?.let {
                        Text(
                            text = it,
                            color = ConduitColors.TextSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    status.eta?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = ConduitIcons.Clock,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = ConduitColors.TextSecondary,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = it,
                                color = ConduitColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            if (status.milestones.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    status.milestones.forEach { milestone ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (milestone.done) ConduitIcons.CheckCircle else ConduitIcons.CircleOutline,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (milestone.done) tint else ConduitColors.TextSecondary,
                            )
                            Text(
                                text = tr(milestone.label),
                                color = if (milestone.done) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A status's phase, in the same words iOS uses (`RichPhaseBadge`, `RichMediaCardViews.swift:798-825`). */
@Composable
private fun PhaseBadge(phase: CardStatusPhase) {
    val color = phaseColor(phase)
    Text(
        text = when (phase) {
            CardStatusPhase.Waiting -> tr("Not started")
            CardStatusPhase.Active -> tr("In progress")
            CardStatusPhase.Done -> tr("Done")
            CardStatusPhase.Problem -> tr("Needs attention")
        },
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun phaseColor(phase: CardStatusPhase): Color = when (phase) {
    CardStatusPhase.Waiting -> ConduitColors.TextSecondary
    CardStatusPhase.Active -> ConduitColors.Accent
    CardStatusPhase.Done -> ConduitColors.Success
    CardStatusPhase.Problem -> ConduitColors.Attention
}
