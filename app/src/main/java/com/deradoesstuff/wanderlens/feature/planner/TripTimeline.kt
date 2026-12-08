package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.TravelMode

/**
 * One row of the trip timeline: a stop, the travel into it, and its timing.
 *
 * Travel and visiting are kept in separate fields on purpose. A timeline that merged them
 * would let "45 minutes" mean either "walk there" or "stay there", which is exactly the
 * ambiguity this surface exists to avoid.
 */
data class TripTimelineRow(
    val order: Int,
    val placeId: String,
    val name: String,
    val activity: String = "",
    val formattedAddress: String = "",
    val openingHours: String? = null,
    val arrivalTime: String? = null,
    val departureTime: String? = null,
    val visitMinutes: Int = 0,
    /** `user`, `ai` or `default`, so a suggested stay is never shown as the user's choice. */
    val visitSource: String = "ai",
    /** Travel into this stop. Null on the first stop when there is no origin. */
    val travelMinutes: Int? = null,
    val travelDistanceMeters: Double? = null,
    /** False when the leg exists but could not be routed, so the duration is unknown. */
    val travelKnown: Boolean = true,
    val mode: TravelMode = TravelMode.WALK,
) {
    val visitLabel: String get() = "$visitMinutes min visit"

    val visitSourceLabel: String
        get() = when (visitSource) {
            "user" -> "you set this"
            "ai" -> "suggested stay"
            else -> "default stay"
        }

    val travelLabel: String
        get() = when {
            travelMinutes != null && travelDistanceMeters != null ->
                "$travelMinutes min ${mode.label.lowercase()} · ${distanceLabel(travelDistanceMeters)}"
            travelMinutes != null -> "$travelMinutes min ${mode.label.lowercase()}"
            travelKnown -> "travel time unknown"
            else -> "route unavailable"
        }
}

internal fun distanceLabel(meters: Double): String = if (meters >= 1000.0) {
    String.format(java.util.Locale.US, "%.1f km", meters / 1000.0)
} else {
    "${Math.round(meters)} m"
}

/**
 * Merge the generated itinerary with the local preview.
 *
 * Names, activities and provider facts always come from the itinerary. Clock times and visit
 * lengths prefer the preview, because that is what a visit-duration or departure-time edit
 * recomputed locally — without spending an AI or routing call.
 */
fun buildTripTimeline(
    itinerary: Itinerary,
    preview: LocalSchedulePreview?,
): List<TripTimelineRow> {
    val byId = preview?.entries?.associateBy { it.placeId }.orEmpty()
    return itinerary.stops.mapIndexed { index, stop ->
        val entry = byId[stop.placeId]
        val leg = itinerary.legs.firstOrNull { it.toPlaceId == stop.placeId }
        val originLeg = itinerary.originLeg?.takeIf { index == 0 && it.toPlaceId == stop.placeId }
        val travelMinutes = entry?.travelMinutesIn
            ?: (originLeg ?: leg)?.durationSeconds?.let { Math.round(it / 60.0).toInt() }
        TripTimelineRow(
            order = stop.order,
            placeId = stop.placeId,
            name = stop.name,
            activity = stop.activity,
            formattedAddress = stop.formattedAddress,
            openingHours = stop.openingHours,
            // An entry exists only when the schedule was recomputed locally, and then its
            // value wins: showing the old time next to the new visit length would be a lie.
            arrivalTime = if (entry != null) entry.arrivalTime else stop.arrivalTime,
            departureTime = if (entry != null) entry.departureTime else stop.departureTime,
            visitMinutes = entry?.visitMinutes ?: stop.visitMinutes,
            visitSource = stop.visitSource,
            travelMinutes = travelMinutes,
            travelDistanceMeters = (originLeg ?: leg)?.distanceMeters,
            travelKnown = leg == null && originLeg == null ||
                travelMinutes != null ||
                (originLeg ?: leg)?.isRouted == true,
            mode = (originLeg ?: leg)?.mode ?: TravelMode.WALK,
        )
    }
}
