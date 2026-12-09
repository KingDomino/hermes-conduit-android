package app.conduit.android.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import app.conduit.android.proto.BotProfile
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.ui.theme.botFaceShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bot pictures outside Bots Home: the profile picker, New Group Chat's bot
 * picker, a group chat's rows and header, and the chat's top bar read each
 * bot's picture the same way Bots Home does (`profiles.get_asset` through
 * [ConduitConnection.botAvatar]; `BotsViewModel.fetchPicture`), keep it while
 * the screen is composed, and draw it over [BotFace]'s starter face / initials.
 */
@Stable
class BotPictureCache internal constructor(private val read: suspend (String) -> ByteArray?) {
    /** Pictures by profile name; one with no picture, or not read yet, has no entry. */
    var pictures by mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
        private set
    private val asked = mutableSetOf<String>()
    private val reading = mutableSetOf<String>()

    /** Reads [name]'s picture once; a host without the asset route leaves the face's fallback showing. */
    suspend fun load(name: String) {
        if (name.isBlank() || name in asked || name in reading) return
        reading += name
        try {
            val bitmap = read(name)?.let { bytes ->
                withContext(Dispatchers.IO) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }
            if (bitmap != null) {
                pictures = pictures + (name to bitmap)
                asked += name
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Read again the next time this screen is composed.
        } finally {
            reading -= name
        }
    }
}

/** A [BotPictureCache] over [read], kept while this screen is composed. */
@Composable
internal fun rememberBotPictures(read: suspend (String) -> ByteArray?): BotPictureCache {
    val latest = rememberUpdatedState(read)
    return remember { BotPictureCache { name -> latest.value(name) } }
}

/** A roster bot's face where the roster is known: its picture when read, else [BotFace]'s starter face or initials. */
@Composable
internal fun BotPictureFace(bot: BotProfile, size: Dp, pictures: BotPictureCache) {
    // A bot with no picture is not asked for one, as Bots Home skips it (loadPictures).
    if (bot.hasAvatar) LaunchedEffect(pictures, bot.name) { pictures.load(bot.name) }
    BotFace(bot, size = size, picture = pictures.pictures[bot.name])
}

/** [name]'s face when no [BotProfile] is known (the profile picker): its picture, else [label]'s initial. */
@Composable
internal fun NamedFace(name: String, label: String, size: Dp, pictures: BotPictureCache) {
    LaunchedEffect(pictures, name) { pictures.load(name) }
    val picture = pictures.pictures[name]
    if (picture != null) {
        Image(
            bitmap = picture,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(botFaceShape()),
        )
    } else {
        InitialFace(label, size)
    }
}

/** The gold monogram the profile picker draws before a picture is known. */
@Composable
internal fun InitialFace(label: String, size: Dp) {
    Box(
        modifier = Modifier.size(size).clip(botFaceShape()).background(ConduitColors.Accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label.take(1).uppercase(),
            color = ConduitColors.Background,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}
