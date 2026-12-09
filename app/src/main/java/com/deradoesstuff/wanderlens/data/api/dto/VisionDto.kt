package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire contract for `POST /api/v1/ai/vision/analyze` (P6.3).
 *
 * The request is multipart, so only the response is modelled here. Every field is nullable
 * or defaulted: a backend that adds a field must not break the parse, and the domain model
 * decides what is displayable.
 */
@Serializable
data class VisionDetectedDto(
    @SerialName("type") val type: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("confidence") val confidence: String = "low",
    @SerialName("alternatives") val alternatives: List<String> = emptyList(),
)

@Serializable
data class VisionResultDto(
    @SerialName("detected") val detected: VisionDetectedDto = VisionDetectedDto(),
    @SerialName("description") val description: String = "",
    @SerialName("observations") val observations: List<String> = emptyList(),
    @SerialName("extracted_text") val extractedText: String = "",
    @SerialName("uncertainty") val uncertainty: String = "low",
    @SerialName("limitations") val limitations: List<String> = emptyList(),
    /** P6.4–P6.6 sections. Present only when the analysed mode produced them. */
    @SerialName("landmark") val landmark: LandmarkDetailsDto? = null,
    @SerialName("food") val food: FoodDetailsDto? = null,
    @SerialName("translation") val translation: TranslationDetailsDto? = null,
    @SerialName("resolved_mode") val resolvedMode: String = "general",
)

@Serializable
data class VisionAnalysisResponseDto(
    @SerialName("result") val result: VisionResultDto = VisionResultDto(),
    @SerialName("mode") val mode: String = "auto",
    @SerialName("question") val question: String? = null,
    @SerialName("image") val image: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap(),
    @SerialName("model") val model: String = "",
    @SerialName("provider") val provider: String = "gemini",
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("request_id") val requestId: String = "",
)
