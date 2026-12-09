package app.conduit.android.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * The saved dashboards' JSON (with each one's sign-in) in its own
 * EncryptedSharedPreferences file: nothing readable on disk, like
 * [EncryptedCredentialStore].
 */
class EncryptedRegistryStorage(context: Context) : RegistryStorage {
    private val prefs: SharedPreferences = openOrReset(
        open = {
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                MasterKey.Builder(context, MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ).also { it.all }
        },
        reset = { context.deleteSharedPreferences(PREFS_NAME) },
    )

    override fun read(): String? = prefs.getString(KEY, null)

    override fun write(json: String) {
        prefs.edit().putString(KEY, json).apply()
    }

    private companion object {
        const val PREFS_NAME = "conduit_dashboards"
        const val KEY = "registry"
    }
}
