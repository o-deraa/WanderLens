package com.deradoesstuff.wanderlens.core.map

import com.deradoesstuff.wanderlens.domain.model.FallbackRegion
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCameraStateTest {

    @Test
    fun defaultCameraShowsTheFallbackRegion() {
        assertEquals(FallbackRegion.SURABAYA, MapCameraState.DEFAULT.target)
        assertEquals(FallbackRegion.DEFAULT_ZOOM, MapCameraState.DEFAULT.zoom, 0.0)
        assertEquals(0.0, MapCameraState.DEFAULT.bearing, 0.0)
        assertEquals(0.0, MapCameraState.DEFAULT.tilt, 0.0)
    }

    @Test
    fun zoomedByClampsToSupportedRange() {
        assertEquals(MapCameraState.MAX_ZOOM, MapCameraState.DEFAULT.zoomedBy(99.0).zoom, 0.0)
        assertEquals(MapCameraState.MIN_ZOOM, MapCameraState.DEFAULT.zoomedBy(-99.0).zoom, 0.0)
        assertEquals(
            FallbackRegion.DEFAULT_ZOOM + 1.0,
            MapCameraState.DEFAULT.zoomedBy(1.0).zoom,
            0.0,
        )
    }

    @Test
    fun facingNorthResetsBearingAndTiltOnly() {
        val tilted = MapCameraState.DEFAULT.copy(bearing = 132.0, tilt = 45.0, zoom = 15.0)

        val north = tilted.facingNorth()

        assertEquals(0.0, north.bearing, 0.0)
        assertEquals(0.0, north.tilt, 0.0)
        assertEquals(15.0, north.zoom, 0.0)
        assertEquals(tilted.target, north.target)
    }

    @Test
    fun ofClampsZoomAndTiltAndWrapsBearing() {
        val camera = MapCameraState.of(
            target = FallbackRegion.SURABAYA,
            zoom = 42.0,
            bearing = -90.0,
            tilt = 120.0,
        )

        assertEquals(MapCameraState.MAX_ZOOM, camera.zoom, 0.0)
        assertEquals(270.0, camera.bearing, 0.0)
        assertEquals(MapCameraState.MAX_TILT, camera.tilt, 0.0)
    }

    @Test
    fun matchesIgnoresSubThousandthEchoFromTheSdk() {
        val echoed = MapCameraState.DEFAULT.copy(zoom = FallbackRegion.DEFAULT_ZOOM + 0.0001)

        assertTrue(MapCameraState.DEFAULT.matches(echoed))
        assertFalse(MapCameraState.DEFAULT.matches(MapCameraState.DEFAULT.zoomedBy(1.0)))
    }

    @Test
    fun matchesRequiresTheSameTarget() {
        val elsewhere = MapCameraState.DEFAULT.copy(target = GeoPoint(-6.2, 106.8))

        assertFalse(MapCameraState.DEFAULT.matches(elsewhere))
    }

    @Test
    fun withBearingChangesOnlyTheBearingAndWrapsIt() {
        val camera = MapCameraState.DEFAULT.copy(zoom = 15.0, tilt = 30.0)

        val rotated = camera.withBearing(370.0)

        assertEquals(10.0, rotated.bearing, 0.0)
        assertEquals(camera.target, rotated.target)
        assertEquals(camera.zoom, rotated.zoom, 0.0)
        assertEquals(camera.tilt, rotated.tilt, 0.0)
    }
}
