package com.deradoesstuff.wanderlens.domain.model

import java.util.Locale

/**
 * A geographic coordinate in WGS-84 degrees.
 *
 * Framework-free on purpose: nothing here references the map SDK, so the type can be
 * used by the ViewModel, tests and future data layers alike.
 */
data class GeoPoint(val latitude: Double, val longitude: Double) {

    init {
        require(latitude in MIN_LATITUDE..MAX_LATITUDE) { "Latitude out of range: $latitude" }
        require(longitude in MIN_LONGITUDE..MAX_LONGITUDE) { "Longitude out of range: $longitude" }
    }

    /** Renders the coordinate for display, e.g. `-7.25750, 112.75210`. */
    fun toDisplayString(decimals: Int = DEFAULT_DECIMALS): String {
        val pattern = "%.${decimals.coerceIn(0, MAX_DECIMALS)}f, %.${decimals.coerceIn(0, MAX_DECIMALS)}f"
        return String.format(Locale.US, pattern, latitude, longitude)
    }

    /**
     * Calculates the great-circle distance in meters between this point and [other]
     * using the Haversine formula (P8.2).
     */
    fun distanceMetersTo(other: GeoPoint): Double {
        val earthRadiusMeters = 6_371_000.0
        val dLat = Math.toRadians(other.latitude - latitude)
        val dLon = Math.toRadians(other.longitude - longitude)
        val lat1Rad = Math.toRadians(latitude)
        val lat2Rad = Math.toRadians(other.latitude)

        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.sin(dLon / 2) * Math.sin(dLon / 2) * Math.cos(lat1Rad) * Math.cos(lat2Rad)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        return earthRadiusMeters * c
    }

    companion object {
        const val MIN_LATITUDE = -90.0
        const val MAX_LATITUDE = 90.0
        const val MIN_LONGITUDE = -180.0
        const val MAX_LONGITUDE = 180.0

        private const val DEFAULT_DECIMALS = 5
        private const val MAX_DECIMALS = 10

        /**
         * Builds a point from values that come from outside the app (map SDK callbacks,
         * future location providers). Invalid values are clamped instead of throwing, and
         * NaN is mapped to 0 so a broken platform value can never crash the UI.
         */
        fun clamped(latitude: Double, longitude: Double): GeoPoint = GeoPoint(
            latitude = if (latitude.isNaN()) 0.0 else latitude.coerceIn(MIN_LATITUDE, MAX_LATITUDE),
            longitude = if (longitude.isNaN()) 0.0 else longitude.coerceIn(MIN_LONGITUDE, MAX_LONGITUDE),
        )
    }
}
