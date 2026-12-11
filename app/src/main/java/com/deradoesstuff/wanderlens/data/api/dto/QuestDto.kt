package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire contracts for Adventure Mode (`/ai/quests/generate`, `/ai/quests/validate-photo`).
 *
 * Field names stay snake_case to match the backend exactly; the mapper converts them.
 * Coordinates only ever arrive inside [QuestPlaceDto], which mirrors a provider record.
 */

@Serializable
data class QuestPlaceDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("point") val point: GeoPointDto? = null,
    @SerialName("origin") val origin: String = "provider",
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("opening_hours") val openingHours: String? = null,
    @SerialName("categories") val categories: List<String> = emptyList(),
)

@Serializable
data class QuestObjectiveDto(
    @SerialName("id") val id: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("validation_type") val validationType: String = "gps_check_in",
    @SerialName("target_place_name") val targetPlaceName: String? = null,
    @SerialName("target_point") val targetPoint: GeoPointDto? = null,
)

@Serializable
data class QuestDto(
    @SerialName("id") val id: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("category") val category: String = "exploration",
    @SerialName("difficulty") val difficulty: String = "normal",
    @SerialName("objectives") val objectives: List<QuestObjectiveDto> = emptyList(),
    @SerialName("estimated_minutes") val estimatedMinutes: Int = 30,
    @SerialName("provider_destination") val providerDestination: QuestPlaceDto? = null,
)

@Serializable
data class QuestGenerationRequestDto(
    @SerialName("location") val location: GeoPointDto? = null,
    @SerialName("location_label") val locationLabel: String? = null,
    @SerialName("interests") val interests: List<String> = emptyList(),
    @SerialName("difficulty") val difficulty: String? = null,
    @SerialName("available_duration_minutes") val availableDurationMinutes: Int? = null,
    @SerialName("active_itinerary_stops") val activeItineraryStops: List<String> = emptyList(),
    @SerialName("language") val language: String = "English",
)

@Serializable
data class QuestGenerationResponseDto(
    @SerialName("quests") val quests: List<QuestDto> = emptyList(),
    @SerialName("assumptions") val assumptions: List<String> = emptyList(),
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("limitations") val limitations: List<String> = emptyList(),
    @SerialName("model") val model: String = "",
    @SerialName("provider") val provider: String = "",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)

@Serializable
data class PhotoValidationResponseDto(
    @SerialName("result") val result: String = "uncertain",
    @SerialName("observations") val observations: List<String> = emptyList(),
    @SerialName("explanation") val explanation: String? = null,
    @SerialName("limitations") val limitations: List<String> = emptyList(),
    @SerialName("model") val model: String = "",
    @SerialName("provider") val provider: String = "",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)

/**
 * P9.5 journal summary. The request carries only the user's own text: the backend owns the
 * instruction, so there is deliberately no system-instruction field here.
 */
@Serializable
data class JournalSummaryRequestDto(
    @SerialName("title") val title: String = "",
    @SerialName("body") val body: String,
    @SerialName("language") val language: String? = "English",
)

@Serializable
data class JournalSummaryResponseDto(
    @SerialName("summary") val summary: String = "",
    @SerialName("model") val model: String = "",
    @SerialName("provider") val provider: String = "",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
    @SerialName("limitations") val limitations: List<String> = emptyList(),
)
