package com.deradoesstuff.wanderlens.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GeoPointTest {

    @Test
    fun displayStringUsesFixedDecimalsWithLocaleIndependentSeparator() {
        assertEquals("-7.25750, 112.75210", FallbackRegion.SURABAYA.toDisplayString())
    }

    @Test
    fun displayStringHonoursRequestedPrecision() {
        assertEquals("-7.26, 112.75", FallbackRegion.SURABAYA.toDisplayString(decimals = 2))
        assertEquals("0, 0", GeoPoint(0.0, 0.0).toDisplayString(decimals = 0))
    }

    @Test
    fun equalityIsValueBased() {
        assertEquals(GeoPoint(1.5, 2.5), GeoPoint(1.5, 2.5))
        assertNotEquals(GeoPoint(1.5, 2.5), GeoPoint(1.5, 2.6))
    }

    @Test
    fun rejectsOutOfRangeCoordinates() {
        assertThrows(IllegalArgumentException::class.java) { GeoPoint(90.1, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { GeoPoint(0.0, -180.1) }
    }

    @Test
    fun clampedLimitsToValidRanges() {
        assertEquals(GeoPoint(90.0, 180.0), GeoPoint.clamped(95.0, 200.0))
        assertEquals(GeoPoint(-90.0, -180.0), GeoPoint.clamped(-95.0, -200.0))
    }

    @Test
    fun clampedKeepsValidValuesAndReplacesNaN() {
        assertEquals(GeoPoint(-7.2575, 112.7521), GeoPoint.clamped(-7.2575, 112.7521))
        assertEquals(GeoPoint(0.0, 0.0), GeoPoint.clamped(Double.NaN, Double.NaN))
    }

    @Test
    fun fallbackRegionIsSurabayaAtCityZoom() {
        assertEquals(GeoPoint(-7.2575, 112.7521), FallbackRegion.SURABAYA)
        assertEquals(12.0, FallbackRegion.DEFAULT_ZOOM, 0.0)
    }
}
