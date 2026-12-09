package com.deradoesstuff.wanderlens.domain.model

/**
 * Personal tour guide models (P7).
 *
 * The honesty split is the same one P5 and P6 use: [GuideDestination] is provider data,
 * [GuideBody] is AI explanation. The type boundary exists so the UI cannot render a
 * historical claim next to a provider attribution by accident.
 */

/** How long the guide should be. The server owns the wording; the client only picks one. */
enum class GuideDepth(val wireName: String, val label: String) {
    SHORT("short", "Short"),
    STANDARD("standard", "Standard"),
    DETAILED("detailed", "Detailed"),
    ;

    companion object {
        fun fromWire(raw: String?): GuideDepth =
            entries.firstOrNull { it.wireName.equals(raw, ignoreCase = true) } ?: STANDARD
    }
}

/** Interest tags the backend accepts. Anything else would be rejected, so the list is fixed. */
enum class GuideInterest(val wireName: String, val label: String) {
    HISTORY("history", "History"),
    CULTURE("culture", "Culture"),
    ARCHITECTURE("architecture", "Architecture"),
    NATURE("nature", "Nature"),
    FOOD("food", "Food"),
}

/** Where the destination's coordinates came from. Never the model. */
enum class GuidePlaceOrigin(val wireName: String) {
    /** A Geoapify record resolved this request. */
    PROVIDER("provider"),

    /** The app's own coordinates; the provider had nothing or was not asked. */
    CLAIMED("claimed"),

    UNKNOWN("");

    companion object {
        fun fromWire(raw: String?): GuidePlaceOrigin =
            entries.firstOrNull { it != UNKNOWN && it.wireName == raw } ?: UNKNOWN
    }
}

/** The destination behind the guide, as the backend resolved it. */
data class GuideDestination(
    val placeId: String,
    val name: String,
    val formattedAddress: String,
    val point: GeoPoint,
    val categories: List<String> = emptyList(),
    /** Only when the provider returned hours. Never synthesised. */
    val openingHours: String? = null,
    val origin: GuidePlaceOrigin = GuidePlaceOrigin.UNKNOWN,
    val attribution: String? = null,
) {
    val isProviderVerified: Boolean get() = origin == GuidePlaceOrigin.PROVIDER
}

/** One spoken section the device reads aloud. */
data class GuideNarrationSection(val title: String, val text: String)

/** Everything the model contributed. All of it is explanation, not provider fact. */
data class GuideBody(
    val introduction: String = "",
    val historyAndCulture: String = "",
    val characteristics: List<String> = emptyList(),
    val thingsToObserve: List<String> = emptyList(),
    val practicalTips: List<String> = emptyList(),
    val narration: List<GuideNarrationSection> = emptyList(),
    val uncertainty: AnalysisConfidence = AnalysisConfidence.LOW,
) {
    /** True when there is nothing worth reading, so the UI can say so instead of a blank card. */
    val isEmpty: Boolean
        get() = introduction.isBlank() &&
            historyAndCulture.isBlank() &&
            characteristics.isEmpty() &&
            thingsToObserve.isEmpty() &&
            practicalTips.isEmpty() &&
            narration.isEmpty()
}

/** A generated guide plus the provenance needed to render it honestly. */
data class TourGuide(
    val destination: GuideDestination,
    val body: GuideBody,
    val assumptions: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val provider: AiProvider = AiProvider.UNKNOWN,
    val model: String = "",
    val fallbackUsed: Boolean = false,
    val requestId: String = "",
)

/** One answer about the destination the guide describes. */
data class GuideAnswer(
    val answer: String,
    val basedOn: List<String> = emptyList(),
    val uncertainty: AnalysisConfidence = AnalysisConfidence.LOW,
    val limitations: List<String> = emptyList(),
)
