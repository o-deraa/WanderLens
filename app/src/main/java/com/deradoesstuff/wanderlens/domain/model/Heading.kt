package com.deradoesstuff.wanderlens.domain.model

import com.deradoesstuff.wanderlens.core.sensor.HeadingAccuracy
import com.deradoesstuff.wanderlens.core.sensor.HeadingMath
import com.deradoesstuff.wanderlens.core.sensor.HeadingSource

/**
 * A direction the device is pointing, independent of any sensor framework.
 *
 * This is deliberately **not** [UserLocation.bearingDegrees]: a movement bearing is where the
 * device is *going*, a heading is where it is *pointing*. The compass and the map cone use this
 * type only.
 *
 * [degreesFromNorth] is always normalised to `0.0 <= value < 360.0`, clockwise from north.
 * [isTrueNorth] distinguishes a magnetic reading (no position known) from a true-north reading
 * (magnetic declination applied using a real fix).
 */
data class Heading(
    val degreesFromNorth: Float,
    val isTrueNorth: Boolean,
    val source: HeadingSource,
    val accuracy: HeadingAccuracy = HeadingAccuracy.UNKNOWN,
) {

    init {
        require(degreesFromNorth.isFinite()) { "Heading must be finite: $degreesFromNorth" }
        require(degreesFromNorth >= 0f && degreesFromNorth < FULL_CIRCLE_DEGREES) {
            "Heading must be normalised to [0, 360): $degreesFromNorth"
        }
    }

    /** Eight-point compass label (`N`, `NE`, `E`, …) for a human-readable status line. */
    val cardinalDirection: String
        get() {
            val index = (((degreesFromNorth + CARDINAL_HALF_STEP) / CARDINAL_STEP).toInt()) % CARDINAL_DIRECTIONS.size
            return CARDINAL_DIRECTIONS[index]
        }

    companion object {
        const val FULL_CIRCLE_DEGREES: Float = 360f

        private const val CARDINAL_STEP = 45f
        private const val CARDINAL_HALF_STEP = CARDINAL_STEP / 2f

        private val CARDINAL_DIRECTIONS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

        /**
         * Builds a [Heading], normalising any finite angle. Used by the provider, which receives
         * raw radians converted to degrees and must not throw on an exact `360.0`.
         */
        fun of(
            degreesFromNorth: Float,
            isTrueNorth: Boolean,
            source: HeadingSource,
            accuracy: HeadingAccuracy = HeadingAccuracy.UNKNOWN,
        ): Heading = Heading(
            degreesFromNorth = HeadingMath.normalizeDegrees(degreesFromNorth),
            isTrueNorth = isTrueNorth,
            source = source,
            accuracy = accuracy,
        )
    }
}
