package app.conduit.android.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.conduit.android.net.AuthMode
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore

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
    /** Biometric / device credential unlocks this saved sign-in at launch (iOS `requiresFaceID`). */
    val requireBiometric: Boolean = false,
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

    /**
     * Fills the next sign-in screen with this dashboard (a saved dashboard
     * that needs a sign-in) or with nothing (`null`, Add Dashboard), without
     * touching any saved sign-in other than the active one's address.
     */
    fun remember(d: RememberedDashboard?)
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

    override fun remember(d: RememberedDashboard?) {
        creds = null
        remembered = d
    }
}

/**
 * Runs [open] until it succeeds: once more before [reset], and again after it.
 *
 * A saved sign-in must survive a transient failure, so an unreadable store is
 * only wiped when opening fails twice in a row. A failure after the reset is
 * real (the Keystore is unusable) and propagates.
 */
internal fun <T> openOrReset(open: () -> T, reset: () -> Unit): T {
    repeat(2) {
        try {
            return open()
        } catch (e: Exception) {
            // Transient until the retry fails too: reset below and try again.
        }
    }
    reset()
    return open()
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

    private val prefs = openOrReset(
        open = { open(context) },
        reset = {
            // Android backup restored the prefs without its Keystore key, or
            // the keyset is corrupt: neither file can ever be read again.
            context.deleteSharedPreferences(PREFS_NAME)
            deleteMasterKey()
        },
    )

    /**
     * Opens the encrypted store and proves its values decrypt now (`all`), not
     * on the first save: EncryptedSharedPreferences.create alone does not read
     * the keyset's data.
     */
    private fun open(context: Context): SharedPreferences {
        val prefs = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            MasterKey.Builder(context, MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        prefs.all
        return prefs
    }

    /** Deletes the alias the wiped store was encrypted with, so no orphan key is left. */
    private fun deleteMasterKey() {
        try {
            KeyStore.getInstance(ANDROID_KEY_STORE).apply {
                load(null)
                deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
        } catch (e: GeneralSecurityException) {
            // Nothing to delete; the store is already gone.
        } catch (e: IOException) {
            // Same.
        }
    }

    override fun save(c: Credentials) {
        val sameDashboard = prefs.getString(KEY_BASE_URL, null) == c.baseUrl
        prefs.edit().apply {
            putString(KEY_BASE_URL, c.baseUrl)
            putString(KEY_PROFILE, c.profile)
            putBoolean(KEY_SIGNED_IN, true)
            putBoolean(KEY_BIOMETRIC, c.requireBiometric)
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
        return Credentials(
            baseUrl = baseUrl,
            mode = mode,
            profile = profile,
            requireBiometric = prefs.getBoolean(KEY_BIOMETRIC, false),
        )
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

    override fun remember(d: RememberedDashboard?) {
        prefs.edit().apply {
            remove(KEY_MODE_TYPE)
            remove(KEY_TOKEN)
            remove(KEY_PASS)
            putBoolean(KEY_SIGNED_IN, false)
            if (d == null || d.baseUrl.isBlank()) {
                remove(KEY_BASE_URL)
                remove(KEY_USER)
            } else {
                putString(KEY_BASE_URL, d.baseUrl)
                putString(KEY_USER, d.username)
            }
            apply()
        }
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
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_PROFILE = "profile"
        private const val KEY_SIGNED_IN = "signed_in"
        private const val KEY_MODE_TYPE = "mode_type"
        private const val KEY_TOKEN = "token"
        private const val KEY_USER = "user"
        private const val KEY_PASS = "pass"
        private const val KEY_BIOMETRIC = "require_biometric"
        private const val MODE_TOKEN = "token"
        private const val MODE_PASSWORD = "password"
    }
}
