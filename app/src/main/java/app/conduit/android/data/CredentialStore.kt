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

/** Persistence for [Credentials]. */
interface CredentialStore {
    fun save(c: Credentials)
    fun load(): Credentials?
    fun clear()
}

/** Non-persistent in-memory store, used by tests. */
class InMemoryCredentialStore : CredentialStore {
    @Volatile private var creds: Credentials? = null
    override fun save(c: Credentials) { creds = c }
    override fun load(): Credentials? = creds
    override fun clear() { creds = null }
}

/**
 * [CredentialStore] backed by `androidx.security.crypto` EncryptedSharedPreferences.
 * Mode type, token, user and pass are stored as separate keys; no plaintext on disk.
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
        prefs.edit().apply {
            putString(KEY_BASE_URL, c.baseUrl)
            putString(KEY_PROFILE, c.profile)
            // mode type + token or user/pass as separate keys
            when (val m = c.mode) {
                null -> {
                    remove(KEY_MODE_TYPE)
                    remove(KEY_TOKEN)
                    remove(KEY_USER)
                    remove(KEY_PASS)
                }
                is AuthMode.Token -> {
                    putString(KEY_MODE_TYPE, MODE_TOKEN)
                    putString(KEY_TOKEN, m.token)
                    remove(KEY_USER)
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

    override fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "conduit_credentials"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_PROFILE = "profile"
        private const val KEY_MODE_TYPE = "mode_type"
        private const val KEY_TOKEN = "token"
        private const val KEY_USER = "user"
        private const val KEY_PASS = "pass"
        private const val MODE_TOKEN = "token"
        private const val MODE_PASSWORD = "password"
    }
}
