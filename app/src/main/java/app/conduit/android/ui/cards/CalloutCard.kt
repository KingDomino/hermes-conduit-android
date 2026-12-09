package app.conduit.android.ui.cards

import app.conduit.android.data.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.proto.CalloutCard
import app.conduit.android.proto.CardCalloutTone
import app.conduit.android.ui.ConduitIcons
import app.conduit.android.ui.theme.ConduitColors

/**
 * A short tip, note or warning to stand out (`RichCalloutCard`,
 * `RichBoardCardViews.swift:543-595`).
 */
@Composable
fun CalloutCardView(card: CalloutCard) {
    val callout = card.callout
    val tint = toneColor(callout.tone)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(tint.copy(alpha = 0.10f))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = toneIcon(callout.tone),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = tint,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = card.title ?: toneName(callout.tone),
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = callout.text,
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            card.source?.let { CardSourceLine(it) }
        }
    }
}

private fun toneIcon(tone: CardCalloutTone): ImageVector = when (tone) {
    CardCalloutTone.Tip -> ConduitIcons.Lightbulb
    CardCalloutTone.Note -> ConduitIcons.InfoCircle
    CardCalloutTone.Warning -> ConduitIcons.WarningTriangle
}

private fun toneColor(tone: CardCalloutTone): Color = when (tone) {
    CardCalloutTone.Tip -> ConduitColors.Success
    CardCalloutTone.Note -> ConduitColors.Accent
    CardCalloutTone.Warning -> ConduitColors.Attention
}

private fun toneName(tone: CardCalloutTone): String = when (tone) {
    CardCalloutTone.Tip -> tr("Tip")
    CardCalloutTone.Note -> tr("Note")
    CardCalloutTone.Warning -> tr("Warning")
}
