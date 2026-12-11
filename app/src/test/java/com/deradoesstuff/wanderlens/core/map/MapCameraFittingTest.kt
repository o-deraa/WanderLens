package com.deradoesstuff.wanderlens.core.map

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Framing rules for "Fit route".
 *
 * Two defects are pinned here: fitting empty content produced a camera anyway, and a
 * centre-only fit put the route under the overlay that covers the top of the map.
 */
class MapCameraFittingTest {

    private val a = GeoPoint(-7.30, 112.70)
    private val b = GeoPoint(-7.20, 112.80)

    @Test
    fun `no points means no camera`() {
        assertNull(MapCameraState.fitting(emptyList()))
    }

    @Test
    fun `a fit centres on the content and keeps bearing and tilt`() {
        val base = MapCameraState(GeoPoint(0.0, 0.0), 12.0, bearing = 30.0, tilt = 20.0)
        val fitted = MapCameraState.fitting(listOf(a, b), base = base)!!
        assertEquals(-7.25, fitted.target.latitude, 1e-9)
        assertEquals(112.75, fitted.target.longitude, 1e-9)
        // Fitting must not re-orient the map behind the user.
        assertEquals(30.0, fitted.bearing, 1e-9)
        assertEquals(20.0, fitted.tilt, 1e-9)
    }

    @Test
    fun `a top inset pushes the camera north so the content sits lower`() {
        val plain = MapCameraState.fitting(listOf(a, b))!!
        val inset = MapCameraState.fitting(listOf(a, b), topInsetFraction = 0.22)!!
        // Larger latitude = further north: the drawn content moves down the screen.
        assertTrue(inset.target.latitude > plain.target.latitude)
        assertEquals(plain.target.longitude, inset.target.longitude, 1e-9)
    }

    @Test
    fun `a six kilometre route is framed at a usable zoom`() {
        // The regression: the old coarse table gave 12.0 for this span, drawing the route as a
        // tiny squiggle in the middle of the map.
        val zoom = MapCameraState.zoomForSpan(0.054)
        assertTrue("expected ~13.5, got $zoom", zoom > 13.0)
        assertTrue("expected ~13.5, got $zoom", zoom < 14.5)
    }

    @Test
    fun `zoom grows as the span shrinks`() {
        val wide = MapCameraState.fitting(listOf(GeoPoint(-8.0, 112.0), GeoPoint(-6.0, 114.0)))!!
        val narrow = MapCameraState.fitting(listOf(GeoPoint(-7.26, 112.75), GeoPoint(-7.25, 112.76)))!!
        assertTrue(narrow.zoom > wide.zoom)
    }

    @Test
    fun `zoom stays inside the map's own limits`() {
        val tiny = MapCameraState.fitting(listOf(GeoPoint(-7.2575, 112.7521), GeoPoint(-7.2575, 112.7521)))!!
        assertTrue(tiny.zoom in MapCameraState.MIN_ZOOM..MapCameraState.MAX_ZOOM)
    }
}
