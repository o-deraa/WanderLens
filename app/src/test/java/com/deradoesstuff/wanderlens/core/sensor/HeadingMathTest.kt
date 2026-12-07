package com.deradoesstuff.wanderlens.core.sensor

import com.deradoesstuff.wanderlens.domain.model.Heading
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadingMathTest {

    private val tolerance = 1e-4f

    // --- Normalisation ----------------------------------------------------------------------

    @Test
    fun normalisesAnglesAboveAFullTurn() {
        assertEquals(10f, HeadingMath.normalizeDegrees(370f), tolerance)
        assertEquals(359f, HeadingMath.normalizeDegrees(719f), tolerance)
    }

    @Test
    fun normalisesNegativeAngles() {
        assertEquals(350f, HeadingMath.normalizeDegrees(-10f), tolerance)
        assertEquals(270f, HeadingMath.normalizeDegrees(-90f), tolerance)
    }

    @Test
    fun aFullTurnIsZero() {
        assertEquals(0f, HeadingMath.normalizeDegrees(360f), tolerance)
        assertEquals(0f, HeadingMath.normalizeDegrees(0f), tolerance)
    }

    @Test
    fun normalisationRejectsNonFiniteAngles() {
        assertThrows(IllegalArgumentException::class.java) {
            HeadingMath.normalizeDegrees(Float.NaN)
        }
    }

    // --- Wraparound -------------------------------------------------------------------------

    @Test
    fun shortestDeltaCrossesNorthForward() {
        assertEquals(20f, HeadingMath.shortestDeltaDegrees(350f, 10f), tolerance)
    }

    @Test
    fun shortestDeltaCrossesNorthBackward() {
        assertEquals(-20f, HeadingMath.shortestDeltaDegrees(10f, 350f), tolerance)
    }

    @Test
    fun shortestDeltaNeverExceedsAHalfTurn() {
        val pairs = listOf(0f to 181f, 90f to 270f, 315f to 45f, 12f to 359f)
        pairs.forEach { (from, to) ->
            val delta = HeadingMath.shortestDeltaDegrees(from, to)
            assertTrue("delta for $from -> $to was $delta", abs(delta) <= 180f)
        }
    }

    @Test
    fun oppositeDirectionsUseThePositiveHalfTurn() {
        assertEquals(180f, HeadingMath.shortestDeltaDegrees(0f, 180f), tolerance)
    }

    // --- Circular mean ----------------------------------------------------------------------

    @Test
    fun circularMeanHandlesTheNorthWraparound() {
        val mean = HeadingMath.circularMeanDegrees(listOf(350f, 10f))

        assertTrue(mean != null)
        assertEquals(0f, HeadingMath.shortestDeltaDegrees(0f, mean!!), tolerance)
    }

    @Test
    fun circularMeanOfAnEmptyListIsNull() {
        assertNull(HeadingMath.circularMeanDegrees(emptyList()))
    }

    @Test
    fun circularMeanOfExactlyOppositeAnglesIsUndefined() {
        assertNull(HeadingMath.circularMeanDegrees(listOf(0f, 180f)))
    }

    // --- Reliability ------------------------------------------------------------------------

    @Test
    fun onlyMediumOrBetterAccuracyIsReliable() {
        assertTrue(HeadingMath.isReliable(HeadingAccuracy.HIGH))
        assertTrue(HeadingMath.isReliable(HeadingAccuracy.MEDIUM))
        assertFalse(HeadingMath.isReliable(HeadingAccuracy.LOW))
        assertFalse(HeadingMath.isReliable(HeadingAccuracy.UNRELIABLE))
        assertFalse(HeadingMath.isReliable(HeadingAccuracy.UNKNOWN))
    }

    // --- Smoothing --------------------------------------------------------------------------

    @Test
    fun smootherStartsAtTheFirstSample() {
        val smoother = CircularHeadingSmoother(smoothingFactor = 0.5f)

        assertEquals(90f, smoother.update(90f), tolerance)
    }

    @Test
    fun smootherMovesPartWayTowardTheNewSample() {
        val smoother = CircularHeadingSmoother(smoothingFactor = 0.5f)
        smoother.update(0f)

        assertEquals(45f, smoother.update(90f), tolerance)
    }

    @Test
    fun smootherTakesTheShortWayAcrossNorth() {
        val smoother = CircularHeadingSmoother(smoothingFactor = 0.5f)
        smoother.update(350f)

        val next = smoother.update(10f)

        // Half of the 20° shortest delta from 350° is 0°, not 180°.
        assertEquals(0f, HeadingMath.shortestDeltaDegrees(0f, next), tolerance)
    }

    @Test
    fun smootherAlwaysReturnsANormalisedAngle() {
        val smoother = CircularHeadingSmoother(smoothingFactor = 0.25f)
        listOf(10f, 350f, 720f, -45f, 181f).forEach { sample ->
            val value = smoother.update(sample)
            assertTrue("value $value out of range", value >= 0f && value < 360f)
        }
    }

    @Test
    fun resetForgetsThePreviousAngle() {
        val smoother = CircularHeadingSmoother(smoothingFactor = 0.5f)
        smoother.update(90f)

        smoother.reset()

        assertEquals(270f, smoother.update(270f), tolerance)
    }

    // --- Heading model ----------------------------------------------------------------------

    @Test
    fun headingNormalisesItsAngle() {
        val heading = Heading.of(
            degreesFromNorth = 450f,
            isTrueNorth = false,
            source = HeadingSource.ROTATION_VECTOR,
        )

        assertEquals(90f, heading.degreesFromNorth, tolerance)
    }

    @Test
    fun headingLabelsTheEightCardinalDirections() {
        fun label(degrees: Float) = Heading.of(
            degreesFromNorth = degrees,
            isTrueNorth = false,
            source = HeadingSource.ROTATION_VECTOR,
        ).cardinalDirection

        assertEquals("N", label(359f))
        assertEquals("NE", label(45f))
        assertEquals("E", label(90f))
        assertEquals("SE", label(135f))
        assertEquals("S", label(180f))
        assertEquals("SW", label(225f))
        assertEquals("W", label(270f))
        assertEquals("NW", label(315f))
    }

    @Test
    fun headingRejectsAnUnnormalisedValue() {
        assertThrows(IllegalArgumentException::class.java) {
            Heading(
                degreesFromNorth = 360f,
                isTrueNorth = false,
                source = HeadingSource.ROTATION_VECTOR,
            )
        }
    }
}
