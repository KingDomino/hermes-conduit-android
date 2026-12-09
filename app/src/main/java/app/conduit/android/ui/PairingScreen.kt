package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.conduit.android.push.NotificationDetail
import app.conduit.android.push.PairedDevice
import app.conduit.android.push.ProfilePairing
import app.conduit.android.push.PushPairingClient
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors

/**
 * Settings > Notifications, ported from iOS `NotificationsSettingsDetail`
 * (AuxiliaryViews.swift:4436-4980): the notifications switch, "Connect a
 * Hermes profile", the devices notified, "Verify pairing", "How it works"
 * and the push relay URL.
 */
@Composable
fun PairingScreen(
    pairing: PushPairingClient,
    profile: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: PairingViewModel = viewModel(
        key = "pairing-$profile",
        factory = viewModelFactory {
            initializer { PairingViewModel(pairing, profile) }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)

    // POST_NOTIFICATIONS is asked for (API 33+) before notifications turn on.
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.enable() else vm.onPermissionDenied()
    }
    val onSwitch = { on: Boolean ->
        when {
            !on -> vm.disable()
            Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> vm.enable()
        }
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
                Text(
                    text = tr("Notifications"),
                    color = ConduitColors.TextPrimary,
                    fontSize = 24.sp,
                    lineHeight = 29.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            PairingSection(
                title = "This phone",
                icon = Icons.Outlined.Notifications,
                tint = ConduitColors.Aura,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("Notifications"),
                            color = ConduitColors.TextPrimary,
                            fontSize = 15.sp,
                            lineHeight = 19.sp,
                        )
                        Text(
                            text = when {
                                state.working -> tr("Updating")
                                state.isRegistered -> tr("Enabled")
                                else -> tr("Off")
                            },
                            color = if (state.isRegistered) ConduitColors.Success else ConduitColors.TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                        )
                    }
                    Switch(
                        checked = state.isRegistered,
                        onCheckedChange = onSwitch,
                        enabled = !state.working,
                    )
                }
                state.notificationsError?.let { message ->
                    NoteLine(text = message, icon = ConduitIcons.WarningTriangle, tint = ConduitColors.Attention)
                }
            }

            if (state.isRegistered) {
                PairingSection(
                    title = tr("Show in notifications"),
                    icon = Icons.Outlined.Notifications,
                    tint = ConduitColors.Aura,
                ) {
                    DetailPicker(selected = state.detail, onSelect = vm::setDetail)
                }

                PairingSection(
                    title = tr("Connect a Hermes profile"),
                    icon = Icons.Outlined.Link,
                    tint = ConduitColors.Aura,
                ) {
                    ConnectProfile(state = state, profile = profile, onPair = vm::pair, onRetry = vm::loadStatus)
                }

                PairingSection(
                    title = tr("Verify pairing"),
                    icon = Icons.Outlined.CheckCircle,
                    tint = ConduitColors.Accent,
                ) {
                    Text(
                        text = "After pairing, run these on the same Hermes profile. First confirm the local relay credential, then send a test. You should receive the test notification on this phone within a few seconds.",
                        color = ConduitColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    )
                    SetupCommand(step = 4, title = tr("Check pairing status"), command = "hermes conduit-push status")
                    SetupCommand(step = 5, title = tr("Send a test notification"), command = "hermes conduit-push test")
                }

                PairingSection(
                    title = tr("How it works"),
                    icon = Icons.Outlined.Info,
                    tint = ConduitColors.Aura,
                ) {
                    Text(
                        text = tr("The notifier receives a revocable credential for this phone. Your gateway never needs the phone’s push token, and you can turn notifications off here at any time."),
                        color = ConduitColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    )
                }
            }

            // Always shown (iOS #255): the relay has no default, and notifications
            // can't turn on without one.
            PairingSection(
                title = tr("Push relay"),
                icon = Icons.Outlined.Link,
                tint = ConduitColors.Aura,
            ) {
                RelayField(
                    state = state,
                    onChange = vm::setRelayDraft,
                    onSave = vm::saveRelay,
                )
            }
        }
    }
}

/**
 * A Settings card: a small glyph and its title over a rounded glass panel,
 * as [ProfileSettingsScreen] and the Settings home draw their sections.
 */
