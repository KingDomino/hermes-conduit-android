package app.conduit.android.ui

import app.conduit.android.data.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.conduit.android.data.ChatCache
import app.conduit.android.data.CredentialStore
import app.conduit.android.data.Credentials
import app.conduit.android.net.AuthError
import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** One sign-in screen step. */
enum class SignInStep { Url, Password, Token }

/** UI state for [SignInViewModel]. */
data class SignInUiState(
    val url: String = "",
    val insecureWarning: Boolean = false,
    val step: SignInStep = SignInStep.Url,
    val username: String = "",
    val password: String = "",
    val token: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val signedIn: Boolean = false,
    val confirmHost: String? = null,
    /** True while a saved dashboard's address is remembered (iOS Saved Dashboard). */
    val hasRememberedDashboard: Boolean = false,
    /** Biometric unlock guards the saved sign-in at launch (iOS "Use Face ID"). */
    val useBiometrics: Boolean = false,
)

/**
 * Sign-in: user types the dashboard URL → `GET /api/status` via
 * [DashboardAuthSource.status]. Three modes:
 *  - `auth_required == false` → connect with `mode = null` (loopback token);
 *  - `needsPassword()` → Username + Password → [AuthMode.Password];
 *  - otherwise → "Session token" → [AuthMode.Token].
 *
 * No Android Context; dependencies come through the constructor.
 */
