package app.conduit.android.ui

import androidx.activity.compose.BackHandler
import app.conduit.android.data.tr
import androidx.activity.compose.BackHandler
import app.conduit.android.data.trf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.GroupMemberStatus
import app.conduit.android.data.GroupMentions
import app.conduit.android.data.GroupRoomSession
import app.conduit.android.proto.GroupRoomLimits
import app.conduit.android.data.GroupRow
import app.conduit.android.data.AttachmentStaging
import app.conduit.android.data.adopting
import app.conduit.android.data.GroupsApi
import app.conduit.android.proto.BotProfile
import app.conduit.android.proto.GroupCapabilities
import app.conduit.android.proto.GroupMember
import app.conduit.android.proto.GroupPendingApproval
import app.conduit.android.proto.GroupRoom
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** What the rooms list shows. */
private class RoomsController(private val api: GroupsApi?, private val invitesApi: app.conduit.android.data.RoomInvitesApi? = null) {
    /** Invites to rooms people you've linked host (plugin `rooms/invites`); empty where the host has none. */
    var invites by mutableStateOf<List<app.conduit.android.data.RoomInvite>>(emptyList())
    var dismissedInvites by mutableStateOf<Set<String>>(emptySet())
    val inviteRows: List<app.conduit.android.data.RoomInvite>
        get() = app.conduit.android.data.RoomInviteRows.rows(invites, dismissedInvites)

    /** A host without the invites route (or without Links) simply has none: nothing is shown. */
    suspend fun loadInvites() {
        val invitesApi = invitesApi ?: return
        try {
            invites = invitesApi.invites()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Older plugin or no Links: no invites, no error row.
        }
    }

    var capabilities by mutableStateOf<GroupCapabilities?>(null)
    var rooms by mutableStateOf<List<GroupRoom>>(emptyList())
    var loading by mutableStateOf(true)
    /** This Hermes has no hosted Group Chat. */
    var unsupported by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    suspend fun load() {
        val api = api ?: run { loading = false; error = "Connect to Hermes to use group chats."; return }
        try {
            val caps = api.capabilities()
            capabilities = caps
            if (caps == null || !caps.foundationSupported) {
                unsupported = true
            } else {
                rooms = api.list().sortedByDescending { it.updatedAt }
                unsupported = false
                error = null
                loadInvites()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = "Couldn't load your group chats: ${e.message ?: "check your connection."}"
        } finally {
            loading = false
        }
    }
}

/**
 * Group Chats (iOS Bots Home's "Group Chats" section, `GroupChatView`): the
 * rooms hosted on this Hermes, New Group Chat from 2 to 6 bots, and a room's
 * transcript with @mentions, Stop, approvals and Disband. Linked rooms,
 * room files, drafts/invites, lead bot and the context sheet are Plan 7's
 * later slices.
 */
@Composable
fun GroupChatsScreen(connection: ConduitConnection, onBack: () -> Unit) {
    val api = remember(connection) { connection.groupsApi() }
    val pluginRequest = remember(connection) { connection.roomPluginRequest() }
    val invitesApi = remember(pluginRequest) { pluginRequest?.let { app.conduit.android.data.RoomInvitesApi(it) } }
    val controller = remember(api) { RoomsController(api, invitesApi) }
    var open by remember { mutableStateOf<GroupRoom?>(null) }
    var openInvite by remember { mutableStateOf<app.conduit.android.data.RoomInvite?>(null) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(controller) { controller.load() }

    val room = open
    if (room != null && api != null) {
        GroupRoomScreen(
            api = api,
            room = room,
            connection = connection,
            pluginRequest = pluginRequest,
            capabilities = controller.capabilities,
            onBack = { open = null; scope.launch { controller.load() } },
        )
        return
    }

    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp).height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                ConduitIcons.ChevronBack, tr("Back"), tint = ConduitColors.Accent,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(10.dp).size(24.dp),
            )
            Text(
                tr("Group Chats"), color = ConduitColors.TextPrimary,
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
            )
            if (!controller.unsupported && controller.capabilities != null) {
                Icon(
                    ConduitIcons.PlusCircle, tr("New Group Chat"), tint = ConduitColors.Accent,
                    modifier = Modifier.clip(CircleShape).clickable { creating = true }.padding(10.dp).size(26.dp),
                )
            }
        }
        controller.error?.let {
            Text(it, color = ConduitColors.Attention, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                controller.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                controller.unsupported -> CenteredNote("This Hermes has no Group Chat yet.")
                controller.rooms.isEmpty() && controller.inviteRows.isEmpty() -> EmptyGroupChats()
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(controller.inviteRows, key = { "invite:" + it.id }) { invite ->
                        RoomInviteRow(invite) { openInvite = invite }
                    }
                    items(controller.rooms, key = { it.roomId }) { room ->
                        RoomRow(room) { open = room }
                    }
                }
            }
        }
    }

    openInvite?.let { invite ->
        if (invitesApi != null) {
            RoomInviteSheet(
                invite = invite,
                api = invitesApi,
                roster = { connection.botRoster()?.bots.orEmpty() },
                onChanged = { answered -> controller.invites = controller.invites.adopting(answered) },
                onRemoved = { removed ->
                    controller.invites = controller.invites.adopting(removed)
                    controller.dismissedInvites = controller.dismissedInvites + removed.id
                },
                onDismiss = { openInvite = null },
            )
        }
    }

    if (creating && api != null) {
        NewGroupSheet(
            connection = connection,
            api = api,
            onDismiss = { creating = false },
            onCreated = { created ->
                creating = false
                scope.launch { controller.load() }
                open = created
            },
        )
    }
}

