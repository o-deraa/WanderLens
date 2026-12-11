package com.deradoesstuff.wanderlens.core.map

import com.deradoesstuff.wanderlens.domain.model.FallbackRegion
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import kotlin.math.abs
import kotlin.math.log2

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

        /**
         * Viewport that shows every point in [points], or `null` when there is nothing to fit.
         *
         * Zoom is chosen from the geographic span rather than from a fixed level, so a short
         * city walk and a long day trip are both framed without the caller guessing. Bearing
         * and tilt are untouched: fitting must not re-orient the map behind the user.
         */
        fun fitting(
            points: List<GeoPoint>,
            base: MapCameraState = DEFAULT,
            /**
             * Fraction of the span to push the camera north by, so the content lands lower on
             * screen and stays clear of the overlay that covers the top of the map (the route
             * card and the search row). 0 keeps the geometric centre.
             */
            topInsetFraction: Double = 0.0,
        ): MapCameraState? {
            if (points.isEmpty()) return null
            val minLat = points.minOf { it.latitude }
            val maxLat = points.maxOf { it.latitude }
            val minLon = points.minOf { it.longitude }
            val maxLon = points.maxOf { it.longitude }
            val span = maxOf(maxLat - minLat, maxLon - minLon)
            // Moving the camera north moves the drawn content down in the viewport.
            val center = GeoPoint(
                latitude = (minLat + maxLat) / 2.0 + span * topInsetFraction,
                longitude = (minLon + maxLon) / 2.0,
            )
            return base.copy(
                target = center,
                zoom = zoomForSpan(span).coerceIn(MIN_ZOOM, MAX_ZOOM),
            )
        }

        /**
         * Zoom at which [spanDegrees] fills the usable width of the map.
         *
         * This used to be a coarse lookup table, which under-zoomed badly: a 6 km route needs
         * about 13.5, and the table said 12, so the whole route rendered as a tiny squiggle in
         * the middle of the map — and re-fitting it produced the identical camera, which is why
         * "Fit route" appeared to do nothing. Computed from the Web Mercator tile size instead.
         *
         * [REFERENCE_WIDTH_PX] is an approximation of the visible map width: the ViewModel does
         * not know the viewport, and being off by a factor of two in width only changes the zoom
         * by one level. ponytail: fixed assumption, upgrade to the measured width if a route ever
         * looks off by more than a zoom level.
         */
        internal fun zoomForSpan(spanDegrees: Double): Double {
            val span = spanDegrees.coerceAtLeast(1e-5)
            return (log2(360.0 * REFERENCE_WIDTH_PX / (span * TILE_PX)))
                .coerceIn(MIN_ZOOM, MAX_ZOOM)
        }

        /** ~visible map width in device pixels, and MapLibre's tile size. */
        private const val REFERENCE_WIDTH_PX = 900.0
        private const val TILE_PX = 512.0

        private fun normalizeBearing(bearing: Double): Double {
            val wrapped = bearing % 360.0
            return if (wrapped < 0.0) wrapped + 360.0 else wrapped
        }
    }
}
