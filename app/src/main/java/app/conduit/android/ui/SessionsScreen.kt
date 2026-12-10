package app.conduit.android.ui

import app.conduit.android.ConduitApp
import app.conduit.android.data.BotCategoryOps
import app.conduit.android.data.BotOrderSync
import app.conduit.android.data.BotWorkFeed
import app.conduit.android.data.ChatListSections
import app.conduit.android.data.InstallationId
import app.conduit.android.data.tr
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import app.conduit.android.data.trf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.SettingsInputAntenna
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.conduit.android.data.username
import app.conduit.android.data.ProfileSettingsPage
import app.conduit.android.push.PushPairingClient
import app.conduit.android.data.SessionsFilter
import app.conduit.android.net.SocketState
import app.conduit.android.proto.SessionSummary
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Sessions list, copied from iOS V2: the profile strip and its trailing
 * capsule of controls (`V2TopBar.swift:17-117`), the search field, the day
 * sections (`V2ChatsView.swift:2491`), the row (`V2SessionRow.swift:190-300`)
 * and the four tabs with the gold voice circle (`V2Shell.swift:1314`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    viewModel: SessionsViewModel,
    connection: ConduitConnection,
    onOpenChat: (storedId: String, profile: String?) -> Unit,
    onNewChat: () -> Unit,
    onSignOut: () -> Unit,
    onProjects: () -> Unit = {},
    onPulse: () -> Unit = {},
    socketState: SocketState = SocketState.Open,
    dashboardUrl: String = "",
    pushClient: PushPairingClient? = null,
    /** A saved dashboard was opened: the app reloads on it. */
    onSwitched: () -> Unit = {},
    /** Add Dashboard: the app goes to an empty sign-in, the open dashboard stays saved. */
    onAddDashboard: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var profileSheetOpen by remember { mutableStateOf(false) }
    // The Chats list's open/closed sections are kept on this phone, as iOS
    // keeps them in UserDefaults (ChatListSections), so a relaunch opens as
    // the last one closed; a first launch closes Last 7 days and Older.
    val prefsContext = LocalContext.current.applicationContext
    val collapsedSections = remember { mutableStateOf(ChatListSections.load(prefsContext)) }
    val profileSheetState = rememberModalBottomSheetState()

    // Chat management (Plan 2, task 2.2)
    var renameTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var reorderOpen by remember { mutableStateOf(false) }
    // The Settings rows that open a config-driven page (Chat, Memory & delegation, …).
    var openSettingsPage by rememberSaveable { mutableStateOf<ProfileSettingsPage?>(null) }

    var openNotifications by rememberSaveable { mutableStateOf(false) }
    // Settings pages that are not config-driven: "help", "connection", "dashboards", "skills", "appearance", "setup", "calls".
    var openInfoPage by rememberSaveable { mutableStateOf<String?>(null) }
    var openVoice by rememberSaveable { mutableStateOf(false) }
    var biometricOn by remember { mutableStateOf(viewModel.requiresBiometric()) }
    var openGroups by rememberSaveable { mutableStateOf(false) }
    // Bots tab: New Bot / Edit Bot and Reorder Bots (their ViewModel is the Bots tab's).
    var botEditor by remember { mutableStateOf<BotEditorTarget?>(null) }
    var botReorderOpen by remember { mutableStateOf(false) }
    var screenBot by remember { mutableStateOf<app.conduit.android.proto.BotProfile?>(null) }
    var holdsBot by remember { mutableStateOf<app.conduit.android.proto.BotProfile?>(null) }
    var botNotice by remember { mutableStateOf<String?>(null) }
    val botContext = LocalContext.current
    val botsVm: BotsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        key = "bots",
        factory = viewModelFactory {
            initializer {
                val app = botContext.applicationContext as ConduitApp
                BotsViewModel(
                    connection,
                    DeviceBotOrderStore(botContext),
                    // The bots' order is shared with the host as `bots.order` (iOS synced preferences).
                    orderSync = BotOrderSync(
                        request = { method, path, body ->
                            val profile = connection.savedCredentials()?.profile ?: "default"
                            app.connection.dashboardPluginRequest(method, path, profile, emptyList(), body)
                        },
                        installationId = { InstallationId.of(botContext) },
                        deviceName = android.os.Build.MODEL.orEmpty(),
                    ),
                    orderLedger = DeviceBotOrderLedger(botContext),
                    categoryStore = DeviceBotCategoryStore(botContext),
                    categorySync = BotOrderSync(
                        request = { method, path, body ->
                            val profile = connection.savedCredentials()?.profile ?: "default"
                            app.connection.dashboardPluginRequest(method, path, profile, emptyList(), body)
                        },
                        installationId = { InstallationId.of(botContext) },
                        deviceName = android.os.Build.MODEL.orEmpty(),
                        key = BotCategoryOps.SYNC_KEY,
                    ),
                    categoryLedger = DeviceBotCategoryLedger(botContext),
                    // Each bot's workstreams feed its status pill.
                    workFeed = { bot ->
                        app.connection.dashboardPluginRequest("GET", BotWorkFeed.PATH, bot, emptyList(), null)
                    },
                )
            }
        },
    )

    fun perform(session: SessionSummary, action: SessionAction) {
        when (action) {
            SessionAction.Rename -> renameTarget = session
            SessionAction.Pin, SessionAction.Unpin -> viewModel.togglePin(session)
            SessionAction.ReorderPinned -> reorderOpen = true
            SessionAction.MarkDone -> viewModel.setDone(session, done = true)
            SessionAction.MarkNotDone -> viewModel.setDone(session, done = false)
            SessionAction.Archive -> viewModel.archive(session)
            SessionAction.Delete -> deleteTarget = session
        }
    }

    ConduitBackdrop {
        Box(modifier = Modifier.fillMaxSize()) {
            val openPage = openSettingsPage
            val editor = botEditor
            if (editor != null) {
                BotEditorScreen(
                    viewModel = botsVm,
                    connection = connection,
                    target = editor,
                    onClose = { notice ->
                        botEditor = null
                        botNotice = notice
                    },
                    onOpenChat = onOpenChat,
                )
            } else if (botReorderOpen) {
                BotReorderScreen(viewModel = botsVm, onBack = { botReorderOpen = false })
            } else if (openGroups) {
                GroupChatsScreen(connection = connection, onBack = { openGroups = false })
            } else if (openVoice) {
                VoiceSettingsScreen(onBack = { openVoice = false })
            } else if (openNotifications && pushClient != null) {
                PairingScreen(
                    pairing = pushClient,
                    profile = state.currentProfile,
                    onBack = { openNotifications = false },
                )
            } else if (openInfoPage == "help") {
                HelpPrivacyScreen(
                    profileName = profileDisplayName(state.currentProfile),
                    onDeleteSavedChats = viewModel::deleteSavedChats,
                    onBack = { openInfoPage = null },
                )
            } else if (openInfoPage == "connection") {
                ConnectionSettingsScreen(
                    server = dashboardUrl,
                    socketState = socketState,
                    onReconnect = { connection.savedCredentials()?.let { connection.resumeSaved(it) } },
                    onSignOut = { openInfoPage = null; onSignOut() },
                    onBack = { openInfoPage = null },
                    useBiometrics = if (BiometricAuth.isAvailable(botContext)) biometricOn else null,
                    onUseBiometrics = { biometricOn = it; viewModel.setRequireBiometric(it) },
                )
            } else if (openInfoPage == "calls") {
                CallsSettingsScreen(connection = connection, onBack = { openInfoPage = null })
            } else if (openInfoPage == "health") {
                HealthSettingsScreen(onBack = { openInfoPage = null })
            } else if (openInfoPage == "location") {
                LocationSettingsScreen(onBack = { openInfoPage = null })
            } else if (openInfoPage == "skills") {
                CapabilitiesScreen(connection = connection, onBack = { openInfoPage = null })
            } else if (openInfoPage == "directory") {
                BotDirectorySettingsScreen(connection = connection, onBack = { openInfoPage = null })
            } else if (openInfoPage == "appearance") {
                AppearanceSettingsScreen(onBack = { openInfoPage = null })
            } else if (openInfoPage == "setup") {
                ConnectionSetupScreen(
                    connection = connection,
                    dashboardUrl = dashboardUrl,
                    socketState = socketState,
                    onChangeConnection = { openInfoPage = null; onSignOut() },
                    onBack = { openInfoPage = null },
                )
            } else if (openInfoPage == "dashboards") {
                val appLock = (botContext.applicationContext as app.conduit.android.ConduitApp).appLock
                val dashboardScope = rememberCoroutineScope()
                var dashboardsVersion by remember { mutableStateOf(0) }
                dashboardsVersion.let {
                    SavedDashboardsScreen(
                        dashboards = viewModel.savedDashboards(),
                        activeId = viewModel.activeDashboardId(),
                        socketState = socketState,
                        onSwitch = { entry ->
                            dashboardScope.launch {
                                // A sign-in behind biometrics asks first, as iOS does on a switch
                                // (one unlock holds for the rest of the launch).
                                val guarded = entry.credentials()
                                if (appLock.needsUnlock(guarded)) {
                                    val activity = botContext.findFragmentActivity() ?: return@launch
                                    if (!BiometricAuth.authenticate(activity, tr("Unlock Conduit"))) return@launch
                                    appLock.unlocked()
                                }
                                openInfoPage = null
                                if (viewModel.switchDashboard(entry.id)) onSwitched() else onAddDashboard()
                            }
                        },
                        onRename = { id, name -> viewModel.renameDashboard(id, name); dashboardsVersion++ },
                        onRemove = { entry ->
                            if (viewModel.removeSavedDashboard(entry.id)) {
                                openInfoPage = null
                                onSignOut()
                            } else {
                                dashboardsVersion++
                            }
                        },
                        onAdd = {
                            openInfoPage = null
                            viewModel.addDashboard()
                            onAddDashboard()
                        },
                        onBack = { openInfoPage = null },
                    )
                }
            } else if (openPage != null) {
                ProfileSettingsScreen(
                    connection = connection,
                    page = openPage,
                    onBack = { openSettingsPage = null },
                )
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    when (selectedTab) {
                        0 -> ChatsHeader(
                            profile = state.currentProfile,
                            onProfile = { profileSheetOpen = true },
                            filter = state.filter,
                            onFilter = viewModel::setFilter,
                            onNewChat = onNewChat,
                            onProjects = onProjects,
                            onPulse = onPulse,
                        )
                        3 -> SettingsHeader(
                            profile = state.currentProfile,
                            onProfile = { profileSheetOpen = true },
                        )
                        else -> SimpleHeader(title = tabTitle(selectedTab))
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (selectedTab) {
                            0 -> ChatsTab(
                                state = state,
                                searchQuery = searchQuery,
                                onSearch = { searchQuery = it },
                                collapsedSections = collapsedSections.value,
                                onToggleSection = { key ->
                                    val next = collapseToggle(collapsedSections.value, key)
                                    collapsedSections.value = next
                                    ChatListSections.save(prefsContext, next)
                                },
                                onOpenChat = onOpenChat,
                                onAction = ::perform,
                                onRefresh = viewModel::refresh,
                                onClearError = viewModel::clearError,
                            )
                            1 -> TasksScreen(connection)
                            2 -> {
                                androidx.compose.runtime.LaunchedEffect(botNotice) {
                                    botNotice?.let { botsVm.showNotice(it); botNotice = null }
                                }
                                BotsScreen(
                                    viewModel = botsVm,
                                    onOpenChat = onOpenChat,
                                    onOpenGroups = { openGroups = true },
                                    onNewBot = { botEditor = BotEditorTarget.New },
                                    onEditBot = { botEditor = BotEditorTarget.Edit(it.name) },
                                    onReorder = { botReorderOpen = true },
                                    onDirectory = { holdsBot = it },
                                    onScreen = { screenBot = it },
                                )
                                screenBot?.let { bot ->
                                    androidx.compose.ui.window.Dialog(
                                        onDismissRequest = { screenBot = null },
                                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
                                    ) {
                                        Box(Modifier.fillMaxSize().background(ConduitColors.Background)) {
                                            BotScreenScreen(connection, bot, onBack = { screenBot = null })
                                        }
                                    }
                                }
                                holdsBot?.let { bot ->
                                    BotHoldsSheet(
                                        connection = connection,
                                        profile = bot.name,
                                        botName = bot.displayLabel,
                                        onDismiss = { holdsBot = null },
                                    )
                                }
                            }
                            else -> SettingsTab(
                                state = state,
                                dashboardUrl = dashboardUrl,
                                connected = socketState == SocketState.Open,
                                onOpenProfiles = { profileSheetOpen = true },
                                onSignOut = onSignOut,
                                onOpenPage = { openSettingsPage = it },
                                onOpenNotifications = { openNotifications = true },
                                onOpenInfo = { openInfoPage = it },
                                onOpenVoice = { openVoice = true },
                                onOpenPulse = onPulse,
                            )
                        }
                        // Rows that may be out of date say they're being read
                        // again, as iOS's Chats list does (issue 2706,
                        // V2ChatsView.swift:708): not a connection banner.
                        if (selectedTab == 0) {
                            ChatListUpdatingPill(isUpdating = showsChatListUpdating(state, socketState))
                        }
                    }

                    BottomTabBar(
                        selectedTab = selectedTab,
                        onSelect = { selectedTab = it },
                        // iOS opens the voice conversation in the current chat; there is
                        // none here yet, so it opens in a new one.
                        onVoice = { VoiceLaunch.request(); onNewChat() },
                    )
                }
                ComingSoonHost()
            }
        }

        if (profileSheetOpen) {
            // The profiles' pictures: read as Bots Home reads a bot's (iOS
            // ProfilePickerSheet's `ProfileAvatarView`), with the initials fallback.
            val profilePictures = rememberBotPictures { name -> connection.botAvatar(name) }
            var profileBots by remember { mutableStateOf<Map<String, app.conduit.android.proto.BotProfile>>(emptyMap()) }
            LaunchedEffect(Unit) {
                profileBots = try {
                    connection.botRoster()?.bots.orEmpty().associateBy { it.name }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyMap()
                }
            }
            ModalBottomSheet(onDismissRequest = { profileSheetOpen = false }, sheetState = profileSheetState) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(tr("Profiles"), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    state.profiles.forEach { profile ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (profile == state.currentProfile) ConduitColors.Accent.copy(alpha = 0.15f) else ConduitColors.Surface,
                            modifier = Modifier.fillMaxWidth().clickable {
                                profileSheetOpen = false
                                viewModel.switchProfile(profile)
                            }.padding(vertical = 4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(12.dp),
                            ) {
                                val bot = profileBots[profile]
                                if (bot != null) {
                                    BotPictureFace(bot, size = 32.dp, pictures = profilePictures)
                                } else {
                                    NamedFace(profile, profileDisplayName(profile), size = 32.dp, pictures = profilePictures)
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(profileDisplayName(profile), color = ConduitColors.TextPrimary)
                                if (profile == state.currentProfile) {
                                    Spacer(Modifier.weight(1f))
                                    Text("✓", color = ConduitColors.Accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Rename (iOS RenameSheet.conversation)
    renameTarget?.let { session ->
        RenameSessionDialog(
            initialTitle = session.title,
            onDismiss = { renameTarget = null },
            onRename = { title ->
                renameTarget = null
                viewModel.rename(session, title)
            },
        )
    }

    // Delete confirmation (iOS "Delete conversation?")
    deleteTarget?.let { session ->
        DeleteSessionDialog(
            onDismiss = { deleteTarget = null },
            onDelete = {
                deleteTarget = null
                viewModel.delete(session)
            },
        )
    }

    if (reorderOpen) {
        ReorderPinnedSheet(
            pinned = state.pinnedAll,
            onMove = viewModel::movePinned,
            onDismiss = { reorderOpen = false },
        )
    }
}

private fun tabTitle(tab: Int): String = when (tab) {
    1 -> tr("Tasks")
    2 -> tr("Bots")
    else -> tr("Settings")
}

/** A header title for the tabs iOS keeps when no profile strip is needed. */
@Composable
private fun SimpleHeader(title: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(44.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(tr(title), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleLarge)
    }
}

/**
 * The Chats bar: the selected profile's glass chip, then the trailing capsule
 * with Folder, grid, Filter and New chat (iOS `V2TopBar` + `V2SessionsBarControls`,
 * V2TopBar.swift:17-117, V2ChatsView.swift:884-960).
 */
@Composable
private fun ChatsHeader(
    profile: String,
    onProfile: () -> Unit,
    filter: SessionsFilter,
    onFilter: (SessionsFilter) -> Unit,
    onNewChat: () -> Unit,
    onProjects: () -> Unit,
    onPulse: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileChip(profile = profile, onProfile = onProfile)
        Spacer(Modifier.weight(1f))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = ConduitColors.Surface.copy(alpha = 0.78f),
            border = androidx.compose.foundation.BorderStroke(1.dp, ConduitColors.overlay(0.16f)),
        ) {
            Row(modifier = Modifier.padding(horizontal = 2.dp)) {
                // iOS `V2ChatsView.trailingControls` (V2ChatsView.swift:910-921): the
                // folder button shows Projects, where it lists every project's chats.
                // Pulse is its own tab on iOS (V2TabLayout); here the Chats bar's capsule carries it.
                HeaderIconButton(ConduitIcons.Waveform, tr("Pulse"), onClick = onPulse)
                HeaderIconButton(ConduitIcons.Folder, tr("Browse projects"), onClick = onProjects)
                HeaderFilterButton(filter = filter, onFilter = onFilter)
                HeaderIconButton(ConduitIcons.Compose, tr("New chat"), onClick = onNewChat)
            }
        }
    }
}

internal fun profileDisplayName(profile: String): String {
    val trimmed = profile.trim()
    return if (trimmed.isEmpty() || trimmed.equals("default", true)) {
        "Hermes"
    } else {
        trimmed.replaceFirstChar { it.uppercase() }
    }
}

/** The Settings tab's bar: the profile chip alone (iOS `V2SettingsTab` → `V2TopBar()`). */
@Composable
private fun SettingsHeader(profile: String, onProfile: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileChip(profile = profile, onProfile = onProfile)
    }
}

/** The selected profile's glass chip: 34 pt face, its name, 3/12 pt padding. */
@Composable
private fun ProfileChip(profile: String, onProfile: () -> Unit) {
    Row(
        modifier = Modifier
            .background(ConduitColors.Surface.copy(alpha = 0.78f), RoundedCornerShape(22.dp))
            .border(1.dp, ConduitColors.overlay(0.16f), RoundedCornerShape(22.dp))
            .clickable(onClick = onProfile)
            .padding(start = 3.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(ConduitColors.Surface, CircleShape)
                .border(1.5.dp, ConduitColors.Accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = profileDisplayName(profile).take(1).uppercase(),
                color = ConduitColors.Accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(7.dp))
        Text(
            text = profileDisplayName(profile),
            color = ConduitColors.TextPrimary,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeaderIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = ConduitColors.TextPrimary, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun HeaderFilterButton(filter: SessionsFilter, onFilter: (SessionsFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .size(44.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { open = true },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                ConduitIcons.Filter,
                contentDescription = tr("Filter"),
                tint = if (filter == SessionsFilter.All) ConduitColors.TextPrimary else ConduitColors.Accent,
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SessionsFilter.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(tr(option.label)) },
                    trailingIcon = {
                        if (option == filter) {
                            Icon(ConduitIcons.CheckCircle, contentDescription = null, tint = ConduitColors.Accent)
                        }
                    },
                    onClick = { open = false; onFilter(option) },
                )
            }
        }
    }
}

/** The search field and the list, as V2ChatsView draws them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatsTab(
    state: app.conduit.android.ui.SessionsUiState,
    searchQuery: String,
    onSearch: (String) -> Unit,
    collapsedSections: Set<String>,
    onToggleSection: (String) -> Unit,
    onOpenChat: (String, String?) -> Unit,
    onAction: (SessionSummary, SessionAction) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp)
                .heightIn(min = 40.dp)
                .background(ConduitColors.Surface.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
                .border(1.dp, ConduitColors.overlay(0.16f), RoundedCornerShape(20.dp))
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                ConduitIcons.Search,
                contentDescription = null,
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = searchQuery,
                onValueChange = onSearch,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 18.sp),
                decorationBox = { inner ->
                    Box {
                        if (searchQuery.isEmpty()) {
                            // The bot this profile chats with (iOS `Search <bot>`):
                            // in a bot's profile the placeholder names that bot.
                            Text(
                                text = trf("Search %s", profileDisplayName(state.currentProfile)),
                                color = ConduitColors.TextSecondary,
                                fontSize = 15.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        inner()
                    }
                },
            )
            if (searchQuery.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clickable { onSearch("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        ConduitIcons.Xmark,
                        contentDescription = tr("Clear search"),
                        tint = ConduitColors.TextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        state.error?.let { message ->
            Text(
                text = tr(message),
                color = ConduitColors.Attention,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClearError)
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            val matches: (SessionSummary) -> Boolean = { s ->
                if (searchQuery.isBlank()) true
                else (s.title.contains(searchQuery, ignoreCase = true) ||
                    (s.preview?.contains(searchQuery, ignoreCase = true) == true))
            }
            val pinnedRows = state.pinned.filter(matches)
            val recentRows = state.recent.filter(matches)
            if (pinnedRows.isEmpty() && recentRows.isEmpty()) {
                EmptyState(
                    if (state.loading) tr("Loading…")
                    else filterEmptyState(state.filter, searchQuery.isNotBlank()),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    if (pinnedRows.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = tr("Pinned"),
                                collapsed = collapsedSections.contains("pinned"),
                                count = pinnedRows.size,
                                onClick = { onToggleSection("pinned") },
                            )
                        }
                        if (!collapsedSections.contains("pinned")) {
                            items(items = pinnedRows, key = { it.id }) { session ->
                                SessionRowWithMenu(
                                    session = session,
                                    pinned = true,
                                    done = session.id in state.doneIds,
                                    onOpen = { onOpenChat(session.id, session.profile) },
                                    onAction = { onAction(session, it) },
                                )
                            }
                        }
                    }
                    if (state.filter.isProgress) {
                        items(items = recentRows, key = { it.id }) { session ->
                            SessionRowWithMenu(
                                session = session,
                                pinned = false,
                                done = session.id in state.doneIds,
                                onOpen = { onOpenChat(session.id, session.profile) },
                                onAction = { onAction(session, it) },
                            )
                        }
                    } else {
                        val grouped = groupByDay(recentRows)
                        grouped.forEach { (section, sessions) ->
                            item {
                                SectionHeader(
                                    title = section.title,
                                    collapsed = collapsedSections.contains(section.key),
                                    count = sessions.size,
                                    onClick = { onToggleSection(section.key) },
                                )
                            }
                            if (!collapsedSections.contains(section.key)) {
                                items(items = sessions, key = { it.id }) { session ->
                                    SessionRowWithMenu(
                                        session = session,
                                        pinned = false,
                                        done = session.id in state.doneIds,
                                        onOpen = { onOpenChat(session.id, session.profile) },
                                        onAction = { onAction(session, it) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A row, with its touch-and-hold menu (iOS V2SessionActions). */
@Composable
private fun SessionRowWithMenu(
    session: SessionSummary,
    pinned: Boolean,
    done: Boolean,
    onOpen: () -> Unit,
    onAction: (SessionAction) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        SessionRow(
            session = session,
            done = done,
            onClick = onOpen,
            onLongClick = { menuOpen = true },
        )
        SessionActionsMenu(
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            pinned = pinned,
            done = done,
            onAction = onAction,
        )
    }
}

/** A collapsible section header ("Today ⌄"), iOS `collapsibleHeader` (V2ChatsView.swift:2391). */
@Composable
private fun SectionHeader(title: String, collapsed: Boolean, count: Int, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
    ) {
        Text(
            text = tr(title),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            ConduitIcons.ChevronRight,
            contentDescription = null,
            tint = ConduitColors.TextSecondary,
            modifier = Modifier
                .size(11.dp)
                .rotate(if (collapsed) 0f else 90f),
        )
        Spacer(Modifier.weight(1f))
        if (collapsed) {
            Text(
                text = count.toString(),
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun collapseToggle(current: Set<String>, key: String): Set<String> =
    if (current.contains(key)) current - key else current + key

/**
 * One chat row, copied from iOS `V2SessionRow` (V2SessionRow.swift:190-300):
 * 38 pt round source icon, a semibold title with the time at the end, a
 * one-line preview, 13 pt above and below, a 0.5 pt hairline inset to the
 * title's start (66 pt).
 */
@Composable
internal fun SessionRow(
    session: SessionSummary,
    done: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    // iOS `v2RowPreview`: the listing preview, else the model (AppState.swift).
    val preview = session.preview?.takeIf { it.isNotBlank() }
        ?: session.model?.takeIf { it.isNotBlank() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(ConduitColors.TextSecondary.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ConduitIcons.Chat,
                    contentDescription = null,
                    tint = ConduitColors.TextSecondary.copy(alpha = if (done) 0.5f else 1f),
                    modifier = Modifier.size(16.dp),
                )
                // Hermes' shared read flag (plan2.md §12; iOS `V2SessionIcon`,
                // V2SessionRow.swift:125-131): a gold dot on the row's icon.
                if (session.unread == true) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(12.dp)
                            .background(ConduitColors.Accent, CircleShape),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = session.title.ifBlank { tr("Untitled chat") },
                        fontSize = 16.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ConduitColors.TextPrimary.copy(alpha = if (done) 0.5f else 1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (done) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            ConduitIcons.CheckCircle,
                            contentDescription = null,
                            tint = ConduitColors.Success,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    session.updatedAt?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = sessionTime(context, it),
                            color = ConduitColors.TextPrimary.copy(alpha = 0.45f),
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                        )
                    }
                }
                // iOS draws this line for every row (`Text(preview)` with an
                // empty string when there is none, V2SessionRow.swift:286-302),
                // so a row without a preview keeps the same height as one with.
                Spacer(Modifier.height(2.dp))
                Text(
                    text = preview.orEmpty(),
                    color = ConduitColors.TextPrimary.copy(alpha = if (done) 0.35f else 0.5f),
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .padding(start = 66.dp)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(ConduitColors.TextPrimary.copy(alpha = 0.14f)),
        )
    }
}

/** The four tabs over one glass capsule, with the gold voice circle beside them. */
@Composable
private fun BottomTabBar(selectedTab: Int, onSelect: (Int) -> Unit, onVoice: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = ConduitColors.Surface.copy(alpha = 0.78f),
            border = androidx.compose.foundation.BorderStroke(1.dp, ConduitColors.overlay(0.16f)),
            modifier = Modifier.weight(1f),
            shadowElevation = 6.dp,
        ) {
            Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TabItem(tr("Chats"), ConduitIcons.Tabs, selectedTab == 0) { onSelect(0) }
                TabItem(tr("Tasks"), ConduitIcons.Checklist, selectedTab == 1) { onSelect(1) }
                TabItem(tr("Bots"), ConduitIcons.People, selectedTab == 2) { onSelect(2) }
                TabItem(tr("Settings"), ConduitIcons.Sliders, selectedTab == 3) { onSelect(3) }
            }
        }
        Spacer(Modifier.width(10.dp))
        VoiceButton(onClick = onVoice)
    }
}

@Composable
private fun RowScope.TabItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .background(
                if (selected) ConduitColors.overlay(0.08f) else Color.Transparent,
                RoundedCornerShape(24.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) ConduitColors.Accent else ConduitColors.TextSecondary,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = tr(label),
            color = if (selected) ConduitColors.Accent else ConduitColors.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Settings home, as V2 draws it (AuxiliaryViews.swift:1137-1207, 1631-1700):
 * a search capsule, then groups of cards — a gold glyph, the name over a
 * short detail, and a chevron — 24 pt apart. The rows this app has built
 * open their page; the rest say they're coming.
 */
@Composable
private fun SettingsTab(
    state: app.conduit.android.ui.SessionsUiState,
    dashboardUrl: String,
    connected: Boolean,
    onOpenProfiles: () -> Unit,
    onSignOut: () -> Unit,
    onOpenPage: (ProfileSettingsPage) -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenInfo: (String) -> Unit = {},
    onOpenVoice: () -> Unit = {},
    onOpenPulse: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val host = remember(dashboardUrl) {
        runCatching { android.net.Uri.parse(dashboardUrl).host }.getOrNull()
            ?: dashboardUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
    }
    val connectionDetail = buildString {
        append(if (connected) tr("Connected") else tr("Not connected"))
        if (host.isNotBlank()) append(" · ").append(host)
    }
    val groups = listOf(
        SettingsGroup(
            title = tr("Talk to Hermes"),
            icon = Icons.Outlined.Chat,
            tint = ConduitColors.Accent,
            rows = listOf(
                SettingsRow(tr("Chat"), tr("Response behavior, visibility, and timezone"), Icons.Outlined.Chat) { onOpenPage(ProfileSettingsPage.CHAT) },
                SettingsRow(tr("Voice"), tr("Voice mode, who listens and speaks, Read Aloud, calls"), Icons.Outlined.Mic, onClick = onOpenVoice),
                SettingsRow(tr("Calls from Hermes"), tr("Hermes rings you, ringtones, answer automatically"), Icons.Outlined.Call) { onOpenInfo("calls") },
            ),
        ),
        SettingsGroup(
            title = tr("How Hermes works"),
            icon = ConduitIcons.Gear,
            tint = ConduitColors.Aura,
            rows = listOf(
                SettingsRow(tr("Models & providers"), tr("Default model, reasoning, and providers"), Icons.Outlined.Memory) { onOpenPage(ProfileSettingsPage.MODEL) },
                SettingsRow(tr("Edit profile"), tr("Profile-specific preferences"), Icons.Outlined.Person) { onOpenProfiles() },
                SettingsRow(tr("Memory & delegation"), tr("Memory, compression, and child agents"), Icons.Outlined.Psychology) { onOpenPage(ProfileSettingsPage.MEMORY) },
                SettingsRow(tr("Skills & tools"), tr("Skills, tools, connectors, and plugins"), Icons.Outlined.Extension) { onOpenInfo("skills") },
                SettingsRow(tr("Bot directory"), tr("Who can find what your bots hold"), Icons.Outlined.Person) { onOpenInfo("directory") },
                SettingsRow(tr("Approvals & safety"), tr("Working directory, approvals, and privacy"), Icons.Outlined.VerifiedUser) { onOpenPage(ProfileSettingsPage.WORKSPACE) },
                SettingsRow(tr("Advanced"), tr("Turn limits, terminal, and tool output"), Icons.Outlined.Build) { onOpenPage(ProfileSettingsPage.ADVANCED) },
            ),
        ),
        SettingsGroup(
            title = tr("What Hermes can see & do"),
            icon = Icons.Outlined.VerifiedUser,
            tint = ConduitColors.Aura,
            rows = listOf(
                SettingsRow(tr("Health"), tr("Share what Health Connect holds"), Icons.Outlined.FavoriteBorder) { onOpenInfo("health") },
                SettingsRow(tr("Location"), tr("Share where you are, at the detail you choose"), Icons.Outlined.LocationOn) { onOpenInfo("location") },
                SettingsRow(tr("Pulse (beta)"), tr("What Hermes would bring up on its own"), Icons.Outlined.Notifications) { onOpenPulse() },
            ),
        ),
        SettingsGroup(
            title = tr("This app"),
            icon = ConduitIcons.Sliders,
            tint = ConduitColors.Accent,
            rows = listOf(
                SettingsRow(tr("Profiles"), tr("Rename, reorder, or change profile photos"), Icons.Outlined.Group, onClick = onOpenProfiles),
                SettingsRow(tr("Appearance"), tr("Theme and interface preferences"), Icons.Outlined.Contrast) { onOpenInfo("appearance") },
                SettingsRow(tr("Notifications"), tr("Delivery status and setup"), Icons.Outlined.Notifications, onClick = onOpenNotifications),
            ),
        ),
        SettingsGroup(
            title = tr("Server & help"),
            icon = Icons.Outlined.Dns,
            tint = ConduitColors.Accent,
            rows = listOf(
                SettingsRow(
                    tr("Connection"),
                    connectionDetail,
                    Icons.Outlined.SettingsInputAntenna,
                    statusDot = if (connected) ConduitColors.Success else ConduitColors.Attention,
                ) { onOpenInfo("connection") },
                SettingsRow(tr("Saved Dashboards"), dashboardUrl.ifBlank { tr("No dashboard saved") }, Icons.Outlined.Storage) { onOpenInfo("dashboards") },
                SettingsRow(tr("Connection Setup"), tr("Test, troubleshoot, or change your connection"), Icons.Outlined.CheckCircle) { onOpenInfo("setup") },
                SettingsRow(tr("Help & privacy"), tr("App information and data handling"), Icons.Outlined.HelpOutline) { onOpenInfo("help") },
                SettingsRow(tr("Sign out"), profileDisplayName(state.currentProfile), Icons.AutoMirrored.Outlined.Logout, tint = ConduitColors.Attention, onClick = onSignOut),
            ),
        ),
    )
    val shown = if (query.isBlank()) groups else groups.mapNotNull { group ->
        val rows = group.rows.filter { it.title.contains(query, ignoreCase = true) }
        if (rows.isEmpty()) null else group.copy(rows = rows)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item {
            SettingsSearchField(query = query, onQuery = { query = it })
        }
        items(items = shown, key = { it.title }) { group ->
            SettingsGroupCard(group)
        }
    }
}

private data class SettingsRow(
    val title: String,
    val detail: String,
    val icon: ImageVector,
    val tint: Color = ConduitColors.Accent,
    val statusDot: Color? = null,
    val onClick: () -> Unit,
)

private data class SettingsGroup(
    val title: String,
    val icon: ImageVector,
    val tint: Color,
    val rows: List<SettingsRow>,
)

/** "2 pt glass": the 40 pt search capsule at the top of Settings home. */
@Composable
private fun SettingsSearchField(query: String, onQuery: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .background(ConduitColors.Surface.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
            .border(1.dp, ConduitColors.overlay(0.16f), RoundedCornerShape(20.dp))
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ConduitIcons.Search, contentDescription = null, tint = ConduitColors.TextSecondary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 18.sp),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) {
                        Text(tr("Search settings"), color = ConduitColors.TextSecondary, fontSize = 15.sp, lineHeight = 18.sp)
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clickable { onQuery("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ConduitIcons.Xmark,
                    contentDescription = tr("Clear search"),
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(group: SettingsGroup) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Icon(group.icon, contentDescription = null, tint = group.tint, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = group.title,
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
                .border(0.5.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp)),
        ) {
            group.rows.forEachIndexed { index, row ->
                SettingsRowLabel(row = row, first = index == 0)
            }
        }
    }
}

@Composable
private fun SettingsRowLabel(row: SettingsRow, first: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = row.onClick),
    ) {
        if (!first) {
            Box(
                modifier = Modifier
                    .padding(start = 56.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(ConduitColors.TextPrimary.copy(alpha = 0.14f)),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
                Icon(row.icon, contentDescription = null, tint = row.tint, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.title,
                    color = ConduitColors.TextPrimary,
                    fontSize = 16.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    row.statusDot?.let {
                        Box(Modifier.size(7.dp).background(it, CircleShape))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = row.detail,
                        color = ConduitColors.TextPrimary.copy(alpha = 0.58f),
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                ConduitIcons.ChevronRight,
                contentDescription = null,
                tint = ConduitColors.TextTertiary,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

/**
 * A day bucket of the Chats list: [key] is the stable value that picks its
 * collapse state (a day key from [ChatListSections.KEYS]), [title] is what
 * the header shows, in the app language.
 */
internal data class DaySection(val key: String, val title: String)

fun daySectionLabel(epochSeconds: Double, nowMillis: Long): String =
    daySectionTitle(daySectionKey(epochSeconds, nowMillis))

/**
 * The stable key of the bucket [epochSeconds] falls in, for the collapse
 * state. It is kept apart from the translated label so a Chinese "今天" is
 * still the "today" section, open on a first launch.
 */
fun daySectionKey(epochSeconds: Double, nowMillis: Long): String {
    val cal = Calendar.getInstance()
    cal.timeInMillis = nowMillis
    val todayStart = cal.clone() as Calendar
    todayStart.set(Calendar.HOUR_OF_DAY, 0); todayStart.set(Calendar.MINUTE, 0); todayStart.set(Calendar.SECOND, 0); todayStart.set(Calendar.MILLISECOND, 0)
    val startOfYesterday = (todayStart.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val startOfWeek = (todayStart.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -6) }
    val dateMs = (if (epochSeconds > 1e12) epochSeconds / 1000.0 else epochSeconds) * 1000.0
    return when {
        dateMs >= todayStart.timeInMillis -> "today"
        dateMs >= startOfYesterday.timeInMillis -> "yesterday"
        dateMs >= startOfWeek.timeInMillis -> "lastSevenDays"
        else -> "older"
    }
}

/** A day bucket's header text, in the app language. */
private fun daySectionTitle(key: String): String = when (key) {
    "today" -> tr("Today")
    "yesterday" -> tr("Yesterday")
    "lastSevenDays" -> tr("Last 7 days")
    else -> tr("Older")
}

private fun groupByDay(sessions: List<SessionSummary>): List<Pair<DaySection, List<SessionSummary>>> {
    val now = Calendar.getInstance()
    val order = listOf("today", "yesterday", "lastSevenDays", "older")
    val buckets = linkedMapOf<String, MutableList<SessionSummary>>()
    order.forEach { buckets[it] = mutableListOf() }
    sessions.forEach { s ->
        val epoch = s.updatedAt ?: 0.0
        val key = daySectionKey(epoch, now.timeInMillis)
        buckets.getOrPut(key) { mutableListOf() }.add(s)
    }
    return order.mapNotNull { k ->
        buckets[k]?.takeIf { it.isNotEmpty() }?.let { DaySection(k, daySectionTitle(k)) to it }
    }
}

/**
 * A row's time, as iOS `formattedSessionTimestamp` (HermesClient.swift:6467):
 * the clock time alone today, else the abbreviated day and time.
 */
private fun sessionTime(context: android.content.Context, epochSeconds: Double): String {
    val then = (if (epochSeconds > 1e12) epochSeconds else epochSeconds * 1000.0).toLong()
    val date = Date(then)
    val now = Calendar.getInstance()
    val was = Calendar.getInstance().apply { timeInMillis = then }
    val sameDay = now.get(Calendar.YEAR) == was.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == was.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) null
    else android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMdjm")
    val format = if (pattern == null) {
        android.text.format.DateFormat.getTimeFormat(context)
    } else {
        java.text.SimpleDateFormat(pattern, Locale.getDefault())
    }
    return format.format(date)
}

/**
 * Whether the Chats list says "Updating…" over its rows, after iOS
 * `showsChatListUpdating(overProjects:hidesPulseHomeChat:)`
 * (AppState+Session.swift:428-443): rows are on screen and a read or a
 * connecting socket is on its way. A pull to refresh has its own spinner, and
 * a list with no rows says "Loading…" itself.
 */
internal fun showsChatListUpdating(state: SessionsUiState, socketState: SocketState): Boolean =
    !state.refreshing &&
        (state.pinned.isNotEmpty() || state.recent.isNotEmpty()) &&
        (state.reading || socketState == SocketState.Connecting)

/** How long a read may take before the pill shows, and stays after it ends (iOS ChatListUpdatingPill). */
private const val UPDATING_SHOW_DELAY_MS = 400L
private const val UPDATING_HIDE_DELAY_MS = 300L

/**
 * "Updating…" over the Chats list while rows that may be out of date are read
 * again (iOS `ChatListUpdatingPill`, Components/ChatListUpdatingPill.swift:32,
 * overlaid from V2ChatsView.swift:708). It waits a moment before it shows so a
 * quick read doesn't flash it, and stays a moment after so a connection
 * handing over to its read doesn't blink it off and on. It floats over the
 * rows at the bottom and takes no taps.
 */
@Composable
fun ChatListUpdatingPill(isUpdating: Boolean) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(isUpdating) {
        delay(if (isUpdating) UPDATING_SHOW_DELAY_MS else UPDATING_HIDE_DELAY_MS)
        if (shown != isUpdating) shown = isUpdating
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        if (shown) {
            Surface(
                shape = RoundedCornerShape(50),
                color = ConduitColors.Surface.copy(alpha = 0.92f),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        color = ConduitColors.TextSecondary,
                        strokeWidth = 1.5.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tr("Updating…"),
                        color = ConduitColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}


/** The activity behind a Compose context (the context may be wrapped for the app language). */
internal fun android.content.Context.findFragmentActivity(): androidx.fragment.app.FragmentActivity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is androidx.fragment.app.FragmentActivity) return c
        c = c.baseContext
    }
    return null
}