@Composable
private fun CenteredNote(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

/** iOS `ContentUnavailableView`: the people glyph, what is missing, and how to start one (as EmptyScheduledJobs). */
@Composable
private fun EmptyGroupChats() {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(60.dp))
        Icon(
            ConduitIcons.People,
            contentDescription = null,
            tint = ConduitColors.TextSecondary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = tr("No group chats yet"),
            color = ConduitColors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = tr("Tap + to start one with two or more bots."),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun RoomRow(room: GroupRoom, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(ConduitColors.Accent.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) { Icon(ConduitIcons.People, null, tint = ConduitColors.Accent, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(room.name, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(room.members.joinToString(", ") { it.label }, color = ConduitColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(ConduitIcons.ChevronRight, null, tint = ConduitColors.TextTertiary, modifier = Modifier.size(18.dp))
    }
}

/** New Group Chat: a name and 2 to 6 of the bots (iOS `createGroupRoom`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewGroupSheet(
    connection: ConduitConnection,
    api: GroupsApi,
    onDismiss: () -> Unit,
    onCreated: (GroupRoom) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var bots by remember { mutableStateOf<List<BotProfile>?>(null) }
    var picked by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // One id per logical room, so a retry of an ambiguous create never forks a twin.
    val roomId = remember { "conduit-${UUID.randomUUID().toString().lowercase()}" }
    val scope = rememberCoroutineScope()
    val pictures = rememberBotPictures { botName -> connection.botAvatar(botName) }

    LaunchedEffect(connection) {
        bots = try {
            connection.botRoster()?.bots.orEmpty().filter { !it.isHiddenByMeta }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            emptyList()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding()) {
            Text(tr("New Group Chat"), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ConduitColors.Surface).padding(12.dp),
            ) {
                if (name.isEmpty()) Text(tr("Group name"), color = ConduitColors.TextSecondary)
                BasicTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ConduitColors.TextPrimary),
                    cursorBrush = SolidColor(ConduitColors.Accent), modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                tr("Pick 2 to 6 bots for a group chat."),
                color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelMedium,
            )
            Spacer(Modifier.height(4.dp))
            val roster = bots
            if (roster == null) {
                CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp))
            } else {
                LazyColumn(Modifier.weight(1f, fill = false).height(280.dp)) {
                    items(roster, key = { it.name }) { bot ->
                        val on = bot.name in picked
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                picked = when {
                                    on -> picked - bot.name
                                    picked.size < GroupRoomLimits.MAX_MEMBERS -> picked + bot.name
                                    else -> picked
                                }
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // The bot's picture, as Bots Home and iOS' picker draw it.
                            BotPictureFace(bot, size = 32.dp, pictures = pictures)
                            Spacer(Modifier.width(10.dp))
                            Text(tr(bot.displayLabel), color = ConduitColors.TextPrimary, modifier = Modifier.weight(1f))
                            if (on) Text("✓", color = ConduitColors.Accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            error?.let { Text(it, color = ConduitColors.Attention, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            val ready = name.isNotBlank() && GroupMentions.canCreate(picked.size) && !busy
            // An enabled Create is the accent itself, with the theme's on-accent
            // text, so it can't be mistaken for the muted pill a disabled one is
            // (iOS `GroupCreateSheet.canCreate`: a name and 2–6 bots, no create
            // in flight).
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (ready) ConduitColors.Accent else ConduitColors.Accent.copy(alpha = 0.3f))
                    .clickable(enabled = ready) {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                val chosen = picked.mapNotNull { n -> roster_find(bots, n) }
                                onCreated(api.create(roomId, name.trim(), chosen))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                error = if (e is IllegalArgumentException) e.message
                                else trf("Could not create the group chat: %s", e.message ?: "try again.")
                            } finally {
                                busy = false
                            }
                        }
                    }.padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    tr("Create"),
                    color = if (ready) ConduitColors.Background else ConduitColors.TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun roster_find(bots: List<BotProfile>?, name: String): BotProfile? = bots?.firstOrNull { it.name == name }

/** One open room: transcript, member pills, approvals and the composer. */
@Composable
private fun GroupRoomScreen(
    api: GroupsApi,
    room: GroupRoom,
    connection: ConduitConnection,
    pluginRequest: app.conduit.android.data.RoomPluginRequest?,
    capabilities: GroupCapabilities?,
    onBack: () -> Unit,
) {
    val session = remember(room.roomId) { GroupRoomSession(api, room, capabilities) }
    val state by session.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // The roster and its pictures: a member's face, as iOS draws each bot's
    // (`groupMemberBot` + `BotAvatarView`), with the fallback BotFace keeps.
    val pictures = rememberBotPictures { botName -> connection.botAvatar(botName) }
    var roster by remember { mutableStateOf<List<BotProfile>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDisband by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var staged by remember { mutableStateOf<List<app.conduit.android.data.Attachment>>(emptyList()) }
    var uploading by remember { mutableStateOf(false) }
    var fileProblem by remember { mutableStateOf<String?>(null) }
    val hasPeers = state.room.members.any { it.isPeer }
    val filePicker = rememberRoomFilePicker(
        capMegabytes = app.conduit.android.data.RoomFiles.capMegabytes(hasPeers),
        onStaged = { file -> staged = staged + file },
        onProblem = { fileProblem = it },
    )
    val filesClient = remember(pluginRequest) {
        pluginRequest?.let { request ->
            app.conduit.android.data.RoomFilesClient(
                request = { path, body, _ -> request.call("POST", path, body) },
                readBytes = { AttachmentStaging.readBytes(it, app.conduit.android.data.RoomFiles.MAXIMUM_MEGABYTES) },
            )
        }
    }

    LaunchedEffect(connection) {
        roster = try {
            connection.botRoster()?.bots.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            emptyList()
        }
    }
    LaunchedEffect(session) {
        session.open()
        while (true) {
            delay(GroupRoomSession.POLL_INTERVAL_MS)
            session.poll()
        }
    }
    LaunchedEffect(state.gone) { if (state.gone) onBack() }
    LaunchedEffect(state.rows.size) {
        if (state.rows.isNotEmpty()) listState.animateScrollToItem(state.rows.lastIndex)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                ConduitIcons.ChevronBack, tr("Back"), tint = ConduitColors.Accent,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(10.dp).size(24.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(state.room.name, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                MemberPills(state.room.members, state.statuses, roster, pictures)
            }
            if (state.working && session.canStop) {
                Icon(
                    ConduitIcons.Stop, tr("Stop"), tint = ConduitColors.Attention,
                    modifier = Modifier.clip(CircleShape).clickable { scope.launch { session.stop() } }.padding(10.dp).size(24.dp),
                )
            }
            Box {
                Icon(
                    ConduitIcons.Ellipsis, tr("More"), tint = ConduitColors.TextPrimary,
                    modifier = Modifier.clip(CircleShape).clickable { menuOpen = true }.padding(10.dp).size(24.dp),
                )
                androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (session.canEditSettings) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(tr("Group Settings")) },
                            onClick = { menuOpen = false; showSettings = true },
                        )
                    }
                    if (session.canRename) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(tr("Rename")) },
                            onClick = { menuOpen = false; renaming = state.room.name },
                        )
                    }
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(tr("Disband group chat"), color = ConduitColors.Attention) },
                        onClick = { menuOpen = false; confirmDisband = true },
                    )
                }
            }
        }

        state.error?.let {
            Text(it, color = ConduitColors.Attention, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().clickable { session.clearError() }.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        fileProblem?.let {
            Text(it, color = ConduitColors.Attention, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().clickable { fileProblem = null }.padding(horizontal = 16.dp, vertical = 6.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else if (state.rows.isEmpty()) {
                CenteredNote("Say something. Use @ to address one bot, or @all.")
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                ) {
                    items(state.rows, key = { it.key }) { row ->
                        RoomMessage(
                            row, state.room.members,
                            roster = roster,
                            pictures = pictures,
                            pause = state.pauses[row.key],
                            continuing = state.pauses[row.key]?.let { it.discussionEventId in state.continuing } == true,
                            onContinue = { id -> scope.launch { session.continueDiscussion(id) } },
                        )
                    }
                }
            }
        }

        state.pendingApprovals.forEach { approval ->
            ApprovalRow(
                approval = approval,
                who = state.room.members.firstOrNull {
                    it.memberId.equals(approval.memberId, true) || it.profile.equals(approval.memberId, true)
                }?.label ?: approval.memberId,
                enabled = session.canApprove,
                onAnswer = { choice -> scope.launch { session.approve(approval, choice) } },
            )
        }

        val suggestions = GroupMentions.suggestions(draft, state.room.members)
        if (suggestions.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.take(6).forEach { tag ->
                    Text(
                        "@$tag", color = ConduitColors.Accent, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(ConduitColors.AccentSoft)
                            .clickable { draft = GroupMentions.completing(draft, tag) }.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        if (state.pendingText != null && !state.sending && state.error != null) {
            Text(
                "Retry sending: ${state.pendingText}", color = ConduitColors.Accent,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable { scope.launch { session.retry() } }.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        StagedRoomFiles(staged) { file -> staged = staged - file }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (filesClient != null && !state.room.isDisbanded) {
                Icon(
                    ConduitIcons.PlusCircle, tr("Attach a file"), tint = ConduitColors.Accent,
                    modifier = Modifier.clip(CircleShape).clickable(enabled = !uploading) { filePicker.open() }.padding(6.dp).size(28.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(ConduitColors.Surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (draft.isEmpty()) Text(tr("Message the room"), color = ConduitColors.TextSecondary)
                BasicTextField(
                    value = draft, onValueChange = { draft = it }, maxLines = 6,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ConduitColors.TextPrimary),
                    cursorBrush = SolidColor(ConduitColors.Accent), modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(8.dp))
            val canSend = (draft.isNotBlank() || staged.isNotEmpty()) && !state.sending && !uploading && !state.room.isDisbanded
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (canSend) ConduitColors.Accent else ConduitColors.Accent.copy(alpha = 0.3f))
                    .clickable(enabled = canSend) {
                        scope.launch {
                            var text = draft
                            val files = staged
                            if (files.isNotEmpty() && filesClient != null) {
                                // Files go up first; their `@file:` lines lead the message (iOS roomMessageText).
                                uploading = true
                                try {
                                    text = filesClient.messageText(draft, files)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    fileProblem = e.message
                                    uploading = false
                                    return@launch
                                }
                                uploading = false
                            }
                            if (session.send(text)) { draft = ""; staged = emptyList() }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(ConduitIcons.Send, tr("Send"), tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(20.dp)) }
        }
    }

    if (showSettings) {
        val context = state.driver?.roomContext
        if (context != null) {
            GroupRoomSettingsSheet(
                session = session,
                initial = context,
                hostModes = state.driver?.routingModes,
                members = state.room.members,
                onDismiss = { showSettings = false },
            )
        }
    }

    renaming?.let { text ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(tr("Rename")) },
            text = {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ConduitColors.Surface).padding(12.dp)) {
                    BasicTextField(
                        value = text, onValueChange = { renaming = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ConduitColors.TextPrimary),
                        cursorBrush = SolidColor(ConduitColors.Accent), modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank() && text.trim() != state.room.name,
                    onClick = { renaming = null; scope.launch { session.rename(text) } },
                ) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(tr("Cancel")) } },
        )
    }

    if (confirmDisband) {
        AlertDialog(
            onDismissRequest = { confirmDisband = false },
            title = { Text(tr("Disband this group chat?")) },
            text = { Text(tr("It stops the room's work and can't be reopened.")) },
            confirmButton = {
                TextButton(onClick = { confirmDisband = false; scope.launch { session.disband() } }) {
                    Text(tr("Disband"), color = ConduitColors.Attention)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDisband = false }) { Text(tr("Cancel")) } },
        )
    }
}

/**
 * The members under the title, each a pill with its picture, its name and how
 * its turn went, scrolling sideways when they don't fit (iOS
 * `GroupRoomStatusStrip` + `GroupRoomStatusPill`).
 */
@Composable
private fun MemberPills(
    members: List<GroupMember>,
    statuses: Map<String, GroupMemberStatus>,
    roster: List<BotProfile>,
    pictures: BotPictureCache,
) {
    if (members.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        members.forEach { member ->
            val bot = rosterBot(member, roster)
            Row(
                Modifier.clip(RoundedCornerShape(14.dp)).background(ConduitColors.Accent.copy(alpha = 0.06f))
                    .padding(start = 3.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (bot != null) BotPictureFace(bot, size = 20.dp, pictures = pictures) else InitialFace(member.label, 20.dp)
                Spacer(Modifier.width(5.dp))
                Text(
                    member.label, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
                statuses[member.identityKey]?.let {
                    Text(" ${it.label}", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

/** The roster bot a member is (iOS `GroupRoomTurns.rosterBot`); a peer's bot isn't one of ours. */
private fun rosterBot(member: GroupMember?, roster: List<BotProfile>): BotProfile? {
    if (member == null || member.isPeer) return null
    val profile = member.profile?.trim().orEmpty()
    if (profile.isNotEmpty()) roster.firstOrNull { it.name == profile }?.let { return it }
    val label = member.label.trim()
    if (label.isEmpty()) return null
    return roster.firstOrNull { it.name == label }
        ?: roster.firstOrNull { it.displayLabel == label && !it.displayLabel.equals(it.name, true) }
        ?: roster.firstOrNull { it.displayLabel == label }
}

/** The member a message row's actor is, matched on member id then profile (as the approvals match). */
private fun memberOf(row: GroupRow.Member, members: List<GroupMember>): GroupMember? {
    val id = row.event.actor.id.trim()
    if (id.isEmpty()) return null
    return members.firstOrNull { it.memberId.equals(id, true) || it.profile.equals(id, true) }
}

@Composable
private fun RoomMessage(
    row: GroupRow,
    members: List<GroupMember>,
    pictures: BotPictureCache,
    roster: List<BotProfile> = emptyList(),
    pause: app.conduit.android.data.GroupPause? = null,
    continuing: Boolean = false,
    onContinue: (String) -> Unit = {},
) {
    when (row) {
        is GroupRow.User -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier.clip(RoundedCornerShape(18.dp))
                    .background(if (row.scheduled) ConduitColors.Surface else ConduitColors.UserBubble)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (row.scheduled) Text(tr("Scheduled job"), color = ConduitColors.Scheduled, style = MaterialTheme.typography.labelSmall)
                Text(
                    mentioned(row.text, members, tagColor = if (row.scheduled) ConduitColors.TextPrimary else androidx.compose.ui.graphics.Color.White),
                    color = if (row.scheduled) ConduitColors.TextPrimary else androidx.compose.ui.graphics.Color.White,
                )
            }
        }
        is GroupRow.Member -> {
            val bot = rosterBot(memberOf(row, members), roster)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Its face beside the name, as iOS' group bubble header draws it.
                if (bot != null) BotPictureFace(bot, size = 28.dp, pictures = pictures) else InitialFace(row.author, 28.dp)
                Column(Modifier.weight(1f)) {
                    Text(row.author, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                    Column(
                        Modifier.clip(RoundedCornerShape(18.dp)).background(ConduitColors.Surface)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(mentioned(row.text, members, tagColor = ConduitColors.Accent), color = ConduitColors.TextPrimary)
                    }
                }
            }
        }
        is GroupRow.Caption -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                row.text, color = ConduitColors.TextTertiary, style = MaterialTheme.typography.labelSmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (row.turnLimit && pause != null) {
                Text(
                    "▸ ${tr("Continue")}",
                    color = if (continuing) ConduitColors.TextSecondary else ConduitColors.Accent,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(14.dp))
                        .background(ConduitColors.AccentSoft)
                        .clickable(enabled = !continuing) { onContinue(pause.discussionEventId) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        is GroupRow.Notice -> Text(
            row.text, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** [text] with the room's recognised @tags styled as mentions; other @words stay plain. */
private fun mentioned(text: String, members: List<GroupMember>, tagColor: androidx.compose.ui.graphics.Color): AnnotatedString =
    buildAnnotatedString {
        var at = 0
        for ((range, _) in GroupMentions.spans(text, members)) {
            append(text.substring(at, range.first))
            withStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold)) {
                append(text.substring(range.first, range.last + 1))
            }
            at = range.last + 1
        }
        append(text.substring(at))
    }

/** A member's tool call the room is holding for an answer: Allow once or Deny. */
@Composable
private fun ApprovalRow(approval: GroupPendingApproval, who: String, enabled: Boolean, onAnswer: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp)).background(ConduitColors.Surface).padding(12.dp),
    ) {
        Text(trf("%s needs approval", who), color = ConduitColors.Attention, style = MaterialTheme.typography.labelLarge)
        if (approval.description.isNotBlank()) Text(tr(approval.description), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
        if (approval.command.isNotBlank()) Text(approval.command, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (enabled) {
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (approval.allows("once")) TextButton(onClick = { onAnswer("once") }) { Text(tr("Allow once")) }
                if (approval.allows("deny")) TextButton(onClick = { onAnswer("deny") }) { Text(tr("Deny"), color = ConduitColors.Attention) }
            }
        }
    }
}
