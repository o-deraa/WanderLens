package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Wire contracts for the local WanderLens AI backend (`/api/v1`).
 *
 * Field names mirror the backend OpenAPI schema exactly. Every optional field has a default so a
 * backend that adds fields (or omits nullable ones) cannot break parsing.
 */

// ---------------------------------------------------------------------------- health / status
@Serializable
data class HealthDto(
    @SerialName("status") val status: String = "unknown",
    @SerialName("service") val service: String = "",
    @SerialName("version") val version: String = "",
    @SerialName("environment") val environment: String = "",
)

@Serializable
data class ModelInfoDto(
    @SerialName("identifier") val identifier: String = "",
    @SerialName("provider") val provider: String = "gemini",
    @SerialName("tier") val tier: String = "free",
)

@Serializable
data class AiStatusDto(
    @SerialName("status") val status: String = "unavailable",
    @SerialName("model") val model: ModelInfoDto = ModelInfoDto(),
    @SerialName("features") val features: Map<String, Boolean> = emptyMap(),
    @SerialName("limits") val limits: Map<String, JsonElement> = emptyMap(),
    @SerialName("reason") val reason: String? = null,
    // Mixed string/number/boolean payload: a typed map fails to deserialize.
    @SerialName("geospatial") val geospatial: Map<String, JsonElement>? = null,
    @SerialName("providers") val providers: ProvidersDto? = null,
)

@Serializable
data class ProvidersDto(
    @SerialName("primary") val primary: String = "gemini",
    @SerialName("fallback") val fallback: String = "groq",
    @SerialName("fallback_enabled") val fallbackEnabled: Boolean = false,
    @SerialName("providers") val providers: Map<String, ProviderStateDto> = emptyMap(),
)

@Serializable
data class ProviderStateDto(
    @SerialName("available") val available: Boolean = false,
    @SerialName("model") val model: String = "",
    @SerialName("circuit") val circuit: CircuitDto? = null,
    @SerialName("usage") val usage: ProviderUsageDto? = null,
    @SerialName("daily_request_budget") val dailyRequestBudget: Long? = null,
    @SerialName("requests_remaining") val requestsRemaining: Long? = null,
    @SerialName("daily_token_budget") val dailyTokenBudget: Long? = null,
    @SerialName("tokens_remaining") val tokensRemaining: Long? = null,
)

@Serializable
data class CircuitDto(
    @SerialName("open") val open: Boolean = false,
    @SerialName("consecutive_failures") val consecutiveFailures: Int = 0,
    @SerialName("cooldown_remaining_seconds") val cooldownRemainingSeconds: Int = 0,
    @SerialName("last_failure_kind") val lastFailureKind: String? = null,
)

@Serializable
data class ProviderUsageDto(
    @SerialName("provider") val provider: String = "",
    @SerialName("model") val model: String = "",
    @SerialName("requests") val requests: Long = 0,
    @SerialName("tokens") val tokens: Long = 0,
    @SerialName("window_start") val windowStart: String = "",
)

// ----------------------------------------------------------------------------------- requests
@Serializable
data class ChatTurnDto(
    @SerialName("role") val role: String,
    @SerialName("text") val text: String,
)

@Serializable
data class LocationDto(
    @SerialName("latitude") val latitude: Double,
    @SerialName("longitude") val longitude: Double,
    @SerialName("accuracy_meters") val accuracyMeters: Double? = null,
    @SerialName("label") val label: String? = null,
)

@Serializable
data class PlaceReferenceDto(
    @SerialName("place_id") val placeId: String,
    @SerialName("name") val name: String,
    // Coordinates the client already received from a verified result, so follow-ups
    // like "how far is that place?" can be answered without a second lookup.
    @SerialName("point") val point: GeoPointDto,
)

@Serializable
data class TravelPreferencesDto(
    @SerialName("language") val language: String? = null,
    @SerialName("units") val units: String = "metric",
    @SerialName("travel_mode") val travelMode: String = "walk",
    @SerialName("interests") val interests: List<String> = emptyList(),
    @SerialName("notes") val notes: String? = null,
)

@Serializable
data class ConversationContextDto(
    @SerialName("history") val history: List<ChatTurnDto> = emptyList(),
    @SerialName("known_places") val knownPlaces: List<PlaceReferenceDto> = emptyList(),
    @SerialName("location") val location: LocationDto? = null,
    @SerialName("preferences") val preferences: TravelPreferencesDto? = null,
)

@Serializable
data class GroundedChatRequestDto(
    @SerialName("prompt") val prompt: String,
    @SerialName("context") val context: ConversationContextDto = ConversationContextDto(),
    @SerialName("temperature") val temperature: Double = 0.2,
    @SerialName("language") val language: String? = null,
)

