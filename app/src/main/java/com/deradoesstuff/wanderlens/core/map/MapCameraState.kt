package com.deradoesstuff.wanderlens.core.map

import com.deradoesstuff.wanderlens.domain.model.FallbackRegion
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import kotlin.math.abs

/**
 * Framework-free description of the map viewport.
 *
 * Owned by `ExploreViewModel`; the `MapView` is never stored in state, so this type is the
 * only camera representation that survives configuration changes and process death.
 */
data class MapCameraState(
    val target: GeoPoint,
    val zoom: Double,
    val bearing: Double = 0.0,
    val tilt: Double = 0.0,
) {

    fun zoomedBy(delta: Double): MapCameraState = copy(zoom = (zoom + delta).coerceIn(MIN_ZOOM, MAX_ZOOM))

    /** Points the camera north again and drops the tilt, like a "reset compass" action. */
    fun facingNorth(): MapCameraState = copy(bearing = 0.0, tilt = 0.0)

    /**
     * Changes only the bearing, normalised to `[0, 360)`. Used by heading-follow, which must
     * rotate the map without touching the target, zoom or tilt.
     */
    fun withBearing(bearingDegrees: Double): MapCameraState =
        copy(bearing = normalizeBearing(bearingDegrees))

    /**
     * Moves the camera target to [point], optionally changing zoom (clamped).
     * Used by follow mode and "Locate Me"; bearing and tilt are preserved so the map does not
     * unexpectedly snap north while tracking.
     */
    fun centeredOn(point: GeoPoint, zoom: Double? = null): MapCameraState = copy(
        target = point,
        zoom = (zoom ?: this.zoom).coerceIn(MIN_ZOOM, MAX_ZOOM),
    )

    /**
     * True when [other] describes the same viewport within [tolerance].
     * Used to avoid re-animating the map after the camera echo from the SDK.
     */
    fun matches(other: MapCameraState, tolerance: Double = MATCH_TOLERANCE): Boolean =
        target == other.target &&
            abs(zoom - other.zoom) < tolerance &&
            abs(bearing - other.bearing) < tolerance &&
            abs(tilt - other.tilt) < tolerance

    companion object {
        const val MIN_ZOOM: Double = 2.0
        const val MAX_ZOOM: Double = 18.0
        const val MIN_TILT: Double = 0.0
        const val MAX_TILT: Double = 60.0

        private const val MATCH_TOLERANCE: Double = 1e-3

        /** Fallback viewport (Surabaya). Not a user location — see [FallbackRegion]. */
        val DEFAULT: MapCameraState = MapCameraState(FallbackRegion.SURABAYA, FallbackRegion.DEFAULT_ZOOM)

        /** Builds a camera from values reported by the SDK, clamping zoom/tilt and wrapping bearing. */
        fun of(target: GeoPoint, zoom: Double, bearing: Double = 0.0, tilt: Double = 0.0): MapCameraState =
            MapCameraState(
                target = target,
                zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM),
                bearing = normalizeBearing(bearing),
                tilt = tilt.coerceIn(MIN_TILT, MAX_TILT),
            )

        private fun normalizeBearing(bearing: Double): Double {
            val wrapped = bearing % 360.0
            return if (wrapped < 0.0) wrapped + 360.0 else wrapped
        }
    }
}
