package app.conduit.android.ui.cards

import app.conduit.android.data.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.conduit.android.proto.CardPlace
import app.conduit.android.proto.PlaceCard
import app.conduit.android.proto.PlacesCard
import app.conduit.android.ui.ConduitIcons
import app.conduit.android.ui.theme.ConduitColors

/**
 * Several places, side by side, each opening its own card (`RichPlacesCarousel`,
 * `RichCardViews.swift:707-752`).
 */
@Composable
fun PlacesCardView(card: PlacesCard) {
    var opened by remember(card.id) { mutableStateOf<CardPlace?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        card.title?.let {
            Text(
                text = it,
                color = ConduitColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(card.places, key = { it.index }) { place ->
                PlaceTile(place = place, modifier = Modifier.clickable { opened = place })
            }
        }
    }
    opened?.let { place ->
        Dialog(onDismissRequest = { opened = null }) {
            Surface(
                color = ConduitColors.Background,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = place.name,
                        color = ConduitColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    PlaceCardView(PlaceCard(id = 0, title = null, live = null, place = place))
                    TextButton(
                        onClick = { opened = null },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text(tr("Done")) }
                }
            }
        }
    }
}

/** One place in the carousel (`RichPlaceTile`, `RichCardViews.swift:759-811`). */
@Composable
private fun PlaceTile(place: CardPlace, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            // Grows with larger text rather than clipping it.
            .width(250.dp)
            .heightIn(min = 250.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(ConduitColors.Surface),
    ) {
        val photo = place.photo
        if (photo != null) {
            PlacePhotoHeader(photo = photo, height = 110.dp)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(ConduitColors.TextPrimary.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ConduitIcons.Mappin,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    tint = ConduitColors.TextSecondary,
                )
            }
        }
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = place.name,
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            PlaceWhere(place, maxLines = 1)
            place.rating?.let { RatingLine(it, compact = true) }
            place.note?.let {
                Text(
                    text = it,
                    color = ConduitColors.TextSecondary,
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
