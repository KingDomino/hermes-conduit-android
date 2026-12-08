package app.conduit.android.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.proto.MapCard
import app.conduit.android.ui.theme.ConduitColors

/**
 * A map card: Hermes' places and its route, best first
 * (`RichMapCard`, `RichCardViews.swift:105-174`).
 *
 * iOS draws a still Apple Maps picture and looks each place up on the phone.
 * Android has no map SDK here: the facts Hermes supplied are shown as they
 * came, and [OpenInMapsButton] hands the place to the phone's maps app.
 */
@Composable
fun MapCardView(card: MapCard) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(ConduitColors.Surface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        card.title?.let {
            Text(
                text = it,
                color = ConduitColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        card.places.forEach { place ->
            PlaceRow(place = place, number = if (card.places.size > 1) place.index + 1 else null)
        }
        card.places.firstOrNull()?.let { OpenInMapsButton(it) }
    }
}
