package app.conduit.android.data

import android.content.Context
import java.util.UUID

/**
 * This device's own installation id for the plugin's `present/exchange`: the
 * id names the device in the host's store, and it must be a plain id
 * (`^[A-Za-z0-9_-]{8,64}$`, plugin `present_store.py:162`). iOS makes one with
 * `UUID().uuidString` and keeps it in UserDefaults
 * (`Conduit/Services/AgentSettings.swift:268-273`); this keeps it in the
 * device's own preferences, shared by every profile it signs in to.
 */
object InstallationId {

    /** The shape the host accepts (plugin `present_store.py:_INSTALLATION`). */
    private val SHAPE = Regex("^[A-Za-z0-9_-]{8,64}$")

    /** A fresh id, as iOS makes one with `UUID().uuidString`. */
    fun make(): String = UUID.randomUUID().toString()

    /**
     * [stored] when it is an id the host accepts; a fresh id handed to [save]
     * and returned when it is missing or unusable (an old store, a hand-edited
     * value), so a kept id is always one the host takes.
     */
    fun keep(stored: String?, save: (String) -> Unit): String {
        if (stored != null && SHAPE.matches(stored)) return stored
        val made = make()
        save(made)
        return made
    }

    /** The id this device keeps. */
    fun of(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return keep(prefs.getString(KEY_ID, null)) { prefs.edit().putString(KEY_ID, it).apply() }
    }

    private const val PREFS_NAME = "conduit_device"
    private const val KEY_ID = "installation_id"
}