class SignInViewModel(
    private val connection: ConduitConnection,
    private val authSource: DashboardAuthSource,
    private val credentialStore: CredentialStore? = null,
    /** The offline copy Remove Dashboard forgets with the address (task 2.8). */
    private val cache: ChatCache? = null,
    /** Whether this phone can guard a sign-in (a screen lock or biometric is set up); iOS `BiometricAuth.isAvailable`. */
    private val biometricsAvailable: Boolean = false,
) : ViewModel() {

    // iOS starts the switch on when the phone has Face ID / Touch ID.
    private val _state = MutableStateFlow(SignInUiState(useBiometrics = biometricsAvailable))
    val state: StateFlow<SignInUiState> = _state.asStateFlow()

    /**
     * The dashboard Sign Out kept (iOS `SavedDashboard`): its address and the
     * username that signed in here fill the screen so neither is retyped. A
     * sign-in still saved (sent back here, not signed out) fills its
     * password or token too; Sign Out deleted those.
     */
    init {
        val remembered = credentialStore?.rememberedDashboard()
        if (remembered != null && remembered.baseUrl.isNotBlank()) {
            val saved = credentialStore.load()
            _state.update {
                it.copy(
                    url = remembered.baseUrl,
                    username = remembered.username,
                    password = (saved?.mode as? AuthMode.Password)?.pass.orEmpty(),
                    token = (saved?.mode as? AuthMode.Token)?.token.orEmpty(),
                    hasRememberedDashboard = true,
                    insecureWarning = insecureWarning(remembered.baseUrl),
                )
            }
        }
    }

    // --- field edits ---

    fun onUrlChange(url: String) {
        _state.update { it.copy(url = url, insecureWarning = insecureWarning(url), error = null) }
    }

    fun onUsernameChange(username: String) = _state.update { it.copy(username = username, error = null) }
    fun onPasswordChange(password: String) = _state.update { it.copy(password = password, error = null) }
    fun onTokenChange(token: String) = _state.update { it.copy(token = token, error = null) }
    fun onUseBiometricsChange(on: Boolean) = _state.update { it.copy(useBiometrics = on && biometricsAvailable) }
    val canUseBiometrics: Boolean get() = biometricsAvailable

    /**
     * Prefill the screen from a `conduit://connect` link. Never connects on its
     * own; the user must press Connect. Sets [SignInUiState.confirmHost] so the
     * screen shows "Sign in to <host>?".
     */
    fun applyConnectLink(link: ConnectLink) {
        val host = link.url.toHttpUrlOrNull()?.host
        _state.update {
            it.copy(
                url = link.url,
                username = link.username ?: it.username,
                password = link.password ?: it.password,
                token = link.token ?: it.token,
                error = null,
                insecureWarning = insecureWarning(link.url),
                confirmHost = host ?: link.url,
            )
        }
    }

    /**
     * Connect after the user confirms a `conduit://connect` link. Chooses the
     * auth mode from the prefilled fields; never silent.
     */
    fun connectConfirmed() {
        val s = _state.value
        val baseUrl = normalizeOrNull(s.url) ?: run {
            _state.update { it.copy(error = tr("Enter a valid dashboard URL.")) }; return
        }
        _state.update { it.copy(url = baseUrl, busy = true, error = null) }
        viewModelScope.launch {
            try {
                val status = authSource.status(baseUrl)
                val authRequired = (status["auth_required"] as? JsonPrimitive)?.booleanOrNull == true
                if (!authRequired) {
                    connect(baseUrl, mode = null)
                } else if (s.token.isNotBlank()) {
                    connect(baseUrl, AuthMode.Token(s.token))
                } else if (authSource.needsPassword(baseUrl)) {
                    connect(baseUrl, AuthMode.Password(user = s.username, pass = s.password))
                } else {
                    connect(baseUrl, AuthMode.Token(s.token))
                }
            } catch (e: AuthError) {
                _state.update { it.copy(busy = false, error = messageFor(e), signedIn = false) }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, error = messageFor(AuthError.NotHermes), signedIn = false) }
            }
        }
    }

    /** Clear the connect-link confirmation (e.g. after consuming). */
    fun clearConnectConfirmation() = _state.update { it.copy(confirmHost = null) }

    /** `http://` + non-private host → warn. Private/Tailscale/localhost/https → no warning. */
    val insecureWarning: Boolean get() = _state.value.insecureWarning

    // --- flow ---

    /**
     * Check the typed URL with `GET /api/status` and pick the sign-in mode.
     * Loopback (`auth_required == false`) connects immediately.
     */
    fun checkUrl() {
        val baseUrl = normalizeOrNull(_state.value.url)
        if (baseUrl == null) {
            _state.update { it.copy(error = tr("Enter a valid dashboard URL."), insecureWarning = insecureWarning(_state.value.url)) }
            return
        }
        _state.update { it.copy(url = baseUrl, insecureWarning = insecureWarning(baseUrl), busy = true, error = null) }
        viewModelScope.launch {
            try {
                val status = authSource.status(baseUrl)
                val authRequired = (status["auth_required"] as? JsonPrimitive)?.booleanOrNull == true
                if (!authRequired) {
                    // loopback token scraped fresh on connect; mode = null
                    connect(baseUrl, mode = null)
                } else if (authSource.needsPassword(baseUrl)) {
                    _state.update { it.copy(step = SignInStep.Password, busy = false) }
                } else {
                    _state.update { it.copy(step = SignInStep.Token, busy = false) }
                }
            } catch (e: AuthError) {
                _state.update { it.copy(busy = false, error = messageFor(e)) }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, error = messageFor(AuthError.NotHermes)) }
            }
        }
    }

    /** Password mode → [AuthMode.Password]. */
    fun signInWithPassword() {
        val s = _state.value
        val baseUrl = normalizeOrNull(s.url) ?: run {
            _state.update { it.copy(error = tr("Enter a valid dashboard URL.")) }; return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            connect(baseUrl, AuthMode.Password(user = s.username, pass = s.password))
        }
    }

    /** Token mode → [AuthMode.Token]. */
    fun signInWithToken() {
        val s = _state.value
        val baseUrl = normalizeOrNull(s.url) ?: run {
            _state.update { it.copy(error = tr("Enter a valid dashboard URL.")) }; return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            connect(baseUrl, AuthMode.Token(s.token))
        }
    }

    /** Back to URL entry. */
    fun backToUrl() = _state.update { it.copy(step = SignInStep.Url, error = null, busy = false) }

    /**
     * iOS Remove Dashboard: forget the remembered address and username too,
     * so the fields start empty (only after the caller confirms).
     */
    fun forgetDashboard() {
        // The saved chats and list belong to the dashboard being removed
        // (iOS `wipeOfflineChatCache`, AppState+Dashboards.swift:1092).
        val remembered = credentialStore?.rememberedDashboard()?.baseUrl
        setOf(remembered, _state.value.url)
            .filterNotNull()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .forEach { cache?.wipeDashboard(it) }
        credentialStore?.forgetDashboard()
        _state.update {
            it.copy(
                url = "",
                username = "",
                password = "",
                token = "",
                confirmHost = null,
                error = null,
                insecureWarning = false,
                hasRememberedDashboard = false,
            )
        }
    }

    private suspend fun connect(baseUrl: String, mode: AuthMode?) {
        try {
            // Loopback sign-ins keep no secret, so there is nothing to guard.
            val guarded = mode != null && biometricsAvailable && _state.value.useBiometrics
            connection.signIn(Credentials(baseUrl = baseUrl, mode = mode, profile = "default", requireBiometric = guarded))
            _state.update { it.copy(busy = false, error = null, signedIn = true, hasRememberedDashboard = true) }
        } catch (e: AuthError) {
            _state.update { it.copy(busy = false, error = messageFor(e), signedIn = false) }
        } catch (t: Throwable) {
            _state.update { it.copy(busy = false, error = messageFor(AuthError.NotHermes), signedIn = false) }
        }
    }

    // --- helpers ---

    private fun normalizeOrNull(raw: String): String? =
        try {
            DashboardUrl.normalize(raw.trim())
        } catch (e: IllegalArgumentException) {
            null
        }

    companion object {
        /** User-facing message for each [AuthError]. */
        fun messageFor(e: AuthError): String = when (e) {
            AuthError.BadCredentials -> "Wrong username or password."
            AuthError.RateLimited -> "Too many attempts. Try again shortly."
            AuthError.NotHermes -> "That address isn't a Hermes dashboard."
            is AuthError.Network -> "Couldn't reach that address. Check the URL and your network."
            is AuthError.Server -> "The dashboard returned an error (HTTP ${e.status})."
        }

        /**
         * Insecure-transport warning: `http://` AND host not private. No warning
         * for `https://`, loopback (127/8, localhost), RFC-1918 (10/8,
         * 172.16/12, 192.168/16), Tailscale CGNAT (100.64/10), `*.ts.net`.
         */
        fun insecureWarning(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return false
            val normalized = try {
                DashboardUrl.normalize(trimmed)
            } catch (e: IllegalArgumentException) {
                return false
            }
            val httpUrl = normalized.toHttpUrlOrNull() ?: return false
            if (httpUrl.scheme != "http") return false
            return !isPrivateHost(httpUrl.host)
        }

        fun isPrivateHost(host: String): Boolean {
            val h = host.lowercase().trim().removeSuffix(".")
            if (h.isEmpty()) return false
            if (h == "localhost") return true
            if (h == "::1" || h == "[::1]" || h == "0:0:0:0:0:0:0:1") return true
            // Tailscale MagicDNS
            if (h == "ts.net" || h.endsWith(".ts.net")) return true

            // IPv4 dotted quad?
            val parts = h.split(".")
            if (parts.size == 4 && parts.all { it.toIntOrNull() != null && it.toInt() in 0..255 }) {
                val a = parts[0].toInt()
                val b = parts[1].toInt()
                return a == 127 ||                // 127.0.0.0/8 loopback
                    a == 10 ||                    // 10.0.0.0/8
                    (a == 172 && b in 16..31) ||  // 172.16.0.0/12
                    (a == 192 && b == 168) ||     // 192.168.0.0/16
                    (a == 100 && b in 64..127)    // 100.64.0.0/10 Tailscale
            }
            return false
        }
    }
}
