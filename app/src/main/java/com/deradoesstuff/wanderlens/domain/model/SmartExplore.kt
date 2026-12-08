package com.deradoesstuff.wanderlens.domain.model

/**
 * Smart Explore domain models.
 *
 * The split between [VerifiedAttributes] and [InferredAttributes] is the whole point of
 * this file: a recommendation's *suitability* is an opinion, while its address, categories
 * and opening hours are provider facts. Keeping them in separate types makes it impossible
 * to render one as the other by accident.
 */

/** How the search centre was obtained. */
enum class AreaOrigin(val wireName: String) {
    /** An explicit fix or a place the user chose. Trusted as a position. */
    USER_SELECTED("user_selected"),

    /** Came from a place reference; a claim, not a verified identity. */
    CLAIMED("claimed"),

    /** Backend fallback region because nothing was shared. */
    DEFAULT_REGION("default_region"),

    UNKNOWN("");

    companion object {
        fun fromWire(raw: String?): AreaOrigin =
            entries.firstOrNull { it != UNKNOWN && it.wireName == raw } ?: UNKNOWN
    }
}

/** Where a recommendation search is centred. */
data class SearchArea(
    val center: GeoPoint,
    val origin: AreaOrigin = AreaOrigin.USER_SELECTED,
    val label: String? = null,
) {
    /** True when the centre is a real user choice rather than a default or a claim. */
    val isUserSelected: Boolean get() = origin == AreaOrigin.USER_SELECTED
}

/**
 * Extracted travel intent. Every constraint is nullable because an unstated constraint
 * must stay unknown rather than become a fabricated default.
 */
data class TravelIntent(
    val activities: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val area: SearchArea? = null,
    val searchRadiusMeters: Int? = null,
    val availableMinutes: Int? = null,
    val budgetAmount: Double? = null,
    val budgetCurrency: String? = null,
    val transport: TravelMode? = null,
    val preferences: List<String> = emptyList(),
    val accessibility: List<String> = emptyList(),
    /** Defaults the backend filled in, phrased for display. */
    val assumptions: List<String> = emptyList(),
    /** Constraints the user never stated, so the UI can offer refinement. */
    val unknown: List<String> = emptyList(),
) {
    /** Human-readable summary of what the user actually asked for. */
    val summary: String
        get() = buildList {
            if (activities.isNotEmpty()) add(activities.joinToString(", "))
            if (categories.isNotEmpty()) add(categories.distinct().joinToString(", "))
        }.joinToString(" · ").ifBlank { "general discovery" }
}

/** Facts copied from the provider record. Absent means the provider did not return it. */
data class VerifiedAttributes(
    val formattedAddress: String = "",
    val categories: List<String> = emptyList(),
    val city: String? = null,
    val district: String? = null,
    val country: String? = null,
    val postcode: String? = null,
    val openingHours: String? = null,
) {
    val subtitle: String
        get() {
            val parts = listOfNotNull(district, city, country).filter { it.isNotBlank() }
            return if (parts.isNotEmpty()) parts.joinToString(", ") else formattedAddress
        }
}

/** The model's opinion about suitability. Never a factual claim about the place. */
data class InferredAttributes(
    val reason: String = "",
    val confidence: Double = 0.5,
    val matches: List<String> = emptyList(),
) {
    /** Qualitative label so the UI does not present a raw score as measured truth. */
    val strength: MatchStrength
        get() = when {
            confidence >= 0.75 -> MatchStrength.STRONG
            confidence >= 0.45 -> MatchStrength.PLAUSIBLE
            else -> MatchStrength.WEAK
        }
}

enum class MatchStrength { STRONG, PLAUSIBLE, WEAK }

/** One selectable place. Always backed by a real provider record. */
data class PlaceRecommendation(
    val placeId: String,
    val name: String,
    val point: GeoPoint,
    val verified: VerifiedAttributes = VerifiedAttributes(),
    val inferred: InferredAttributes = InferredAttributes(),
    val distanceMeters: Double? = null,
    val attribution: String? = null,
) {
    /** Display title, falling back to the first address line. */
    val displayTitle: String
        get() = name.ifBlank { verified.formattedAddress.substringBefore(",") }
}

/** Result of a Smart Explore search. */
data class RecommendationResult(
    val intent: TravelIntent,
    val recommendations: List<PlaceRecommendation> = emptyList(),
    val grounding: AiGrounding = AiGrounding.UNKNOWN,
    val warnings: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val provider: AiProvider = AiProvider.UNKNOWN,
    val model: String = "",
    val fallbackUsed: Boolean = false,
) {
    val isEmpty: Boolean get() = recommendations.isEmpty()
}
