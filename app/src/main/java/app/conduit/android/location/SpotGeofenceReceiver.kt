package app.conduit.android.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.conduit.android.ConduitApp
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import kotlinx.coroutines.launch

/**
 * Walking past, woken by the phone coming near (or leaving) a watched shop:
 * hands each transition to the location controller, which takes a fix and
 * reports the shop's name. In a cold process the controller is reached
 * through the application; in a warm one [LocationHooks.spotTransition] is.
 */
class SpotGeofenceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return
        val transition = event.geofenceTransition
        if (transition != Geofence.GEOFENCE_TRANSITION_ENTER &&
            transition != Geofence.GEOFENCE_TRANSITION_EXIT
        ) {
            return
        }
        val entered = transition == Geofence.GEOFENCE_TRANSITION_ENTER
        val atMillis = event.triggeringLocation?.time ?: System.currentTimeMillis()
        val ids = event.triggeringGeofences.orEmpty().mapNotNull { it.requestId }
        if (ids.isEmpty()) return
        val app = context.applicationContext as? ConduitApp ?: return
        val pending = goAsync()
        app.appScope.launch {
            try {
                val hook = LocationHooks.spotTransition
                if (hook != null) {
                    ids.forEach { hook(it, entered, atMillis) }
                } else {
                    // Cold process: source the controller off the application.
                    val controller = app.locationController
                    ids.forEach { controller.spotTransition(it, entered, atMillis).join() }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
