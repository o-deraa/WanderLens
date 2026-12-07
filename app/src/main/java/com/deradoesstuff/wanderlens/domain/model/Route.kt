package com.deradoesstuff.wanderlens.domain.model

import kotlin.math.roundToInt

data class RouteWaypoint(
    val point: GeoPoint,
    val label: String,
)

data class RouteLeg(
    val distanceMeters: Double,
    val durationSeconds: Double,
) {
    val distanceLabel: String
        get() = if (distanceMeters >= 1000.0) {
            String.format(java.util.Locale.US, "%.1f km", distanceMeters / 1000.0)
        } else {
            "${distanceMeters.roundToInt()} m"
        }

    val durationLabel: String
        get() {
            val mins = (durationSeconds / 60.0).roundToInt()
            return if (mins >= 60) {
                val hours = mins / 60
                val remainMins = mins % 60
                if (remainMins > 0) "$hours hr $remainMins min" else "$hours hr"
            } else {
                "$mins min"
            }
        }
}

data class Route(
    val geometry: List<GeoPoint>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val legs: List<RouteLeg>,
    val waypoints: List<RouteWaypoint>,
    val travelMode: TravelMode,
) {
    val totalDistanceLabel: String
        get() = if (distanceMeters >= 1000.0) {
            String.format(java.util.Locale.US, "%.1f km", distanceMeters / 1000.0)
        } else {
            "${distanceMeters.roundToInt()} m"
        }

    val totalDurationLabel: String
        get() {
            val mins = (durationSeconds / 60.0).roundToInt()
            return if (mins >= 60) {
                val hours = mins / 60
                val remainMins = mins % 60
                if (remainMins > 0) "$hours hr $remainMins min" else "$hours hr"
            } else {
                "$mins min"
            }
        }
}
