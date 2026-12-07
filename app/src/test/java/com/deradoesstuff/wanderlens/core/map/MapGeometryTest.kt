package com.deradoesstuff.wanderlens.core.map

import com.deradoesstuff.wanderlens.domain.model.FallbackRegion
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGeometryTest {

    private val center = FallbackRegion.SURABAYA

    @Test
    fun ringIsClosedAndHasOnePointPerSegmentPlusTheRepeat() {
        val ring = MapGeometry.accuracyRing(center, accuracyMeters = 50f, segments = 8)

        assertEquals(9, ring.size)
        assertEquals(ring.first(), ring.last())
    }

    @Test
    fun ringNeedsAtLeastThreeSegments() {
        assertThrows(IllegalArgumentException::class.java) {
            MapGeometry.accuracyRing(center, accuracyMeters = 50f, segments = 2)
        }
    }

    @Test
    fun radiusIsClampedSoTheCircleStaysVisible() {
        val tiny = MapGeometry.accuracyRing(center, accuracyMeters = 0f, segments = 8)
        val clamped = MapGeometry.accuracyRing(
            center,
            accuracyMeters = MapGeometry.MIN_ACCURACY_RADIUS_METERS.toFloat(),
            segments = 8,
        )

        assertEquals(clamped, tiny)
    }

    @Test
    fun latitudeOffsetMatchesTheRequestedRadius() {
        val ring = MapGeometry.accuracyRing(GeoPoint(0.0, 0.0), accuracyMeters = 111.32f, segments = 4)

        val maxLatitude = ring.maxOf { it.latitude }
        // 111.32 m is one thousandth of a degree of latitude.
        assertTrue(abs(maxLatitude - 0.001) < 1e-6)
    }

    @Test
    fun longitudeOffsetGrowsAwayFromTheEquator() {
        val equator = MapGeometry.accuracyRing(GeoPoint(0.0, 0.0), accuracyMeters = 111.32f, segments = 4)
        val highLatitude = MapGeometry.accuracyRing(GeoPoint(60.0, 0.0), accuracyMeters = 111.32f, segments = 4)

        val equatorLon = equator.maxOf { it.longitude }
        val highLon = highLatitude.maxOf { it.longitude }

        // A degree of longitude is shorter at high latitude, so the same radius spans more degrees.
        assertTrue(highLon > equatorLon)
    }

    @Test
    fun polarCenterDoesNotThrow() {
        val ring = MapGeometry.accuracyRing(GeoPoint(89.9999, 10.0), accuracyMeters = 500f)

        assertEquals(MapGeometry.DEFAULT_SEGMENTS + 1, ring.size)
        assertTrue(ring.all { it.latitude in GeoPoint.MIN_LATITUDE..GeoPoint.MAX_LATITUDE })
    }

    @Test
    fun headingConeIsClosedAndAttachedToTheUser() {
        val cone = MapGeometry.headingCone(center, headingDegrees = 0f, steps = 4)

        // Center + five arc points (steps + 1) + repeated center.
        assertEquals(7, cone.size)
        assertEquals(center, cone.first())
        assertEquals(center, cone.last())
    }

    @Test
    fun zeroHeadingPointsNorth() {
        val cone = MapGeometry.headingCone(GeoPoint(0.0, 0.0), headingDegrees = 0f, steps = 4)

        val tip = cone[cone.size / 2]
        assertTrue(tip.latitude > 0.0)
        assertEquals(0.0, tip.longitude, 1e-6)
    }

    @Test
    fun ninetyDegreesPointsEast() {
        val cone = MapGeometry.headingCone(GeoPoint(0.0, 0.0), headingDegrees = 90f, steps = 4)

        val tip = cone[cone.size / 2]
        assertTrue(tip.longitude > 0.0)
        assertEquals(0.0, tip.latitude, 1e-6)
    }

    @Test
    fun headingConeRejectsAnInvalidHalfAngle() {
        assertThrows(IllegalArgumentException::class.java) {
            MapGeometry.headingCone(center, headingDegrees = 0f, halfAngleDegrees = 180.0)
        }
    }

    @Test
    fun destinationPointMovesNorthByTheRequestedDistance() {
        val destination = MapGeometry.destinationPoint(GeoPoint(0.0, 0.0), 111.32, 0.0)

        assertTrue(abs(destination.latitude - 0.001) < 1e-5)
        assertEquals(0.0, destination.longitude, 1e-6)
    }
}
