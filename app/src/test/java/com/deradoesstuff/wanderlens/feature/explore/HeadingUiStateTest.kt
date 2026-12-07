package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.sensor.HeadingAccuracy
import com.deradoesstuff.wanderlens.core.sensor.HeadingAvailability
import com.deradoesstuff.wanderlens.core.sensor.HeadingSource
import com.deradoesstuff.wanderlens.domain.model.Heading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadingUiStateTest {

    private fun heading(
        degrees: Float = 90f,
        isTrueNorth: Boolean = false,
        accuracy: HeadingAccuracy = HeadingAccuracy.HIGH,
    ) = Heading(
        degreesFromNorth = degrees,
        isTrueNorth = isTrueNorth,
        source = HeadingSource.ROTATION_VECTOR,
        accuracy = accuracy,
    )

    @Test
    fun defaultStateHasNoCompass() {
        val state = HeadingUiState()

        assertFalse(state.hasHeading)
        assertFalse(state.isReliable)
        assertEquals(HeadingAvailability.UNAVAILABLE, state.availability)
    }

    @Test
    fun availabilityWithoutAReadingCannotBeDrawn() {
        val state = HeadingUiState(availability = HeadingAvailability.AVAILABLE)

        assertFalse(state.hasHeading)
    }

    @Test
    fun aReadingWithHighAccuracyIsReliable() {
        val state = HeadingUiState(
            availability = HeadingAvailability.AVAILABLE,
            heading = heading(accuracy = HeadingAccuracy.HIGH),
            accuracy = HeadingAccuracy.HIGH,
        )

        assertTrue(state.hasHeading)
        assertTrue(state.isReliable)
    }

    @Test
    fun aLowAccuracyReadingIsDrawnButNotReliable() {
        val state = HeadingUiState(
            availability = HeadingAvailability.AVAILABLE,
            heading = heading(accuracy = HeadingAccuracy.LOW),
            accuracy = HeadingAccuracy.LOW,
        )

        assertTrue(state.hasHeading)
        assertFalse(state.isReliable)
        assertTrue(state.summaryText().contains("low accuracy"))
    }

    @Test
    fun summaryNamesMagneticNorthWhenNoFixIsKnown() {
        val state = HeadingUiState(
            availability = HeadingAvailability.AVAILABLE,
            heading = heading(degrees = 90f, isTrueNorth = false),
            accuracy = HeadingAccuracy.HIGH,
            isTrueNorth = false,
        )

        val summary = state.summaryText()

        assertTrue(summary.contains("90°"))
        assertTrue(summary.contains("E"))
        assertTrue(summary.contains("magnetic north"))
    }

    @Test
    fun summaryNamesTrueNorthOnceDeclinationIsApplied() {
        val state = HeadingUiState(
            availability = HeadingAvailability.AVAILABLE,
            heading = heading(degrees = 225f, isTrueNorth = true),
            accuracy = HeadingAccuracy.HIGH,
            isTrueNorth = true,
        )

        val summary = state.summaryText()

        assertTrue(summary.contains("225°"))
        assertTrue(summary.contains("SW"))
        assertTrue(summary.contains("true north"))
    }

    @Test
    fun unavailableSummarySaysSoInsteadOfInventingADirection() {
        val summary = HeadingUiState.unavailable().summaryText()

        assertTrue(summary.contains("unavailable"))
    }
}
