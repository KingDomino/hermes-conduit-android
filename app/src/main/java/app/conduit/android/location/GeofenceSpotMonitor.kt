package app.conduit.android.location

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Watches shops with Play services geofences (Android's hundred-condition
 * ceiling is [PulseSpotWatcher.CONDITION_LIMIT]): ENTER and EXIT, no
 * expiry, the spot's id as the request id, and a [SpotGeofenceReceiver]
 * PendingIntent. Spots no longer wanted are removed; an empty list removes
 * them all. Without the background permission adding fails and is left for
 * the next sync instead of crashing.
 */
class GeofenceSpotMonitor(private val context: Context) : SpotMonitor {

    private val client by lazy { LocationServices.getGeofencingClient(context) }

    private val pendingIntent: PendingIntent by lazy {
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SpotGeofenceReceiver::class.java),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private var syncedIds: Set<String> = emptySet()
    private var syncedOnce = false

    private val lock = kotlinx.coroutines.sync.Mutex()

    override suspend fun sync(spots: List<PulseSpotState.Spot>) = lock.withLock {
        val wantedIds = spots.map { it.id }.toSet()
        try {
            if (!syncedOnce) {
                // A previous process may have left geofences this one doesn't
                // know: take them all down, then put the wanted ones up.
                client.removeGeofences(pendingIntent).awaitTask()
                syncedIds = emptySet()
                if (spots.isNotEmpty()) client.addGeofences(requestFor(spots), pendingIntent).awaitTask()
                syncedIds = wantedIds
                syncedOnce = true
                return@withLock
            }
            val removed = syncedIds - wantedIds
            if (removed.isNotEmpty()) client.removeGeofences(removed.toList()).awaitTask()
            val added = spots.filter { it.id !in syncedIds }
            if (added.isNotEmpty()) client.addGeofences(requestFor(added), pendingIntent).awaitTask()
            syncedIds = wantedIds
        } catch (e: CancellationException) {
            // Not synced: the next sync tries again.
            throw e
        } catch (e: SecurityException) {
            // No background location (yet): nothing is watched until it is allowed.
        } catch (e: ApiException) {
            // The service refused this set (over the ceiling, say): keep the
            // old sync's books, so the next sync can still remove them.
        }
    }

    private fun requestFor(spots: List<PulseSpotState.Spot>): GeofencingRequest =
        GeofencingRequest.Builder()
            // No initial trigger: being inside when a shop is added isn't an entry.
            .setInitialTrigger(0)
            .addGeofences(
                spots.map { spot ->
                    Geofence.Builder()
                        .setRequestId(spot.id)
                        .setCircularRegion(spot.latitude, spot.longitude, spot.radius.toFloat())
                        .setExpirationDuration(Geofence.NEVER_EXPIRE)
                        .setTransitionTypes(
                            Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT,
                        )
                        .build()
                },
            )
            .build()

    private suspend fun Task<Void>.awaitTask() {
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { cont.resume(Unit) }
            addOnFailureListener { e -> cont.resumeWithException(e) }
        }
    }
}
