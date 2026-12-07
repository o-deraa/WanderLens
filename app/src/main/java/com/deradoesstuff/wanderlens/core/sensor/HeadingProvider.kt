package com.deradoesstuff.wanderlens.core.sensor

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Heading
import kotlinx.coroutines.flow.Flow

/**
 * Device-orientation source.
 *
 * Implementations own every platform object (`SensorManager`, `SensorEventListener`); nothing
 * sensor-specific escapes this interface. The flow is cold: collecting it registers the
 * listener, cancelling collection unregisters it, so "no listener while Explore is closed" is a
 * natural consequence of the coroutine scope ending.
 *
 * Readings are **magnetic** (`isTrueNorth = false`). Applying magnetic declination is the
 * ViewModel's job, because it needs a real position, and the provider must not pretend to know
 * one.
 */
interface HeadingProvider {

    /** Cheap availability check, safe to call before collecting. */
    fun availability(): HeadingAvailability

    /** Cold flow of headings. Never throws when no sensor exists; it simply completes. */
    fun headings(): Flow<Heading>
}

/**
 * Magnetic declination for a position and time.
 *
 * Abstracted so the ViewModel can apply true-north correction without touching
 * `GeomagneticField`, and so tests can supply a fixed declination.
 */
fun interface MagneticDeclinationProvider {
    /** Declination in degrees (east positive) for [point] at [timestampMillis]. */
    fun declinationDegrees(point: GeoPoint, timestampMillis: Long): Float
}
