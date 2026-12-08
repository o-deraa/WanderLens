package com.deradoesstuff.wanderlens.domain.model

import kotlin.math.roundToInt

/**
 * Generated single-day itinerary (P5.4–P5.5).
 *
 * All clock times, durations and totals here are computed by the backend from real routing.
 * A null duration means the leg could not be routed — it is never zero and never guessed.
 */

/** One ordered stop with deterministic timing. */
data class ItineraryStop(
    val order: Int,
    val placeId: String,
    val name: String,
    val point: GeoPoint,
    /** Proposed activity. An AI opinion, not a fact about the place. */
    val activity: String = "",
    val visitMinutes: Int = 0,
    /** `user`, `ai` or `default` — so the UI can say where the duration came from. */
    val visitSource: String = "ai",
    val arrivalTime: String? = null,
    val departureTime: String? = null,
    /** Provider facts, carried through unchanged. */
    val openingHours: String? = null,
    val formattedAddress: String = "",
)

/** Travel between two stops. [status] `unavailable` means it could not be routed. */
data class ItineraryLeg(
    val order: Int,
    val fromPlaceId: String,
    val toPlaceId: String,
    val mode: TravelMode,
    val distanceMeters: Double? = null,
    val durationSeconds: Double? = null,
    val isRouted: Boolean = true,
)

data class ItineraryTotals(
    val travelMinutes: Int = 0,
    val visitMinutes: Int = 0,
    val totalMinutes: Int = 0,
    val distanceMeters: Double = 0.0,
    val stopCount: Int = 0,
    val legCount: Int = 0,
    /** Legs that could not be routed, so the totals are a lower bound. */
    val unroutableLegs: Int = 0,
) {
    val isLowerBound: Boolean get() = unroutableLegs > 0
}

/** A requested constraint the plan does not satisfy, stated with numbers. */
data class ScheduleConflict(
    val kind: String,
    val message: String,
)

/** Generation outcome reported by the backend. */
enum class ItineraryStatus { OK, PARTIAL, UNROUTABLE, UNKNOWN }

/**
 * A generated itinerary. This is *proposed* state: it never overwrites the user's draft
 * until the user accepts it.
 */
data class Itinerary(
    val title: String,
    val summary: String = "",
    val stops: List<ItineraryStop> = emptyList(),
    val legs: List<ItineraryLeg> = emptyList(),
    /** Travel from the origin to the first stop. Null when there is no origin. */
    val originLeg: ItineraryLeg? = null,
    val totals: ItineraryTotals = ItineraryTotals(),
    val status: ItineraryStatus = ItineraryStatus.UNKNOWN,
    /** MultiLineString segments in provider order, never artificially joined. */
    val geometry: List<List<GeoPoint>> = emptyList(),
    val grounding: AiGrounding = AiGrounding.UNKNOWN,
    val assumptions: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val conflicts: List<ScheduleConflict> = emptyList(),
    val limitations: List<String> = emptyList(),
    val provider: AiProvider = AiProvider.UNKNOWN,
    val model: String = "",
    val fallbackUsed: Boolean = false,
) {
    val hasRoute: Boolean get() = geometry.isNotEmpty() || legs.any { it.isRouted }
    val isEmpty: Boolean get() = stops.isEmpty()

    /** Waypoints in order, for the map: origin is not included. */
    val routePoints: List<GeoPoint> get() = stops.map { it.point }

    /** Everything the map needs, and nothing it would have to invent. */
    fun toOverlay(): ItineraryOverlay = ItineraryOverlay(
        title = title,
        stops = stops.map { ItineraryMapStop(it.order, it.placeId, it.name, it.point) },
        segments = geometry,
        distanceMeters = totals.distanceMeters,
        travelMinutes = totals.travelMinutes,
        visitMinutes = totals.visitMinutes,
        unroutableLegs = totals.unroutableLegs,
    )
}

/**
 * One destination sent for itinerary generation.
 *
 * [visitMinutes] and [activity] are only ever filled from something the user or the AI already
 * decided; they let a route recalculation keep the existing plan without another model call.
 */
data class ItineraryDestination(
    val place: PlaceRecommendation,
    val visitMinutes: Int? = null,
    val activity: String = "",
)

/** One numbered stop drawn on the map. */
data class ItineraryMapStop(
    val order: Int,
    val placeId: String,
    val name: String,
    val point: GeoPoint,
)

/**
 * A generated itinerary, reduced to what the map can draw.
 *
 * [segments] keeps the provider's MultiLineString split: each entry is one line the provider
 * actually routed, so two legs are never joined by a straight line nobody verified.
 */
data class ItineraryOverlay(
    val title: String = "",
    val stops: List<ItineraryMapStop> = emptyList(),
    val segments: List<List<GeoPoint>> = emptyList(),
    val distanceMeters: Double = 0.0,
    val travelMinutes: Int = 0,
    val visitMinutes: Int = 0,
    /** Legs that could not be routed, so the totals are a lower bound. */
    val unroutableLegs: Int = 0,
) {
    val isEmpty: Boolean get() = stops.isEmpty() && segments.isEmpty()

    /** Every drawn point, used only to fit the camera. */
    val allPoints: List<GeoPoint>
        get() = segments.flatten().ifEmpty { stops.map { it.point } }

    val distanceLabel: String
        get() = when {
            distanceMeters >= 1000.0 ->
                String.format(java.util.Locale.US, "%.1f km", distanceMeters / 1000.0)
            distanceMeters > 0.0 -> "${distanceMeters.roundToInt()} m"
            else -> "distance unknown"
        }

    val travelLabel: String
        get() = if (travelMinutes > 0) "$travelMinutes min travel" else "travel unknown"

    /** True when at least one leg could not be routed. */
    val isLowerBound: Boolean get() = unroutableLegs > 0
}
