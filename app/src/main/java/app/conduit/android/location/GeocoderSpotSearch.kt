package app.conduit.android.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/**
 * Searches Maps for a watch's words (iOS searches Apple Maps through
 * MapKit): Android's [Geocoder] by name around the phone. Results without a
 * name, or beyond half the span from the centre, are dropped.
 */
class GeocoderSpotSearch(private val context: Context) : SpotSearch {

    override suspend fun search(query: String, lat: Double, lon: Double, spanMeters: Double): List<FoundShop> =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext emptyList()
            val geocoder = Geocoder(context, Locale.getDefault())
            // The box half a span across, in degrees (about 111 km a degree).
            val halfSpan = spanMeters / 2
            val deltaLat = halfSpan / 111_320.0
            val deltaLon = deltaLat / max(0.01, abs(cos(Math.toRadians(lat))))
            val lowerLeftLat = (lat - deltaLat).coerceIn(-90.0, 90.0)
            val upperRightLat = (lat + deltaLat).coerceIn(-90.0, 90.0)
            val lowerLeftLon = (lon - deltaLon).coerceAtLeast(-180.0)
            val upperRightLon = (lon + deltaLon).coerceAtMost(180.0)
            val addresses: List<Address> = try {
                if (Build.VERSION.SDK_INT >= 33) {
                    withTimeoutOrNull(10_000) {
                        suspendCancellableCoroutine { cont ->
                            geocoder.getFromLocationName(
                                query, MAX_RESULTS,
                                lowerLeftLat, lowerLeftLon, upperRightLat, upperRightLon,
                                object : Geocoder.GeocodeListener {
                                    override fun onGeocode(addresses: MutableList<Address>) {
                                        cont.resume(addresses.toList())
                                    }

                                    override fun onError(errorMessage: String?) {
                                        cont.resume(emptyList())
                                    }
                                },
                            )
                        }
                    } ?: emptyList()
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocationName(
                        query, MAX_RESULTS,
                        lowerLeftLat, lowerLeftLon, upperRightLat, upperRightLon,
                    ).orEmpty()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            addresses.mapNotNull { address ->
                val name = address.featureName?.takeIf { it.isNotBlank() }
                    ?: address.lineName()
                    ?: return@mapNotNull null
                val distance = LocationGeo.distanceMeters(lat, lon, address.latitude, address.longitude)
                if (distance > halfSpan) return@mapNotNull null
                FoundShop(name, address.latitude, address.longitude)
            }
        }

    private fun Address.lineName(): String? =
        if (maxAddressLineIndex >= 0) getAddressLine(0)?.takeIf { it.isNotBlank() } else null

    companion object {
        private const val MAX_RESULTS = 10
    }
}
