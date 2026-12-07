package com.deradoesstuff.wanderlens.core.location

import com.deradoesstuff.wanderlens.domain.model.UserLocation

/**
 * Pure rules that decide whether a fix may be shown, followed or used to move the camera.
 *
 * Kept free of Android types so the thresholds are unit-tested rather than tuned by feel.
 */
object LocationPolicy {

    /** A fix older than this is shown as "last known" and never followed. */
    const val STALE_AFTER_MILLIS: Long = 10 * 60 * 1000L

    /** A fix must be at least this accurate before it may move the camera on its own. */
    const val SUITABLE_ACCURACY_METERS: Float = 1_000f

    /** How old [location] is at [nowMillis]. Never negative, even if the clock moved backwards. */
    fun ageMillis(location: UserLocation, nowMillis: Long): Long =
        (nowMillis - location.timestampMillis).coerceAtLeast(0L)

    fun isStale(location: UserLocation, nowMillis: Long): Boolean =
        ageMillis(location, nowMillis) > STALE_AFTER_MILLIS

    /**
     * True when the fix is fresh *and* accurate enough to justify an automatic camera move.
     * A coarse, hours-old last-known fix must never teleport the map.
     */
    fun isSuitableForCentering(location: UserLocation, nowMillis: Long): Boolean =
        !isStale(location, nowMillis) && location.accuracyMeters <= SUITABLE_ACCURACY_METERS
}
