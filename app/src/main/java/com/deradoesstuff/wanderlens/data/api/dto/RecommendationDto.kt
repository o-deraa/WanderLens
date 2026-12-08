package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire contracts for Smart Explore (`POST /api/v1/ai/recommendations`).
 *
 * Verified and inferred attributes are separate DTOs on purpose: the UI must be able to
 * label a reason as an opinion without implying the provider confirmed it.
 */

@Serializable
data class SearchAreaDto(
    @SerialName("center") val center: GeoPointDto,
    @SerialName("origin") val origin: String = "user_selected",
    @SerialName("label") val label: String? = null,
)

@Serializable
data class TravelIntentDto(
    @SerialName("activities") val activities: List<String> = emptyList(),
    @SerialName("categories") val categories: List<String> = emptyList(),
    @SerialName("area") val area: SearchAreaDto? = null,
    @SerialName("search_radius_meters") val searchRadiusMeters: Int? = null,
    @SerialName("available_minutes") val availableMinutes: Int? = null,
    @SerialName("budget_amount") val budgetAmount: Double? = null,
    @SerialName("budget_currency") val budgetCurrency: String? = null,
    @SerialName("transport") val transport: String? = null,
    @SerialName("preferences") val preferences: List<String> = emptyList(),
    @SerialName("accessibility") val accessibility: List<String> = emptyList(),
    @SerialName("assumptions") val assumptions: List<String> = emptyList(),
    @SerialName("unknown") val unknown: List<String> = emptyList(),
)

@Serializable
data class VerifiedAttributesDto(
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("categories") val categories: List<String> = emptyList(),
    @SerialName("city") val city: String? = null,
    @SerialName("district") val district: String? = null,
    @SerialName("country") val country: String? = null,
    @SerialName("postcode") val postcode: String? = null,
    @SerialName("opening_hours") val openingHours: String? = null,
)

@Serializable
data class InferredAttributesDto(
    @SerialName("reason") val reason: String = "",
    @SerialName("confidence") val confidence: Double = 0.5,
    @SerialName("matches") val matches: List<String> = emptyList(),
)

@Serializable
data class PlaceRecommendationDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("point") val point: GeoPointDto,
    @SerialName("verified") val verified: VerifiedAttributesDto = VerifiedAttributesDto(),
    @SerialName("inferred") val inferred: InferredAttributesDto = InferredAttributesDto(),
    @SerialName("distance_meters") val distanceMeters: Double? = null,
    @SerialName("provider") val provider: String = "geoapify",
    @SerialName("attribution") val attribution: String? = null,
)

@Serializable
data class RecommendationRequestDto(
    @SerialName("prompt") val prompt: String,
    @SerialName("location") val location: GeoPointDto? = null,
    @SerialName("location_label") val locationLabel: String? = null,
    @SerialName("transport") val transport: String? = null,
    @SerialName("max_results") val maxResults: Int = 5,
    @SerialName("language") val language: String? = null,
)

@Serializable
data class RecommendationResponseDto(
    @SerialName("status") val status: String = "empty",
    @SerialName("intent") val intent: TravelIntentDto = TravelIntentDto(),
    @SerialName("recommendations") val recommendations: List<PlaceRecommendationDto> =
        emptyList(),
    @SerialName("grounding") val grounding: String = "unverified",
    @SerialName("sources") val sources: List<SourceAttributionDto> = emptyList(),
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("limitations") val limitations: List<String> = emptyList(),
    @SerialName("model") val model: String = "",
    @SerialName("request_id") val requestId: String = "",
    @SerialName("provider") val provider: String = "",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)
