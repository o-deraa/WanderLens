package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire contracts for the P7 tour guide (`/ai/guide/generate`, `/ai/guide/follow-up`).
 *
 * The destination block is provider data; the guide block is model output. Keeping them as
 * separate DTOs is what stops the mapper from merging the two.
 */

@Serializable
data class GuidePlaceDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String,
    @SerialName("point") val point: GeoPointDto,
    @SerialName("origin") val origin: String = "provider",
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("opening_hours") val openingHours: String? = null,
    @SerialName("categories") val categories: List<String> = emptyList(),
)

@Serializable
data class ItineraryStopContextDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("position") val position: Int = 1,
    @SerialName("visit_minutes") val visitMinutes: Int? = null,
)

@Serializable
data class GuideItineraryContextDto(
    @SerialName("stops") val stops: List<ItineraryStopContextDto> = emptyList(),
    @SerialName("total_stops") val totalStops: Int = 0,
)

@Serializable
data class GuideGenerationRequestDto(
    @SerialName("place") val place: GuidePlaceDto,
    @SerialName("location") val location: GeoPointDto? = null,
    @SerialName("location_label") val locationLabel: String? = null,
    @SerialName("language") val language: String = "English",
    @SerialName("depth") val depth: String = "standard",
    @SerialName("interests") val interests: List<String> = emptyList(),
    @SerialName("itinerary") val itinerary: GuideItineraryContextDto? = null,
)

@Serializable
data class NarrationSectionDto(
    @SerialName("title") val title: String = "",
    @SerialName("text") val text: String = "",
)

@Serializable
data class GuideBodyDto(
    @SerialName("introduction") val introduction: String = "",
    @SerialName("history_and_culture") val historyAndCulture: String = "",
    @SerialName("characteristics") val characteristics: List<String> = emptyList(),
    @SerialName("things_to_observe") val thingsToObserve: List<String> = emptyList(),
    @SerialName("practical_tips") val practicalTips: List<String> = emptyList(),
    @SerialName("narration") val narration: List<NarrationSectionDto> = emptyList(),
    @SerialName("uncertainty") val uncertainty: String = "low",
)

@Serializable
data class GuideDestinationDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("point") val point: GeoPointDto,
    @SerialName("categories") val categories: List<String> = emptyList(),
    @SerialName("opening_hours") val openingHours: String? = null,
    /** `provider` or `claimed` — never derived from the model. */
    @SerialName("origin") val origin: String = "claimed",
    @SerialName("attribution") val attribution: String = "",
)

@Serializable
data class GuideResponseDto(
    @SerialName("destination") val destination: GuideDestinationDto,
    @SerialName("guide") val guide: GuideBodyDto = GuideBodyDto(),
    @SerialName("sources") val sources: List<SourceAttributionDto> = emptyList(),
    @SerialName("assumptions") val assumptions: List<String> = emptyList(),
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("limitations") val limitations: List<String> = emptyList(),
    @SerialName("model") val model: String = "",
    @SerialName("request_id") val requestId: String = "",
    @SerialName("provider") val provider: String = "gemini",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)

@Serializable
data class GuideFollowUpRequestDto(
    @SerialName("place") val place: GuidePlaceDto,
    @SerialName("question") val question: String,
    @SerialName("language") val language: String = "English",
    @SerialName("depth") val depth: String = "standard",
    @SerialName("interests") val interests: List<String> = emptyList(),
    @SerialName("history") val history: List<ChatTurnDto> = emptyList(),
)

@Serializable
data class GuideAnswerDto(
    @SerialName("answer") val answer: String = "",
    @SerialName("based_on") val basedOn: List<String> = emptyList(),
    @SerialName("uncertainty") val uncertainty: String = "low",
    @SerialName("limitations") val limitations: List<String> = emptyList(),
)

@Serializable
data class GuideFollowUpResponseDto(
    @SerialName("answer") val answer: GuideAnswerDto = GuideAnswerDto(),
    @SerialName("model") val model: String = "",
    @SerialName("request_id") val requestId: String = "",
    @SerialName("provider") val provider: String = "gemini",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)
