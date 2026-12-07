package com.deradoesstuff.wanderlens.data.location

import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.deradoesstuff.wanderlens.core.location.LocationAvailability
import com.deradoesstuff.wanderlens.core.location.LocationProvider
import com.deradoesstuff.wanderlens.core.location.LocationUpdate
import com.deradoesstuff.wanderlens.core.permissions.LocationPermissionState
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import com.google.android.gms.location.LocationAvailability as GmsLocationAvailability
import com.google.android.gms.location.LocationResult as GmsLocationResult

/**
 * Foreground Fused Location Provider implementation.
 *
 * Every platform object lives here: the ViewModel only ever sees [LocationUpdate] and
 * [LocationAvailability]. Nothing is logged and nothing is persisted.
 */
class FusedLocationProviderImpl(context: Context) : LocationProvider {

    private val appContext: Context = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    override fun availability(): LocationAvailability {
        val playServices = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext)
        if (playServices != ConnectionResult.SUCCESS) return LocationAvailability.PlayServicesUnavailable
        return if (isSystemLocationEnabled()) {
            LocationAvailability.Available
        } else {
            LocationAvailability.ServicesDisabled
        }
    }

    override fun locationUpdates(): Flow<LocationUpdate> = callbackFlow {
        when (val availability = availability()) {
            LocationAvailability.Available -> Unit
            LocationAvailability.ServicesDisabled -> {
                trySend(LocationUpdate.Failure(SERVICES_DISABLED_MESSAGE))
                close()
                return@callbackFlow
            }

            LocationAvailability.PlayServicesUnavailable -> {
                trySend(LocationUpdate.Failure(PLAY_SERVICES_MESSAGE))
                close()
                return@callbackFlow
            }
        }

        if (!hasForegroundLocationPermission()) {
            trySend(LocationUpdate.Failure(PERMISSION_MESSAGE))
            close()
            return@callbackFlow
        }

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: GmsLocationResult) {
                result.lastLocation?.let { location -> trySend(LocationUpdate.Fix(location.toUserLocation())) }
            }

            override fun onLocationAvailability(availability: GmsLocationAvailability) {
                if (!availability.isLocationAvailable) {
                    trySend(LocationUpdate.Failure(SERVICES_DISABLED_MESSAGE))
                }
            }
        }

        try {
            // An instant fix first so the marker can appear without waiting for a movement update.
            client.lastLocation.addOnSuccessListener { location ->
                if (location != null) trySend(LocationUpdate.Fix(location.toUserLocation()))
            }
            client.requestLocationUpdates(locationRequest(), callback, Looper.getMainLooper())
        } catch (error: SecurityException) {
            // Permission was revoked between the check above and the request.
            trySend(LocationUpdate.Failure(PERMISSION_MESSAGE))
            close()
        } catch (error: IllegalStateException) {
            trySend(LocationUpdate.Failure(error.message ?: GENERIC_MESSAGE))
            close()
        }

        awaitClose { runCatching { client.removeLocationUpdates(callback) } }
    }

    private fun locationRequest(): LocationRequest = LocationRequest.Builder(
        Priority.PRIORITY_HIGH_ACCURACY,
        UPDATE_INTERVAL_MILLIS,
    )
        .setMinUpdateIntervalMillis(MIN_UPDATE_INTERVAL_MILLIS)
        .setMinUpdateDistanceMeters(MIN_UPDATE_DISTANCE_METERS)
        .setWaitForAccurateLocation(false)
        .build()

    private fun isSystemLocationEnabled(): Boolean {
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        }.getOrDefault(false)
    }

    private fun hasForegroundLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            LocationPermissionState.PERMISSION_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            LocationPermissionState.PERMISSION_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun Location.toUserLocation(): UserLocation = UserLocation(
        point = GeoPoint.clamped(latitude, longitude),
        accuracyMeters = if (hasAccuracy()) accuracy.coerceAtLeast(0f) else UserLocation.UNKNOWN_ACCURACY_METERS,
        timestampMillis = time,
        bearingDegrees = if (hasBearing()) bearing else null,
        speedMetersPerSecond = if (hasSpeed()) speed else null,
    )

    private companion object {
        /** Walking-pace updates: responsive enough for a compass-style app, gentle on battery. */
        const val UPDATE_INTERVAL_MILLIS = 5_000L
        const val MIN_UPDATE_INTERVAL_MILLIS = 2_000L
        const val MIN_UPDATE_DISTANCE_METERS = 1f

        const val PERMISSION_MESSAGE = "Location permission is not granted."
        const val SERVICES_DISABLED_MESSAGE = "Location is turned off on this device."
        const val PLAY_SERVICES_MESSAGE = "Google Play Services is unavailable on this device."
        const val GENERIC_MESSAGE = "The location provider is unavailable."
    }
}
