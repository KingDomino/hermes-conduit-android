package app.conduit.android.ui

import app.conduit.android.data.tr
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.voice.DictationCustomWords

/**
 * Voice settings for the composer's dictate button (iOS
 * `DictationSettingsSection`): which engine turns speech into text, and the
 * custom words dictation should expect. This port has one engine, the phone's
 * own speech recognizer; iOS' Apple-new-model and Hermes engines, and the
 * separate voice message engine, are not ported yet. Strings are iOS'.
 * Not built or run (see the PR).
 */
@Composable
fun DictationSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var words by remember { mutableStateOf(DictationCustomWords.load(context)) }
    var draft by remember { mutableStateOf("") }
    // The word Edit put in the field; saving replaces it in place.
    var editingWord by remember { mutableStateOf<String?>(null) }

    fun save(updated: List<String>) {
        DictationCustomWords.save(context, updated)
        words = DictationCustomWords.load(context)
    }

    fun add() {
        val word = DictationCustomWords.canonicalized(draft)
        if (word.isEmpty()) return
        val editing = editingWord
        if (editing != null) {
            val index = words.indexOf(editing)
            if (index >= 0) save(words.toMutableList().also { it[index] = word })
        } else {
            if (words.size >= DictationCustomWords.MAXIMUM_COUNT) return
            save(words + word)
        }
        draft = ""
        editingWord = null
    }

    ConduitBackdrop {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(
                        ConduitIcons.ChevronBack,
                        contentDescription = tr("Back"),
                        tint = ConduitColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(tr("Voice"), color = ConduitColors.TextPrimary, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
            }

            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, tint = ConduitColors.Accent, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Dictation"), color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.size(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
                        .border(0.5.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row {
                        Text(tr("Engine"), color = ConduitColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("Android", color = ConduitColors.TextPrimary, fontSize = 15.sp)
                    }
                    Text(
                        "Your phone's own dictation, on this phone when it has an on-device model. Words appear as you speak.",
                        color = ConduitColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                    )

                    Text(tr("Custom words"), color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        tr("Names and terms dictation should expect, written the way you want them: your company, people, products."),
                        color = ConduitColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                    )
                    words.forEach { word ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(word, color = ConduitColors.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                draft = word
                                editingWord = word
                            }) { Text(tr("Edit")) }
                            TextButton(onClick = {
                                // Deleting the word in the field ends that edit, so Add can't put it straight back.
                                if (editingWord == word) {
                                    editingWord = null
                                    draft = ""
                                }
                                save(words.filter { it != word })
                            }) { Text(tr("Delete"), color = ConduitColors.Attention) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(ConduitColors.overlay(0.06f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            if (draft.isEmpty()) {
                                Text(tr("Add a word or name"), color = ConduitColors.TextSecondary, fontSize = 15.sp)
                            }
                            BasicTextField(
                                value = draft,
                                // Longer entries are cut, so the field shows what is kept.
                                onValueChange = { draft = it.take(DictationCustomWords.MAXIMUM_LENGTH) },
                                singleLine = true,
                                textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp),
                                cursorBrush = SolidColor(ConduitColors.Accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Button(
                            onClick = ::add,
                            enabled = DictationCustomWords.canonicalized(draft).isNotEmpty() &&
                                (editingWord != null || words.size < DictationCustomWords.MAXIMUM_COUNT),
                        ) { Text(if (editingWord == null) tr("Add") else tr("Save")) }
                    }
                }
            }
        }
    }
}
