package app.conduit.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.conduit.android.data.BotCategories
import app.conduit.android.data.BotCategorySection
import app.conduit.android.data.BotChatGateway
import app.conduit.android.data.BotChatOpener
import app.conduit.android.data.BotOrder
import app.conduit.android.data.BotSearch
import app.conduit.android.net.SocketState
import app.conduit.android.proto.BotChatLookupRow
import app.conduit.android.proto.BotProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What Bots Home shows (iOS `V2BotsView` + `BotRosterView`). */
data class BotsUiState(
    /** Every bot Hermes listed, hidden ones included. */
    val roster: List<BotProfile> = emptyList(),
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    /** The gateway has no `profiles.list` answer Bot Mode can read. */
    val unsupported: Boolean = false,
    val query: String = "",
    /** The bot whose chat is opening. */
    val opening: String? = null,
    val error: String? = null,
) {
    /** The bots Bots Home can draw: not hidden by their own settings. */
    val visible: List<BotProfile> get() = BotProfile.displayOrder(roster.filter { !it.isHiddenByMeta })

    /** The bots the search leaves (iOS `BotSearch.matches`). */
    val shown: List<BotProfile> get() = visible.filter { BotSearch.matches(it, query) }

    /** Search is offered once there are three bots or more, and stays while it holds a query. */
    val offersSearch: Boolean get() = BotSearch.offered(visible.size) || BotSearch.isActive(query)

    /** Headings over the bots' categories, or null to draw none (iOS `BotCategories.sections`). */
    val sections: List<BotCategorySection<BotProfile>>? get() =
        BotCategories.sections(shown, BotOrder()) { it.category?.name }
}

class BotsViewModel(
    private val connection: ConduitConnection,
) : ViewModel() {

    private val _state = MutableStateFlow(BotsUiState())
    val state: StateFlow<BotsUiState> = _state.asStateFlow()

    private val opener = BotChatOpener(
        object : BotChatGateway {
            override suspend fun find(profile: String): List<BotChatLookupRow>? =
                connection.findBotChatSession(profile)

            override suspend fun create(profile: String): String? = connection.createBotChat(profile)
        },
    )

    init {
        // A saved sign-in's socket opens later: load again once it reopens.
        viewModelScope.launch { connection.reconnected.collect { reload() } }
        reload()
    }

    fun reload() {
        if (connection.state.value != SocketState.Open) {
            // Say it is loading until the socket opens; `reconnected` loads then.
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = it.roster.isEmpty(), loadFailed = false) }
            try {
                val snapshot = connection.botRoster()
                _state.update {
                    if (snapshot == null) it.copy(loading = false, loadFailed = true)
                    else it.copy(roster = snapshot.bots, loading = false, unsupported = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A gateway old enough to lack profiles.list has no Bot Mode.
                val missing = (e as? app.conduit.android.net.RpcError)?.code == -32601
                _state.update { it.copy(loading = false, loadFailed = !missing, unsupported = missing) }
            }
        }
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }

    fun clearError() = _state.update { it.copy(error = null) }

    /** Opens [bot]'s Bot Chat; [onOpen] gets the stored id to resume. */
    fun openChat(bot: BotProfile, onOpen: (String) -> Unit) {
        if (_state.value.opening != null) return
        _state.update { it.copy(opening = bot.name, error = null) }
        viewModelScope.launch {
            val result = opener.open(bot)
            _state.update { it.copy(opening = null) }
            result.fold(
                onSuccess = onOpen,
                onFailure = { e -> _state.update { it.copy(error = e.message ?: "Couldn't open the chat.") } },
            )
        }
    }
}
