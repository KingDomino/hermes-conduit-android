package app.conduit.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.conduit.android.ConduitApp
import app.conduit.android.net.AuthError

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
                        SignInViewModel(connection, OkHttpDashboardAuthSource(app.httpClient), app.credentialStore, app.chatCache)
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
                socketState = socketState,
                dashboardUrl = connection.savedCredentials()?.baseUrl ?: app.credentialStore.load()?.baseUrl ?: "",
                // chat route carries data as nav args; open existing chat by STORED id
                onOpenChat = { stored -> nav.navigate(chatStoredRoute(stored)) },
                // "chat/new": VM factory calls createSession()
                onNewChat = { nav.navigate(ROUTE_CHAT_NEW) },
                onSignOut = {
                    vm.signOut()
                    nav.navigate(ROUTE_SIGNIN) { popUpTo(0) }
                },
                onProjects = { nav.navigate(ROUTE_PROJECTS) },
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
                onOpenChat = { stored -> nav.navigate(chatStoredRoute(stored)) },
            )
        }

        // --- Chat: new chat "chat/new"; VM factory calls createSession() ---
        composable(ROUTE_CHAT_NEW) {
            val vm: ChatViewModel = viewModel(
                key = ROUTE_CHAT_NEW,
                factory = viewModelFactory {
                    initializer { ChatViewModel.forNew(connection) }
                },
            )
            ChatRoute(viewModel = vm, nav = nav)
        }

        // --- Chat: existing chat "chat/{stored}" ---
        composable(
            route = ROUTE_CHAT_STORED,
            arguments = listOf(navArgument(ARG_STORED) { type = NavType.StringType }),
        ) { entry ->
            val stored = entry.arguments?.getString(ARG_STORED).orEmpty()
            val vm: ChatViewModel = viewModel(
                key = "chat-$stored",
                factory = viewModelFactory {
                    initializer { ChatViewModel.forStored(connection, stored, app.chatCache) }
                },
            )
            ChatRoute(viewModel = vm, nav = nav)
        }

    }
}

@Composable
private fun ChatRoute(viewModel: ChatViewModel, nav: NavHostController) {
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else {
        ChatScreen(viewModel = viewModel, onBack = { nav.popBackStack() })
    }
}

private fun chatStoredRoute(stored: String): String = "chat/$stored"

private const val ROUTE_SIGNIN = "signin"
private const val ROUTE_SESSIONS = "sessions"
private const val ROUTE_PROJECTS = "projects"
private const val ROUTE_CHAT_STORED = "chat/{stored}"
private const val ROUTE_CHAT_NEW = "chat/new"
private const val ARG_STORED = "stored"