@Composable
private fun PairingSection(
    title: String,
    icon: ImageVector,
    tint: Color,
    content: @Composable () -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = tr(title),
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
                .border(0.5.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}

/** iOS `notificationDetailPicker`: the three levels and what the chosen one shows. */
@Composable
private fun DetailPicker(selected: NotificationDetail, onSelect: (NotificationDetail) -> Unit) {
    NotificationDetail.entries.forEach { detail ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onSelect(detail) },
        ) {
            Text(
                text = tr(detail.title),
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f),
            )
            if (detail == selected) {
                Icon(
                    ConduitIcons.Checkmark,
                    contentDescription = tr("Selected"),
                    tint = ConduitColors.Accent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
    Text(text = tr(selected.caption), color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
}

/** iOS `oneTapPairing`: the Pair button, what it did, and the devices notified. */
@Composable
private fun ConnectProfile(
    state: PairingUiState,
    profile: String,
    onPair: () -> Unit,
    onRetry: () -> Unit,
) {
    GlassButton(
        text = if (state.pairing) tr("Pairing…") else "Pair $profile with this phone",
        icon = ConduitIcons.Link,
        enabled = !state.pairDisabled,
        onClick = onPair,
    )
    if (state.pairingStatus == ProfilePairing.OtherDevice) {
        Text(
            text = "Another phone is paired. Pairing here moves its notifications to this one.",
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 17.sp,
        )
    }
    if (state.outcomeShownFor(profile)) {
        val error = state.pairingError
        if (error != null) {
            NoteLine(text = error, icon = ConduitIcons.WarningTriangle, tint = ConduitColors.Attention)
        } else {
            NoteLine(
                text = "Paired. Notifications and calls from $profile now come to this phone.",
                icon = ConduitIcons.CheckCircle,
                tint = ConduitColors.Success,
            )
        }
    }
    DevicesNotified(state = state, onRetry = onRetry)
}

/** The devices a profile's notifications go to, from `status().devices`; read-only. */
@Composable
private fun DevicesNotified(state: PairingUiState, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.statusError?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    ConduitIcons.WarningTriangle,
                    contentDescription = null,
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tr(message),
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tr("Try Again"),
                    color = ConduitColors.Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !state.readingStatus) { onRetry() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (state.devices.isNotEmpty()) {
            Text(
                text = tr("Devices notified"),
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            state.devices.forEach { device -> PairedDeviceRow(device) }
        }
    }
}

@Composable
private fun PairedDeviceRow(device: PairedDevice) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.width(22.dp)) {
            Icon(
                if (device.isMain) ConduitIcons.Phone else Icons.Outlined.Notifications,
                contentDescription = null,
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = device.name ?: "Unnamed device",
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                lineHeight = 18.sp,
            )
            if (device.isMain) {
                Text(text = tr("Calls ring here"), color = ConduitColors.TextSecondary, fontSize = 12.sp, lineHeight = 15.sp)
            }
            if (device.relayRejected) {
                // The relay refused its last push: it gets nothing until paired again.
                Text(
                    text = tr("The relay no longer knows this device. Pair it again."),
                    color = ConduitColors.Attention,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                )
            }
        }
    }
}

/** iOS's Push relay card: a draft URL, saved on Done or Save relay. */
@Composable
private fun RelayField(state: PairingUiState, onChange: (String) -> Unit, onSave: () -> Unit) {
    OutlinedTextField(
        value = state.relayDraft,
        onValueChange = onChange,
        enabled = !state.working,
        singleLine = true,
        placeholder = { Text("https://push.example.com", fontFamily = FontFamily.Monospace) },
        label = { Text(tr("Push relay URL")) },
        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSave() }),
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.relayDraftInvalid) {
        NoteLine(
            text = tr("Enter a full HTTPS relay URL, like https://push.example.com."),
            icon = ConduitIcons.WarningTriangle,
            tint = ConduitColors.Attention,
        )
    }
    if (state.relayUrl.isBlank()) {
        Text(
            text = "No relay is set. Enter your push relay's URL to turn on notifications.",
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 17.sp,
        )
    }
    if (state.relayDraftUnsaved) {
        GlassButton(text = tr("Save relay"), icon = ConduitIcons.Checkmark, enabled = !state.working, onClick = onSave)
    }
}

/**
 * iOS `NotificationSetupCommand`: a numbered step and its command in a card
 * that copies the whole command when tapped.
 */
@Composable
private fun SetupCommand(step: Int, title: String, command: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(command) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(ConduitColors.UserBubble, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "$step",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = tr(title),
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        // Copying is the card's whole purpose: the card is the tap target,
        // not just the command text inside it.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ConduitColors.Accent.copy(alpha = 0.08f))
                .clickable {
                    clipboard.setText(AnnotatedString(command))
                    copied = true
                }
                .padding(12.dp),
        ) {
            Text(
                text = command,
                color = ConduitColors.TextPrimary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                if (copied) ConduitIcons.Checkmark else ConduitIcons.Copy,
                contentDescription = if (copied) "Copied $title command" else trf("Copy %s command", title),
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

/** iOS `conduitGlassControl`: a full-width glass button with an accent wash. */
@Composable
private fun GlassButton(text: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ConduitColors.Accent.copy(alpha = if (enabled) 0.16f else 0.07f))
            .border(0.5.dp, ConduitColors.overlay(0.10f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) ConduitColors.Accent else ConduitColors.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = if (enabled) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** One line with a glyph, as iOS's footnote `Label`s draw a note or an error. */
@Composable
private fun NoteLine(text: String, icon: ImageVector, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            color = tint,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            modifier = Modifier.weight(1f),
        )
    }
}
