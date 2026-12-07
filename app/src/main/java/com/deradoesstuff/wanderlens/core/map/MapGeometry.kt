package com.deradoesstuff.wanderlens.core.map

import com.deradoesstuff.wanderlens.core.sensor.HeadingMath
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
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

    /**
     * Builds a closed wedge (a "heading cone") starting at [center] and pointing at
     * [headingDegrees], clockwise from north.
     *
     * The returned list is a GeoJSON linear ring: it starts and ends at the user's position, so
     * the cone is attached to the blue dot rather than floating near it. The cone is drawn only
     * from `Heading` values; a GPS movement bearing must never be passed here.
     */
    fun headingCone(
        center: GeoPoint,
        headingDegrees: Float,
        radiusMeters: Double = DEFAULT_HEADING_CONE_RADIUS_METERS,
        halfAngleDegrees: Double = DEFAULT_HEADING_CONE_HALF_ANGLE_DEGREES,
        steps: Int = DEFAULT_HEADING_CONE_STEPS,
    ): List<GeoPoint> {
        require(radiusMeters > 0.0) { "Cone radius must be positive: $radiusMeters" }
        require(halfAngleDegrees > 0.0 && halfAngleDegrees < 180.0) {
            "Half angle must be in (0, 180): $halfAngleDegrees"
        }
        require(steps >= 1) { "A cone needs at least one arc step: $steps" }

        val heading = HeadingMath.normalizeDegrees(headingDegrees).toDouble()
        val ring = ArrayList<GeoPoint>(steps + 2)
        ring.add(center)
        for (index in 0..steps) {
            val bearing = heading - halfAngleDegrees + (2.0 * halfAngleDegrees * index / steps)
            ring.add(destinationPoint(center, radiusMeters, bearing))
        }
        ring.add(center)
        return ring
    }

    /** Great-circle destination from [origin] travelling [distanceMeters] along [bearingDegrees]. */
    fun destinationPoint(
        origin: GeoPoint,
        distanceMeters: Double,
        bearingDegrees: Double,
    ): GeoPoint {
        val angularDistance = distanceMeters / EARTH_RADIUS_METERS
        val bearing = Math.toRadians(bearingDegrees)
        val latitude1 = Math.toRadians(origin.latitude)
        val longitude1 = Math.toRadians(origin.longitude)

        val latitude2 = asin(
            sin(latitude1) * cos(angularDistance) +
                cos(latitude1) * sin(angularDistance) * cos(bearing),
        )
        val longitude2 = longitude1 + atan2(
            sin(bearing) * sin(angularDistance) * cos(latitude1),
            cos(angularDistance) - sin(latitude1) * sin(latitude2),
        )
        return GeoPoint.clamped(
            latitude = Math.toDegrees(latitude2),
            longitude = Math.toDegrees(longitude2),
        )
    }

    /** Visible by default: long enough to read at street zoom, short enough not to imply a route. */
    const val DEFAULT_HEADING_CONE_RADIUS_METERS: Double = 30.0

    /** A 44° wedge is wide enough to see and narrow enough to read as "pointing", not "area". */
    const val DEFAULT_HEADING_CONE_HALF_ANGLE_DEGREES: Double = 22.0

    const val DEFAULT_HEADING_CONE_STEPS: Int = 8

    private const val EARTH_RADIUS_METERS: Double = 6_371_000.0
}
