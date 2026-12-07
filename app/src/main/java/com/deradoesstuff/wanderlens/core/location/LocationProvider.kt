package com.deradoesstuff.wanderlens.core.location

import com.deradoesstuff.wanderlens.domain.model.UserLocation
import kotlinx.coroutines.flow.Flow

/**
 * Whether the platform is currently able to produce location fixes.
 *
 * These are deliberately distinct from the permission state: permission can be granted while
 * the system location switch is off, and Play Services can be missing on some emulator images.
 */
sealed interface LocationAvailability {
    data object Available : LocationAvailability
    data object ServicesDisabled : LocationAvailability
    data object PlayServicesUnavailable : LocationAvailability
}

/** One element of [LocationProvider.locationUpdates]. */
sealed interface LocationUpdate {
    data class Fix(val location: UserLocation) : LocationUpdate
    /** A recoverable provider problem (permission revoked mid-stream, Play Services error, ...). */
    data class Failure(val message: String) : LocationUpdate
}

/**
 * Foreground location source.
 *
 * Implementations own every platform object (`FusedLocationProviderClient`, `LocationCallback`,
 * `Looper`); nothing SDK-specific escapes this interface. The flow is cold: collecting it starts
 * updates and cancelling collection stops them, so "stop tracking when Explore is inactive" is a
 * natural consequence of the coroutine scope ending.
 *
 * Foreground only — no background location, no persistent history.
 */
interface LocationProvider {

    /** Current platform readiness. Cheap enough to call on every resume. */
    fun availability(): LocationAvailability

    /** Cold flow of fixes. Must not throw when permission is missing; report a [LocationUpdate.Failure] instead. */
    fun locationUpdates(): Flow<LocationUpdate>
}
