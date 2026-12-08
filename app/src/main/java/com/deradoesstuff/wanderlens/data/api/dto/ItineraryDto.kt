package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire contracts for `POST /api/v1/ai/itinerary` (P5.4–P5.5).
 *
 * Every duration and clock time here is computed by the backend from real routing, not by
 * the model. A null duration means the leg could not be routed — never zero.
 */

@Serializable
data class DestinationInputDto(
    @SerialName("place_id") val placeId: String,
    @SerialName("name") val name: String = "",
    @SerialName("point") val point: GeoPointDto,
    /** `provider` = a tool returned it; `claimed` = client-supplied coordinates. */
    @SerialName("origin") val origin: String = "claimed",
    @SerialName("visit_minutes") val visitMinutes: Int? = null,
    /** Activity suggested earlier and echoed back, so a route refresh keeps it. */
    @SerialName("activity") val activity: String = "",
    @SerialName("opening_hours") val openingHours: String? = null,
    @SerialName("formatted_address") val formattedAddress: String = "",
)

@Serializable
data class ItineraryRequestDto(
    @SerialName("prompt") val prompt: String,
    @SerialName("origin") val origin: GeoPointDto? = null,
    @SerialName("origin_label") val originLabel: String? = null,
    @SerialName("destinations") val destinations: List<DestinationInputDto> = emptyList(),
    @SerialName("departure_time") val departureTime: String? = null,
    @SerialName("available_minutes") val availableMinutes: Int? = null,
    @SerialName("transport") val transport: String? = null,
    @SerialName("budget_amount") val budgetAmount: Double? = null,
    @SerialName("budget_currency") val budgetCurrency: String? = null,
    @SerialName("activities") val activities: List<String> = emptyList(),
    @SerialName("preferences") val preferences: List<String> = emptyList(),
    @SerialName("language") val language: String? = null,
    /** Replacing user-pinned destinations requires this to be true. */
    @SerialName("allow_replacement") val allowReplacement: Boolean = false,
    /** Route-only refresh: no model call, the current order and visit lengths are kept. */
    @SerialName("recalculate_only") val recalculateOnly: Boolean = false,
)

@Serializable
data class ItineraryStopDto(
    @SerialName("order") val order: Int = 0,
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("point") val point: GeoPointDto,
    @SerialName("activity") val activity: String = "",
    @SerialName("visit_minutes") val visitMinutes: Int = 0,
    @SerialName("visit_source") val visitSource: String = "ai",
    @SerialName("arrival_time") val arrivalTime: String? = null,
    @SerialName("departure_time") val departureTime: String? = null,
    @SerialName("opening_hours") val openingHours: String? = null,
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("attribution") val attribution: String? = null,
)

@Serializable
data class ItineraryLegDto(
    @SerialName("order") val order: Int = 0,
    @SerialName("from_place_id") val fromPlaceId: String = "",
    @SerialName("to_place_id") val toPlaceId: String = "",
    @SerialName("mode") val mode: String = "walk",
    @SerialName("distance_meters") val distanceMeters: Double? = null,
    @SerialName("duration_seconds") val durationSeconds: Double? = null,
    @SerialName("status") val status: String = "ok",
    @SerialName("geometry_point_count") val geometryPointCount: Int = 0,
)

@Serializable
data class ItineraryTotalsDto(
    @SerialName("travel_minutes") val travelMinutes: Int = 0,
    @SerialName("visit_minutes") val visitMinutes: Int = 0,
    @SerialName("total_minutes") val totalMinutes: Int = 0,
    @SerialName("distance_meters") val distanceMeters: Double = 0.0,
    @SerialName("stop_count") val stopCount: Int = 0,
    @SerialName("leg_count") val legCount: Int = 0,
    @SerialName("unroutable_legs") val unroutableLegs: Int = 0,
)

@Serializable
data class ScheduleConflictDto(
    @SerialName("kind") val kind: String = "time",
    @SerialName("message") val message: String = "",
)

@Serializable
data class ItineraryResponseDto(
    @SerialName("title") val title: String = "",
    @SerialName("summary") val summary: String = "",
    @SerialName("stops") val stops: List<ItineraryStopDto> = emptyList(),
    @SerialName("legs") val legs: List<ItineraryLegDto> = emptyList(),
    /** Travel from the origin to the first stop, kept out of [legs] on purpose. */
    @SerialName("origin_leg") val originLeg: ItineraryLegDto? = null,
    @SerialName("totals") val totals: ItineraryTotalsDto = ItineraryTotalsDto(),
    @SerialName("status") val status: String = "partial",
    @SerialName("geometry") val geometry: List<List<GeoPointDto>> = emptyList(),
    @SerialName("grounding") val grounding: String = "unverified",
    @SerialName("sources") val sources: List<SourceAttributionDto> = emptyList(),
    @SerialName("assumptions") val assumptions: List<String> = emptyList(),
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("conflicts") val conflicts: List<ScheduleConflictDto> = emptyList(),
    @SerialName("limitations") val limitations: List<String> = emptyList(),
    @SerialName("model") val model: String = "",
    @SerialName("request_id") val requestId: String = "",
    @SerialName("provider") val provider: String = "",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)
