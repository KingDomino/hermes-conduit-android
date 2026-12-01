package app.conduit.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.conduit.android.data.CredentialStore
import app.conduit.android.data.Credentials
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** UI state for [SessionsViewModel]. */
data class SessionsUiState(
    val sessions: List<SessionSummary> = emptyList(),
    val profiles: List<String> = emptyList(),
    val currentProfile: String = "default",
    val refreshing: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * Sessions list: loads `sessions()` + `profiles()`, reloads on
 * [StreamEvent.SessionsChanged] debounced 500 ms, profile switch saves
 * `Credentials.copy(profile=…)` and signs in again.
 *
 * No Android Context; dependencies come through the constructor.
 */
@OptIn(FlowPreview::class)
class SessionsViewModel(
    private val connection: ConduitConnection,
    private val credentialStore: CredentialStore,
) : ViewModel() {

    private val _state = MutableStateFlow(SessionsUiState())
    val state: StateFlow<SessionsUiState> = _state.asStateFlow()

    private val sessionsChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    init {
        // reload on StreamEvent.SessionsChanged, debounced 500 ms
        viewModelScope.launch {
            connection.events
                .filterIsInstance<StreamEvent.SessionsChanged>()
                .collect { sessionsChanged.tryEmit(Unit) }
        }
        viewModelScope.launch {
            sessionsChanged
                .debounce(RELOAD_DEBOUNCE_MS)
                .collect { reload() }
        }
        reload()
    }

    /** Current selected profile. */
    val currentProfile: String get() = _state.value.currentProfile

    /** Reload `session.list` + `profiles.list`. */
    fun reload() {
        viewModelScope.launch { reloadInternal() }
    }

    /** Pull-to-refresh. */
    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            reloadInternal()
            _state.update { it.copy(refreshing = false) }
        }
    }

    private suspend fun reloadInternal() {
        _state.update { it.copy(loading = true, error = null) }
        try {
            val sessions = connection.sessions()
            val profiles = connection.profiles()
            val current = connection.savedCredentials()?.profile ?: _state.value.currentProfile
            _state.update {
                it.copy(
                    sessions = sessions,
                    profiles = profiles.ifEmpty { listOf("default") },
                    currentProfile = current,
                    loading = false,
                )
            }
        } catch (t: Throwable) {
            _state.update { it.copy(loading = false, error = t.message ?: "Couldn't load sessions.") }
        }
    }

    /** Switch profile: save `Credentials.copy(profile=…)` and sign in again. */
    fun switchProfile(profile: String) {
        if (profile == _state.value.currentProfile) return
        viewModelScope.launch {
            val current = connection.savedCredentials() ?: credentialStore.load() ?: return@launch
            val updated = current.copy(profile = profile)
            credentialStore.save(updated)          // save Credentials.copy(profile=…)
            try {
                connection.signIn(updated)         // sign in again
            } catch (t: Throwable) {
                _state.update { it.copy(error = t.message ?: "Couldn't switch profile.") }
                return@launch
            }
            _state.update { it.copy(currentProfile = profile) }
            reloadInternal()
        }
    }

    /** Sign out. */
    fun signOut() {
        connection.signOut()
    }

    companion object {
        const val RELOAD_DEBOUNCE_MS = 500L
    }
}
