package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.sensor.HeadingAccuracy
import com.deradoesstuff.wanderlens.core.sensor.HeadingAvailability
import com.deradoesstuff.wanderlens.core.sensor.HeadingMath
import com.deradoesstuff.wanderlens.domain.model.Heading
import kotlin.math.roundToInt

/**
 * Everything the Explore screen needs to know about device orientation.
 *
 * Kept separate from [LocationUiState] on purpose: a heading is a direction, a location is a
 * position, and a GPS bearing is a movement direction. None may stand in for another.
 */
data class HeadingUiState(
    val availability: HeadingAvailability = HeadingAvailability.UNAVAILABLE,
    val heading: Heading? = null,
    val accuracy: HeadingAccuracy = HeadingAccuracy.UNKNOWN,
    val isTrueNorth: Boolean = false,
    val message: String? = null,
) {

    /** A heading can be drawn only when the sensor exists *and* has produced a reading. */
    val hasHeading: Boolean
        get() = (availability == HeadingAvailability.AVAILABLE) && (heading != null)

    /** Medium or better; low/unreliable readings still display but are labelled. */
    val isReliable: Boolean
        get() = hasHeading && HeadingMath.isReliable(accuracy)

    /**
     * One-line status for the bottom sheet, explicitly naming magnetic vs true north so the app
     * never implies a precision it does not have.
     */
    fun summaryText(): String {
        if (availability == HeadingAvailability.UNAVAILABLE) {
            return "Compass unavailable on this device"
        }
        val current = heading ?: return "Waiting for the compass"
        val north = if (isTrueNorth) "true north" else "magnetic north"
        val reliability = if (isReliable) "" else " · low accuracy"
        return "Compass ${current.degreesFromNorth.roundToInt()}° ${current.cardinalDirection} · $north$reliability"
    }

    companion object {
        const val UNAVAILABLE_MESSAGE: String = "This device has no compass sensor."
        const val LOW_ACCURACY_MESSAGE: String =
            "Compass accuracy is low. Move away from metal or recalibrate."

        fun unavailable(message: String = UNAVAILABLE_MESSAGE): HeadingUiState =
            HeadingUiState(availability = HeadingAvailability.UNAVAILABLE, message = message)
    }
}