@Serializable
data class ChatRequestDto(
    @SerialName("prompt") val prompt: String,
    @SerialName("history") val history: List<ChatTurnDto> = emptyList(),
    @SerialName("temperature") val temperature: Double = 0.6,
)

// ---------------------------------------------------------------------------------- responses
@Serializable
data class TokenUsageDto(
    @SerialName("prompt_tokens") val promptTokens: Int? = null,
    @SerialName("output_tokens") val outputTokens: Int? = null,
    @SerialName("thought_tokens") val thoughtTokens: Int? = null,
    @SerialName("total_tokens") val totalTokens: Int? = null,
)

@Serializable
data class ChatResponseDto(
    @SerialName("text") val text: String = "",
    @SerialName("model") val model: String = "",
    @SerialName("usage") val usage: TokenUsageDto? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
    @SerialName("request_id") val requestId: String = "",
    @SerialName("provider") val provider: String = "gemini",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)

@Serializable
data class GeoPointDto(
    @SerialName("latitude") val latitude: Double,
    @SerialName("longitude") val longitude: Double,
)

@Serializable
data class VerifiedPlaceDto(
    @SerialName("place_id") val placeId: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("formatted_address") val formattedAddress: String = "",
    @SerialName("point") val point: GeoPointDto,
    @SerialName("categories") val categories: List<String> = emptyList(),
    @SerialName("city") val city: String? = null,
    @SerialName("district") val district: String? = null,
    @SerialName("country") val country: String? = null,
    @SerialName("postcode") val postcode: String? = null,
    @SerialName("opening_hours") val openingHours: String? = null,
    @SerialName("provider") val provider: String = "geoapify",
    @SerialName("attribution") val attribution: String? = null,
)

@Serializable
data class RouteLegDto(
    @SerialName("distance_meters") val distanceMeters: Double = 0.0,
    @SerialName("duration_seconds") val durationSeconds: Double = 0.0,
)

@Serializable
data class RouteInfoDto(
    @SerialName("mode") val mode: String = "walk",
    @SerialName("distance_meters") val distanceMeters: Double = 0.0,
    @SerialName("duration_seconds") val durationSeconds: Double = 0.0,
    @SerialName("straight_line_distance_meters") val straightLineDistanceMeters: Double = 0.0,
    @SerialName("legs") val legs: List<RouteLegDto> = emptyList(),
    @SerialName("waypoints") val waypoints: List<GeoPointDto> = emptyList(),
    @SerialName("geometry_point_count") val geometryPointCount: Int = 0,
    @SerialName("provider") val provider: String = "geoapify",
    @SerialName("attribution") val attribution: String? = null,
)

@Serializable
data class SourceAttributionDto(
    @SerialName("provider") val provider: String = "",
    @SerialName("detail") val detail: String = "",
    @SerialName("attribution") val attribution: String? = null,
)

@Serializable
data class ToolCallReportDto(
    @SerialName("name") val name: String = "",
    @SerialName("status") val status: String = "",
    @SerialName("error_kind") val errorKind: String? = null,
    @SerialName("message") val message: String? = null,
    @SerialName("result_count") val resultCount: Int = 0,
)

@Serializable
data class GroundedChatResponseDto(
    @SerialName("answer") val answer: String = "",
    @SerialName("grounding") val grounding: String = "unverified",
    @SerialName("places") val places: List<VerifiedPlaceDto> = emptyList(),
    @SerialName("route") val route: RouteInfoDto? = null,
    @SerialName("sources") val sources: List<SourceAttributionDto> = emptyList(),
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("limitations") val limitations: List<String> = emptyList(),
    @SerialName("tool_calls") val toolCalls: List<ToolCallReportDto> = emptyList(),
    @SerialName("model") val model: String = "",
    @SerialName("usage") val usage: TokenUsageDto? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
    @SerialName("request_id") val requestId: String = "",
    // Empty default so an older/partial backend reports UNKNOWN instead of falsely claiming Gemini.
    @SerialName("provider") val provider: String = "",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
)

// ------------------------------------------------------------------------------- error envelope
@Serializable
data class ApiErrorBodyDto(
    @SerialName("error") val error: ApiErrorDetailDto = ApiErrorDetailDto(),
    @SerialName("request_id") val requestId: String = "",
)

@Serializable
data class ApiErrorDetailDto(
    @SerialName("code") val code: String = "internal_error",
    @SerialName("message") val message: String = "",
    @SerialName("retryable") val retryable: Boolean = false,
    /** Provider-supplied wait for a rate limit, when one was reported. */
    @SerialName("details") val details: JsonObject? = null,
)
