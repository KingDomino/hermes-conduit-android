package app.conduit.android.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.conduit.android.net.AuthMode

/**
 * Saved sign-in for one dashboard.
 *
 * @param baseUrl dashboard base URL (any accepted form; normalized on use).
 * @param mode auth mode; `null` = loopback token scraped fresh before EVERY connect.
 * @param profile selected profile name (default `"default"`).
 */
data class Credentials(
    val baseUrl: String,
    val mode: AuthMode?,
    val profile: String = "default",
)

/**
 * The dashboard a sign-out keeps (iOS `SavedDashboard`): its address and the
 * username that last signed in here, shown prefilled on the next sign-in and
 * forgotten only by Remove Dashboard.
 */
data class RememberedDashboard(
    val baseUrl: String,
    val username: String = "",
)

/** The username a saved password signs in with; empty for token/loopback sign-ins. */
val Credentials.username: String
    get() = (mode as? AuthMode.Password)?.user.orEmpty()

/** Persistence for [Credentials]. */
interface CredentialStore {
    fun save(c: Credentials)
    fun load(): Credentials?

    /**
     * Ends the saved sign-in (Sign Out), keeping its address and username:
     * iOS clears the password, ticket and cookies but keeps the dashboard
     * entry, so the next sign-in starts filled in.
     */
    fun clear()

    /** The address and username last used, kept through [clear]. */
    fun rememberedDashboard(): RememberedDashboard?

    /** Forgets the dashboard too (iOS Remove Dashboard): nothing is left to prefill. */
    fun forgetDashboard()
}

/** Non-persistent in-memory store, used by tests. */
class InMemoryCredentialStore : CredentialStore {
    @Volatile private var creds: Credentials? = null
    @Volatile private var remembered: RememberedDashboard? = null

    override fun save(c: Credentials) {
        val previous = remembered?.takeIf { it.baseUrl == c.baseUrl }
        creds = c
        // The username belongs to the address it signed in to, as the
        // encrypted store keeps it.
        remembered = RememberedDashboard(c.baseUrl, c.username.ifBlank { previous?.username.orEmpty() })
    }

    override fun load(): Credentials? = creds

    override fun clear() { creds = null }

    override fun rememberedDashboard(): RememberedDashboard? = remembered

    override fun forgetDashboard() {
        creds = null
        remembered = null
    }
}

/**
 * [CredentialStore] backed by `androidx.security.crypto` EncryptedSharedPreferences.
 * Mode type, token, user and pass are stored as separate keys; no plaintext on disk.
 *
 * The address, profile and username are the saved dashboard's metadata (iOS
 * `SavedDashboard`), not its secrets: [clear] ends the sign-in but keeps them
 * so the next one starts filled in, and only [forgetDashboard] deletes them.
 */
class EncryptedCredentialStore(context: Context) : CredentialStore {

    private val prefs = EncryptedSharedPreferences.create(
        context,
        PREFS_NAME,
        MasterKey.Builder(context, MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    override fun save(c: Credentials) {
        val sameDashboard = prefs.getString(KEY_BASE_URL, null) == c.baseUrl
        prefs.edit().apply {
            putString(KEY_BASE_URL, c.baseUrl)
            putString(KEY_PROFILE, c.profile)
            putBoolean(KEY_SIGNED_IN, true)
            // The username belongs to the address it signed in to; another
            // dashboard starts without one.
            if (!sameDashboard) remove(KEY_USER)
            // mode type + token or user/pass as separate keys
            when (val m = c.mode) {
                null -> {
                    remove(KEY_MODE_TYPE)
                    remove(KEY_TOKEN)
                    remove(KEY_PASS)
                }
                is AuthMode.Token -> {
                    putString(KEY_MODE_TYPE, MODE_TOKEN)
                    putString(KEY_TOKEN, m.token)
                    remove(KEY_PASS)
                }
                is AuthMode.Password -> {
                    putString(KEY_MODE_TYPE, MODE_PASSWORD)
                    putString(KEY_USER, m.user)
                    putString(KEY_PASS, m.pass)
                    remove(KEY_TOKEN)
                }
            }
            apply()
        }
    }

    override fun load(): Credentials? {
        if (!isSignedIn()) return null
        val baseUrl = prefs.getString(KEY_BASE_URL, null) ?: return null
        val profile = prefs.getString(KEY_PROFILE, null) ?: "default"
        val mode: AuthMode? = when (prefs.getString(KEY_MODE_TYPE, null)) {
            MODE_TOKEN -> AuthMode.Token(prefs.getString(KEY_TOKEN, null) ?: return null)
            MODE_PASSWORD -> AuthMode.Password(
                user = prefs.getString(KEY_USER, null) ?: return null,
                pass = prefs.getString(KEY_PASS, null) ?: return null,
            )
            else -> null // loopback: scrape token fresh each connect
        }
        return Credentials(baseUrl = baseUrl, mode = mode, profile = profile)
    }

    /** Sign Out: delete the reusable auth, keep the dashboard's address and username. */
    override fun clear() {
        prefs.edit().apply {
            remove(KEY_MODE_TYPE)
            remove(KEY_TOKEN)
            remove(KEY_PASS)
            putBoolean(KEY_SIGNED_IN, false)
            apply()
        }
    }

    override fun rememberedDashboard(): RememberedDashboard? {
        val baseUrl = prefs.getString(KEY_BASE_URL, null) ?: return null
        return RememberedDashboard(baseUrl, prefs.getString(KEY_USER, null).orEmpty())
    }

    /** Remove Dashboard: delete the address and username too. */
    override fun forgetDashboard() {
        prefs.edit().clear().apply()
    }

    /** A store written before the marker existed counts as signed in when it has an address. */
    private fun isSignedIn(): Boolean =
        if (prefs.contains(KEY_SIGNED_IN)) prefs.getBoolean(KEY_SIGNED_IN, false)
        else prefs.contains(KEY_BASE_URL)

    companion object {
        private const val PREFS_NAME = "conduit_credentials"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_PROFILE = "profile"
        private const val KEY_SIGNED_IN = "signed_in"
        private const val KEY_MODE_TYPE = "mode_type"
        private const val KEY_TOKEN = "token"
        private const val KEY_USER = "user"
        private const val KEY_PASS = "pass"
        private const val MODE_TOKEN = "token"
        private const val MODE_PASSWORD = "password"
    }
}
