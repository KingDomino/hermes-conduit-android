package app.conduit.android.data

import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardUrl
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One saved dashboard (iOS `SavedDashboard`, SavedDashboardRegistry.swift):
 * its address, a name, and the sign-in kept for it. `signedIn == false` is a
 * dashboard Sign Out left in the list: address and username stay, the
 * password / token do not.
 */
@Serializable
data class SavedDashboardEntry(
    val id: String,
    val baseUrl: String,
    /** A name the person typed (Rename); blank means the address names it. */
    val name: String = "",
    val username: String = "",
    val profile: String = "default",
    val signedIn: Boolean = true,
    /** "token", "password" or "" (loopback: the token is read fresh on connect). */
    val modeType: String = "",
    val token: String = "",
    val password: String = "",
    /** Biometric unlock guards this saved sign-in (iOS `requiresFaceID`). */
    val requireBiometric: Boolean = false,
) {
    /** The name the list shows: the typed name, else the address's host. */
    val displayName: String
        get() = name.ifBlank { hostOf(baseUrl) }

    /** The saved sign-in to connect with, or null when Sign Out cleared it. */
    fun credentials(): Credentials? {
        if (!signedIn) return null
        val mode: AuthMode? = when (modeType) {
            "token" -> AuthMode.Token(token)
            "password" -> AuthMode.Password(username, password)
            else -> null
        }
        return Credentials(baseUrl, mode, profile, requireBiometric)
    }

    companion object {
        fun hostOf(baseUrl: String): String {
            val noScheme = baseUrl.trim().substringAfter("://")
            return noScheme.substringBefore('/').ifBlank { baseUrl }
        }
    }
}

@Serializable
data class SavedDashboardRegistryState(
    val schemaVersion: Int = 1,
    val activeId: String? = null,
    val dashboards: List<SavedDashboardEntry> = emptyList(),
)

/** Where the registry's JSON lives (an encrypted blob on the phone; a variable in tests). */
interface RegistryStorage {
    fun read(): String?
    fun write(json: String)
}

class InMemoryRegistryStorage : RegistryStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(json: String) { value = json }
}

/**
 * The saved dashboards (iOS multi-dashboard registry): every dashboard that
 * signed in on this phone with its own sign-in, and which one is active.
 * `activeId` is set when a sign-in is saved or a switch is chosen.
 */
class DashboardRegistry(
    private val storage: RegistryStorage,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Volatile private var state: SavedDashboardRegistryState = load()

    private fun load(): SavedDashboardRegistryState {
        val raw = storage.read() ?: return SavedDashboardRegistryState()
        return try {
            json.decodeFromString(SavedDashboardRegistryState.serializer(), raw)
        } catch (e: Exception) {
            SavedDashboardRegistryState()
        }
    }

    private fun commit(next: SavedDashboardRegistryState) {
        state = next
        storage.write(json.encodeToString(SavedDashboardRegistryState.serializer(), next))
    }

    @Synchronized fun dashboards(): List<SavedDashboardEntry> = state.dashboards

    @Synchronized fun activeId(): String? = state.activeId

    @Synchronized fun active(): SavedDashboardEntry? = state.dashboards.firstOrNull { it.id == state.activeId }

    @Synchronized fun entry(id: String): SavedDashboardEntry? = state.dashboards.firstOrNull { it.id == id }

    /** The entry for an address, however it is spelled (trailing slash, case of the host). */
    @Synchronized fun find(baseUrl: String): SavedDashboardEntry? {
        val key = key(baseUrl)
        return state.dashboards.firstOrNull { key(it.baseUrl) == key }
    }

    /**
     * A sign-in was saved: it belongs to the dashboard at its address (added
     * if new), keeps that dashboard's typed name, and becomes the active one.
     */
    @Synchronized fun upsert(c: Credentials) {
        val existing = find(c.baseUrl)
        val (type, token, user, pass) = when (val m = c.mode) {
            is AuthMode.Token -> listOf("token", m.token, "", "")
            is AuthMode.Password -> listOf("password", "", m.user, m.pass)
            null -> listOf("", "", "", "")
        }
        val entry = SavedDashboardEntry(
            id = existing?.id ?: newId(),
            baseUrl = c.baseUrl,
            name = existing?.name.orEmpty(),
            // Loopback and token sign-ins keep the username last typed here.
            username = user.ifBlank { existing?.username.orEmpty() },
            profile = c.profile,
            signedIn = true,
            modeType = type,
            token = token,
            password = pass,
            requireBiometric = c.requireBiometric,
        )
        commit(
            SavedDashboardRegistryState(
                activeId = entry.id,
                dashboards = if (existing == null) state.dashboards + entry
                else state.dashboards.map { if (it.id == existing.id) entry else it },
            ),
        )
    }

    /** Sign Out: the active dashboard stays listed, without its password or token. */
    @Synchronized fun signOutActive() {
        val id = state.activeId ?: return
        commit(
            state.copy(
                dashboards = state.dashboards.map {
                    if (it.id == id) it.copy(signedIn = false, token = "", password = "", modeType = "") else it
                },
            ),
        )
    }

    /** Remove Dashboard: the active dashboard leaves the list; nothing is active. */
    @Synchronized fun removeActive() {
        val id = state.activeId ?: return
        remove(id)
    }

    @Synchronized fun remove(id: String) {
        commit(
            SavedDashboardRegistryState(
                activeId = if (state.activeId == id) null else state.activeId,
                dashboards = state.dashboards.filterNot { it.id == id },
            ),
        )
    }

    /** Names the dashboard (Rename); a blank name goes back to the address's. */
    @Synchronized fun rename(id: String, name: String) {
        commit(state.copy(dashboards = state.dashboards.map { if (it.id == id) it.copy(name = name.trim()) else it }))
    }

    /** Chooses the active dashboard (a switch, set at intent as iOS does). */
    @Synchronized fun setActive(id: String?) {
        if (id != null && state.dashboards.none { it.id == id }) return
        commit(state.copy(activeId = id))
    }

    /** Whether biometric unlock guards any saved sign-in. */
    @Synchronized fun anyRequiresBiometric(): Boolean = state.dashboards.any { it.signedIn && it.requireBiometric }

    private fun key(baseUrl: String): String = try {
        DashboardUrl.normalize(baseUrl.trim()).trimEnd('/').lowercase()
    } catch (e: IllegalArgumentException) {
        baseUrl.trim().trimEnd('/').lowercase()
    }
}

/**
 * Keeps the registry in step with the one active sign-in: every save, Sign
 * Out and Remove Dashboard on the active store is mirrored, so no caller of
 * [CredentialStore] changes. Switching and Add Dashboard go through [registry].
 */
class RegistryCredentialStore(
    private val inner: CredentialStore,
    val registry: DashboardRegistry,
) : CredentialStore {
    override fun save(c: Credentials) {
        inner.save(c)
        registry.upsert(c)
    }

    override fun load(): Credentials? = inner.load()

    override fun clear() {
        inner.clear()
        registry.signOutActive()
    }

    override fun rememberedDashboard(): RememberedDashboard? = inner.rememberedDashboard()

    override fun forgetDashboard() {
        inner.forgetDashboard()
        registry.removeActive()
    }

    override fun remember(d: RememberedDashboard?) = inner.remember(d)
}
