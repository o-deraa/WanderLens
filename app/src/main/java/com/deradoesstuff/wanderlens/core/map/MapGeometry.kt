package com.deradoesstuff.wanderlens.core.map

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure geometry helpers for map overlays.
 *
 * The accuracy circle is generated as a closed ring of [GeoPoint]s rather than with a
 * metres-to-degrees approximation hidden inside the rendering code, so the maths is unit-tested.
 */
object MapGeometry {

    /** Below this the circle would be invisible; the reported radius is honoured above it. */
    const val MIN_ACCURACY_RADIUS_METERS: Double = 5.0

    const val DEFAULT_SEGMENTS: Int = 64

    private const val METERS_PER_DEGREE_LATITUDE: Double = 111_320.0

    /** Guards the longitude scaling near the poles, where `cos(latitude)` approaches zero. */
    private const val MIN_COS_LATITUDE: Double = 1e-6

    /**
     * Builds a closed ring approximating a circle of [accuracyMeters] around [center].
     *
     * The returned list has `segments + 1` points and the first point is repeated last, as
     * GeoJSON linear rings require. Values are clamped to valid coordinates, so a fix near the
     * antimeridian degrades to a clipped ring instead of an exception.
     */
    fun accuracyRing(
        center: GeoPoint,
        accuracyMeters: Float,
        segments: Int = DEFAULT_SEGMENTS,
    ): List<GeoPoint> {
        require(segments >= 3) { "A ring needs at least three segments: $segments" }
        val radius = accuracyMeters.toDouble().coerceAtLeast(MIN_ACCURACY_RADIUS_METERS)
        val latitudeDelta = radius / METERS_PER_DEGREE_LATITUDE
        val longitudeDelta = radius / (
            METERS_PER_DEGREE_LATITUDE *
                cos(Math.toRadians(center.latitude)).coerceAtLeast(MIN_COS_LATITUDE)
            )

        val ring = (0 until segments).map { index ->
            val angle = 2.0 * PI * index / segments
            GeoPoint.clamped(
                latitude = center.latitude + latitudeDelta * sin(angle),
                longitude = center.longitude + longitudeDelta * cos(angle),
            )
        }
        return ring + ring.first()
    }
}
