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
import app.conduit.android.proto.PlaceCard
import app.conduit.android.ui.theme.ConduitColors
import java.util.Locale

/**
 * One place, with Hermes' own note (`RichPlaceCard`,
 * `RichCardViews.swift:307-395`).
 *
 * iOS looks the place up in Apple Maps for its address, call and website.
 * Android shows the address and facts Hermes gave, and opens the phone's
 * maps app through a `geo:` intent.
 */
@Composable
fun PlaceCardView(card: PlaceCard) {
    val place = card.place
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(ConduitColors.Surface),
    ) {
        place.photo?.let { PlacePhotoHeader(photo = it, height = 160.dp) }
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            card.title?.takeIf { it != place.name }?.let {
                Text(
                    text = it.uppercase(Locale.getDefault()),
                    color = ConduitColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = place.name,
                color = ConduitColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            PlaceWhere(place)
            PlaceFacts(place)
            place.note?.let { HermesNote(it) }
            OpenInMapsButton(place)
        }
    }
}
