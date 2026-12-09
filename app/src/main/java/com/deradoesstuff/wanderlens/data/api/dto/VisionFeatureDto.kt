package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire contracts for the contextual Travel Lens actions (P6.4–P6.7).
 *
 * Every field that describes a place is copied from a provider record; the model's
 * contributions are plain strings. Nothing here implies a verified location.
 */

// ------------------------------------------------------------ mode sections
@Serializable
data class LandmarkDetailsDto(
    @SerialName("name") val name: String = "",
    @SerialName("alternatives") val alternatives: List<String> = emptyList(),
    @SerialName("historical_context") val historicalContext: String = "",
    @SerialName("architectural_characteristics") val architecturalCharacteristics: List<String> = emptyList(),
    @SerialName("why_interesting") val whyInteresting: String = "",
    @SerialName("visiting_information") val visitingInformation: String = "",
    @SerialName("uncertainty") val uncertainty: String = "low",
    @SerialName("limitations") val limitations: List<String> = emptyList(),
)

@Serializable
data class FoodDetailsDto(
    @SerialName("dish_name") val dishName: String = "",
    @SerialName("alternatives") val alternatives: List<String> = emptyList(),
    @SerialName("origin") val origin: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("flavour_profile") val flavourProfile: List<String> = emptyList(),
    @SerialName("visible_ingredients") val visibleIngredients: List<String> = emptyList(),
    @SerialName("likely_ingredients") val likelyIngredients: List<String> = emptyList(),
    @SerialName("cultural_context") val culturalContext: String = "",
    @SerialName("uncertainty") val uncertainty: String = "low",
    @SerialName("limitations") val limitations: List<String> = emptyList(),
)

@Serializable
data class TranslationDetailsDto(
    @SerialName("source_language") val sourceLanguage: String = "",
    @SerialName("target_language") val targetLanguage: String = "",
    @SerialName("original_text") val originalText: String = "",
    @SerialName("translated_text") val translatedText: String = "",
    @SerialName("explanations") val explanations: List<String> = emptyList(),
    @SerialName("unreadable") val unreadable: List<String> = emptyList(),
    @SerialName("uncertainty") val uncertainty: String = "low",
    @SerialName("limitations") val limitations: List<String> = emptyList(),
)

// ------------------------------------------------------------ follow-up
@Serializable
data class FollowUpAnswerDto(
    @SerialName("answer") val answer: String = "",
    @SerialName("based_on") val basedOn: List<String> = emptyList(),
    @SerialName("uncertainty") val uncertainty: String = "low",
    @SerialName("limitations") val limitations: List<String> = emptyList(),
)

@Serializable
data class VisionFollowUpResponseDto(
    @SerialName("answer") val answer: FollowUpAnswerDto = FollowUpAnswerDto(),
    @SerialName("provider") val provider: String = "gemini",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
    @SerialName("request_id") val requestId: String = "",
)

// ------------------------------------------------------- landmark matching
@Serializable
data class LandmarkCandidateDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("point") val point: GeoPointDto,
    @SerialName("categories") val categories: List<String> = emptyList(),
    @SerialName("city") val city: String? = null,
    @SerialName("country") val country: String? = null,
    @SerialName("opening_hours") val openingHours: String? = null,
    @SerialName("distance_meters") val distanceMeters: Double? = null,
    @SerialName("attribution") val attribution: SourceAttributionDto? = null,
)

@Serializable
data class LandmarkMatchResponseDto(
    @SerialName("status") val status: String = "empty",
    @SerialName("query") val query: String = "",
    @SerialName("candidates") val candidates: List<LandmarkCandidateDto> = emptyList(),
    /** `provider`, `user_shared` or `none` — never the model. */
    @SerialName("coordinate_source") val coordinateSource: String = "none",
    @SerialName("location_shared") val locationShared: Boolean = false,
    @SerialName("warnings") val warnings: List<String> = emptyList(),
)

@Serializable
data class LandmarkMatchRequestDto(
    @SerialName("name") val name: String = "",
    @SerialName("alternatives") val alternatives: List<String> = emptyList(),
    /** Only ever coordinates the user explicitly chose to share for this action. */
    @SerialName("location") val location: GeoPointDto? = null,
    @SerialName("location_label") val locationLabel: String? = null,
)

// ----------------------------------------------------------- restaurants
@Serializable
data class NearbyRestaurantItemDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("point") val point: GeoPointDto,
    @SerialName("categories") val categories: List<String> = emptyList(),
    @SerialName("distance_meters") val distanceMeters: Double? = null,
    @SerialName("serves_dish_confirmed") val servesDishConfirmed: Boolean = false,
    @SerialName("attribution") val attribution: SourceAttributionDto? = null,
)

@Serializable
data class NearbyRestaurantResponseDto(
    @SerialName("status") val status: String = "empty",
    @SerialName("items") val items: List<NearbyRestaurantItemDto> = emptyList(),
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("limitations") val limitations: List<String> = emptyList(),
)

@Serializable
data class NearbyRestaurantRequestDto(
    @SerialName("prompt") val prompt: String,
    @SerialName("location") val location: GeoPointDto? = null,
    @SerialName("location_label") val locationLabel: String? = null,
    @SerialName("max_results") val maxResults: Int = 5,
)
