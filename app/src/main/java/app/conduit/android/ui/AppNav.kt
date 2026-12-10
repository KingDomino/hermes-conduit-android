package app.conduit.android.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.conduit.android.ConduitApp
import app.conduit.android.calls.CallVoiceStart
import app.conduit.android.launch.ShareDraftBus
import app.conduit.android.launch.WidgetLaunchAction
import app.conduit.android.launch.WidgetLaunchBus
import app.conduit.android.net.AuthError
import app.conduit.android.push.ChatReplyHandoff
import app.conduit.android.push.PushTapBus
import app.conduit.android.push.VisibleChat

/** Navigation host. All ViewModels created via `viewModel(factory=…)`, scoped to their nav entry. */
@Composable
fun AppNav(
    app: ConduitApp,
    startSignedIn: Boolean = false,
) {
    val connection = app.conduitConnection
    val nav = rememberNavController()

    val pendingLink by ConnectLinkBus.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pendingLink) {
        if (pendingLink != null && nav.currentDestination?.route != ROUTE_SIGNIN) {
            nav.navigate(ROUTE_SIGNIN) { launchSingleTop = true }
        }
    }

    // A notification's tap opens the chat it names, once the app is signed in
    // (iOS routes a push's target to its conversation).
    val pendingTap by PushTapBus.pending.collectAsStateWithLifecycle()
    val currentRoute by nav.currentBackStackEntryAsState()
    LaunchedEffect(pendingTap, currentRoute?.destination?.route) {
        val tap = pendingTap ?: return@LaunchedEffect
        if (currentRoute?.destination?.route == null || currentRoute?.destination?.route == ROUTE_SIGNIN) return@LaunchedEffect
        // A Reply's words outlive the tap: the chat's screen takes them once,
        // after it opens (iOS hands them to the chat its route opened).
        tap.reply?.let { ChatReplyHandoff.put(tap.sessionId, it) }
        // A call answered on the phone: its chat opens its voice conversation
        // once, and its close ends the call (iOS' answer opens voice).
        if (tap.startVoice) CallVoiceStart.put(tap.sessionId, tap.callId)
        // A reply Pulse pushed from its own chat opens the Pulse screen,
        // where it is a card (iOS `opensPulseScreen`); decisions, calls and
        // answered replies still open the chat.
        if (tap.mightOpenPulseScreen) {
            val page = try {
                connection.pulseApi()?.feed(proposals = false, looks = false)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                null
            }
            if (tap.isPulseHomeReply(page?.homeChatId, page?.profile)) {
                nav.navigate(ROUTE_PULSE) { launchSingleTop = true }
                PushTapBus.consume()
                return@LaunchedEffect
            }
        }
        nav.navigate(ChatStoredRoute.build(tap.sessionId, tap.profile)) { launchSingleTop = true }
        PushTapBus.consume()
    }
    val profile = app.credentialStore.load()?.profile

    // The home-screen widget, a launcher shortcut or a conduit://widget link
    // (iOS `WidgetLaunchCoordinator`): open, resume a chat, a new chat, or talk.
    // Held until the app is signed in.
    val launchLink by WidgetLaunchBus.pending.collectAsStateWithLifecycle()
    LaunchedEffect(launchLink, currentRoute?.destination?.route) {
        val link = launchLink ?: return@LaunchedEffect
        val route = currentRoute?.destination?.route
        if (route == null || route == ROUTE_SIGNIN) return@LaunchedEffect
        when (link.action) {
            WidgetLaunchAction.Open -> Unit
            WidgetLaunchAction.Resume -> link.reference?.let {
                nav.navigate(ChatStoredRoute.build(it.sessionId, it.scopeProfile)) { launchSingleTop = true }
            }
            WidgetLaunchAction.NewChat -> nav.navigate(ROUTE_CHAT_NEW) { launchSingleTop = true }
            WidgetLaunchAction.Talk ->
                if (route.startsWith("chat") || route.startsWith("project-chat")) {
                    VoiceLaunch.requests.tryEmit(Unit)
                } else {
                    VoiceLaunch.request()
                    nav.navigate(ROUTE_CHAT_NEW) { launchSingleTop = true }
                }
        }
        WidgetLaunchBus.consume()
    }

    // Something shared from another app waits in a new chat's composer; nothing
    // is sent (iOS puts a Chat-about-it share in the composer).
    val shareWaiting by ShareDraftBus.pending.collectAsStateWithLifecycle()
    LaunchedEffect(shareWaiting, currentRoute?.destination?.route) {
        if (shareWaiting == null) return@LaunchedEffect
        val route = currentRoute?.destination?.route
        if (route == null || route == ROUTE_SIGNIN || route == ROUTE_CHAT_NEW) return@LaunchedEffect
        nav.navigate(ROUTE_CHAT_NEW) { launchSingleTop = true }
    }

    // A wake phrase opens the voice conversation: in the chat on screen, else in a new one
    // (iOS continues the chat you were in last unless "Start a new conversation" is on).
    LaunchedEffect(Unit) {
        app.wake.detections.collect {
            val route = nav.currentDestination?.route.orEmpty()
            when {
                route == ROUTE_SIGNIN || route.isEmpty() -> Unit
                route.startsWith("chat") || route.startsWith("project-chat") -> VoiceLaunch.requests.tryEmit(Unit)
                else -> { VoiceLaunch.request(); nav.navigate(ROUTE_CHAT_NEW) }
            }
        }
    }

    NavHost(
        navController = nav,
        startDestination = if (startSignedIn) ROUTE_SESSIONS else ROUTE_SIGNIN,
    ) {
        // --- Sign-in ---
        composable(ROUTE_SIGNIN) {
            val vm: SignInViewModel = viewModel(
                key = "signin",
                factory = viewModelFactory {
                    initializer {
                        SignInViewModel(
                            connection, OkHttpDashboardAuthSource(app.httpClient), app.credentialStore, app.chatCache,
                            biometricsAvailable = BiometricAuth.isAvailable(app),
                        )
                    }
                },
            )
            val pending by ConnectLinkBus.pending.collectAsStateWithLifecycle()
            LaunchedEffect(pending) {
                pending?.let {
                    vm.applyConnectLink(it)
                    ConnectLinkBus.consume()
                }
            }
            SignInScreen(
                viewModel = vm,
                onSignedIn = {
                    nav.navigate(ROUTE_SESSIONS) { popUpTo(ROUTE_SIGNIN) { inclusive = true } }
                },
            )
        }

        // --- Sessions ---
        composable(ROUTE_SESSIONS) {
            val vm: SessionsViewModel = viewModel(
                key = "sessions",
                factory = viewModelFactory {
                    initializer { SessionsViewModel(connection, app.credentialStore, app.chatCache) }
                },
            )
            val socketState by connection.state.collectAsStateWithLifecycle()
            val lastError by connection.lastError.collectAsStateWithLifecycle()

            // BadCredentials -> navigate to Sign-in
            LaunchedEffect(lastError) {
                if (lastError is AuthError.BadCredentials) {
                    nav.navigate(ROUTE_SIGNIN) { popUpTo(0); launchSingleTop = true }
                }
            }

            SessionsScreen(
                viewModel = vm,
                connection = connection,
                socketState = socketState,
                pushClient = app.pushClient,
                dashboardUrl = connection.savedCredentials()?.baseUrl ?: app.credentialStore.load()?.baseUrl ?: "",
                // chat route carries data as nav args; open existing chat by STORED id
                onOpenChat = { stored, chatProfile ->
                    nav.navigate(ChatStoredRoute.build(stored, chatProfile))
                },
                // "chat/new": VM factory calls createSession()
                onNewChat = { nav.navigate(ROUTE_CHAT_NEW) },
                onSignOut = {
                    vm.signOut()
                    nav.navigate(ROUTE_SIGNIN) { popUpTo(0) }
                },
                onProjects = { nav.navigate(ROUTE_PROJECTS) },
                onPulse = { nav.navigate(ROUTE_PULSE) },
                // A saved dashboard opened: a fresh Chats list loads from its own sign-in.
                onSwitched = { nav.navigate(ROUTE_SESSIONS) { popUpTo(0) } },
                onAddDashboard = { nav.navigate(ROUTE_SIGNIN) { popUpTo(0) } },
            )
        }

        // --- Projects (plan 2, task 2.7 slice B) ---
        composable(ROUTE_PROJECTS) {
            val vm: ProjectsViewModel = viewModel(
                key = "projects",
                factory = viewModelFactory {
                    initializer { ProjectsViewModel(connection, app.credentialStore) }
                },
            )
            ProjectsScreen(
                viewModel = vm,
                onBack = { nav.popBackStack() },
                onOpenChat = { stored, chatProfile ->
                    nav.navigate(ChatStoredRoute.build(stored, chatProfile))
                },
                // New conversation on a project's page: a chat that starts in its folder.
                onNewChatIn = { cwd, chatProfile -> nav.navigate(projectChatRoute(cwd, chatProfile)) },
                onNewChat = { nav.navigate(ROUTE_CHAT_NEW) },
            )
        }

        // --- Pulse: what Hermes promised, reports and the morning brief (iOS `V2PulsePage`, a tab there) ---
        composable(ROUTE_PULSE) {
            PulseScreen(
                connection = connection,
                onBack = { nav.popBackStack() },
                onOpenChat = { stored, chatProfile ->
                    nav.navigate(ChatStoredRoute.build(stored, chatProfile))
                },
                onNewChat = { nav.navigate(ROUTE_CHAT_NEW) },
            )
        }

        // --- Chat started in a project's folder (iOS `createNewSession(cwd:inProfile:)`) ---
        composable(
            route = ROUTE_CHAT_IN_FOLDER,
            arguments = listOf(
                navArgument(ARG_CWD) { type = NavType.StringType },
                navArgument(ARG_PROFILE) { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val cwd = entry.arguments?.getString(ARG_CWD).orEmpty()
            val folderProfile = entry.arguments?.getString(ARG_PROFILE).orEmpty().ifBlank { null }
            val vm: ChatViewModel = viewModel(
                key = "$ROUTE_CHAT_IN_FOLDER:$cwd:$folderProfile",
                factory = viewModelFactory {
                    initializer { ChatViewModel.forNew(connection, cwd = cwd, profile = folderProfile) }
                },
            )
            ChatRoute(viewModel = vm, connection = connection, nav = nav, profile = profile)
        }

        // --- Chat: new chat "chat/new"; VM factory calls createSession() ---
        composable(ROUTE_CHAT_NEW) {
            val vm: ChatViewModel = viewModel(
                key = ROUTE_CHAT_NEW,
                factory = viewModelFactory {
                    initializer { ChatViewModel.forNew(connection) }
                },
            )
            ChatRoute(viewModel = vm, connection = connection, nav = nav, profile = profile, takesShare = true)
        }

        // --- Chat: existing chat "chat/{stored}?profile={profile}" ---
        composable(
            route = ROUTE_CHAT_STORED,
            arguments = listOf(
                navArgument(ARG_STORED) { type = NavType.StringType },
                navArgument(ARG_PROFILE) { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val stored = entry.arguments?.getString(ARG_STORED).orEmpty()
            // The chat's own profile (a bot's chat lives in the bot profile's
            // state.db); null opens it on the dashboard's.
            val chatProfile = ChatStoredRoute.profile(entry.arguments?.getString(ARG_PROFILE))
            val vm: ChatViewModel = viewModel(
                key = "chat-$stored",
                factory = viewModelFactory {
                    initializer { ChatViewModel.forStored(connection, stored, app.chatCache, profile = chatProfile) }
                },
            )
            ChatRoute(viewModel = vm, connection = connection, nav = nav, profile = profile, stored = stored)
        }

        // --- Folder: the chat's (or a project's) host files (iOS ⋯ › Artifacts › Folder) ---
        composable(
            route = ROUTE_WORKSPACE,
            arguments = listOf(
                navArgument(ARG_PATH) { type = NavType.StringType; defaultValue = "" },
                navArgument(ARG_PROFILE) { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val path = entry.arguments?.getString(ARG_PATH).orEmpty().ifBlank { null }
            val folderProfile = entry.arguments?.getString(ARG_PROFILE).orEmpty().ifBlank { null }
            WorkspaceScreen(
                connection = connection,
                profile = folderProfile ?: profile.orEmpty(),
                initialPath = path,
                onBack = { nav.popBackStack() },
            )
        }

        // --- Artifacts: what the open chat (or the profile's chats) produced ---
        composable(
            route = ROUTE_ARTIFACTS,
            arguments = listOf(
                navArgument(ARG_SESSIONS) { type = NavType.StringType; defaultValue = "" },
                navArgument(ARG_FOLDER) { type = NavType.StringType; defaultValue = "" },
                navArgument(ARG_PROFILE) { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val ids = entry.arguments?.getString(ARG_SESSIONS).orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val folder = entry.arguments?.getString(ARG_FOLDER).orEmpty().ifBlank { null }
            val artifactsProfile = entry.arguments?.getString(ARG_PROFILE).orEmpty().ifBlank { null }
                ?: profile.orEmpty()
            ArtifactsScreen(
                connection = connection,
                profile = artifactsProfile,
                sessionIds = ids,
                chatFolder = folder,
                onBack = { nav.popBackStack() },
                onOpenFolder = { path -> nav.navigate(workspaceRoute(path, artifactsProfile)) },
            )
        }

    }
}

@Composable
private fun ChatRoute(
    viewModel: ChatViewModel,
    connection: ConduitConnection,
    nav: NavHostController,
    profile: String?,
    stored: String? = null,
    takesShare: Boolean = false,
) {
    // The chat on screen, so a push about it never interrupts it (iOS keeps
    // every remote push quiet while the app is in front).
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel, loading) {
        VisibleChat.show(
            live = viewModel.ids.live,
            stored = viewModel.ids.stored,
            profile = profile,
        )
        onStopOrDispose { VisibleChat.clear() }
    }
    // A Reply's words for THIS chat, taken once (iOS issue 3607): the effect
    // survives recomposition, and a chat another push named never sees them.
    val waitingReplies by ChatReplyHandoff.pending.collectAsStateWithLifecycle()
    LaunchedEffect(waitingReplies, viewModel, stored) {
        if (stored == null) return@LaunchedEffect
        val reply = ChatReplyHandoff.take(stored) ?: return@LaunchedEffect
        viewModel.sendNotificationReply(reply)
    }
    // A share's words and files go into this new chat's composer, once.
    val shared by ShareDraftBus.pending.collectAsStateWithLifecycle()
    LaunchedEffect(shared, loading, takesShare) {
        if (!takesShare || loading || shared == null) return@LaunchedEffect
        val draft = ShareDraftBus.take() ?: return@LaunchedEffect
        if (draft.text.isNotEmpty()) viewModel.onComposerChange(draft.text)
        draft.attachments.forEach { viewModel.addAttachment(it) }
        draft.problems.firstOrNull()?.let { viewModel.attachmentFailed(draft.problems.joinToString("\n")) }
    }
    // A call answered on the phone waits for THIS chat (one about another chat
    // never opens its voice here), taken once: a rotation or a recomposition
    // doesn't start it again.
    val waitingCalls by CallVoiceStart.pending.collectAsStateWithLifecycle()
    var answeredCall by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(waitingCalls, stored) {
        if (stored == null) return@LaunchedEffect
        CallVoiceStart.take(stored)?.let { answeredCall = it.callId }
    }
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else {
        ChatScreen(
            viewModel = viewModel,
            connection = connection,
            onBack = { nav.popBackStack() },
            onOpenChat = { stored, chatProfile ->
                nav.navigate(ChatStoredRoute.build(stored, chatProfile))
            },
            answeredCall = answeredCall,
            onOpenArtifacts = { ids, folder -> nav.navigate(artifactsRoute(ids, folder, profile)) },
        )
    }
}


private fun workspaceRoute(path: String?, profile: String?): String =
    "workspace?$ARG_PATH=${Uri.encode(path.orEmpty())}&$ARG_PROFILE=${Uri.encode(profile.orEmpty())}"

/**
 * The Artifacts screen for a chat: its ids comma-joined (iOS reads a chat by
 * every id it's known by), and its folder for the Folder screen's way in.
 */
private fun artifactsRoute(sessionIds: List<String>, folder: String?, profile: String?): String =
    "artifacts?$ARG_SESSIONS=${Uri.encode(sessionIds.joinToString(","))}" +
        "&$ARG_FOLDER=${Uri.encode(folder.orEmpty())}&$ARG_PROFILE=${Uri.encode(profile.orEmpty())}"

private fun projectChatRoute(cwd: String, profile: String?): String =
    "project-chat?$ARG_CWD=${Uri.encode(cwd)}&$ARG_PROFILE=${Uri.encode(profile.orEmpty())}"

private const val ARG_PATH = "path"
private const val ARG_SESSIONS = "sessions"
private const val ARG_FOLDER = "folder"

private const val ROUTE_SIGNIN = "signin"
private const val ROUTE_SESSIONS = "sessions"
private const val ROUTE_PROJECTS = "projects"
private const val ROUTE_PULSE = "pulse"
private const val ROUTE_CHAT_STORED = ChatStoredRoute.PATTERN
private const val ROUTE_CHAT_NEW = "chat/new"
private const val ARG_STORED = ChatStoredRoute.ARG_STORED
private const val ARG_CWD = "cwd"
private const val ARG_PROFILE = ChatStoredRoute.ARG_PROFILE
private const val ROUTE_WORKSPACE = "workspace?$ARG_PATH={$ARG_PATH}&$ARG_PROFILE={$ARG_PROFILE}"
private const val ROUTE_ARTIFACTS = "artifacts?$ARG_SESSIONS={$ARG_SESSIONS}&$ARG_FOLDER={$ARG_FOLDER}&$ARG_PROFILE={$ARG_PROFILE}"
private const val ROUTE_CHAT_IN_FOLDER = "project-chat?$ARG_CWD={$ARG_CWD}&$ARG_PROFILE={$ARG_PROFILE}"
