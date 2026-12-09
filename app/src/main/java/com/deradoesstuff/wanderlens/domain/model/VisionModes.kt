package com.deradoesstuff.wanderlens.domain.model

/**
 * Analysis modes for the contextual Travel Lens (P6.4–P6.6).
 *
 * Changing the mode never uploads anything: it only changes what the next explicit Analyze
 * will ask for.
 */
enum class LensMode(val apiValue: String, val label: String, val description: String) {
    AUTO("auto", "Auto", "Let WanderLens decide what to look at"),
    LANDMARK("landmark", "Landmark", "Buildings, monuments and sights"),
    FOOD("food", "Food", "Dishes, menus and local food"),
    TRANSLATE("translate", "Translate", "Signs, menus and visible text"),
    ;

    companion object {
        fun from(raw: String): LensMode =
            entries.firstOrNull { it.apiValue.equals(raw.trim(), ignoreCase = true) } ?: AUTO
    }
}

/** What the server actually analysed, which can differ from the requested mode. */
enum class ResolvedMode(val apiValue: String) {
    LANDMARK("landmark"),
    FOOD("food"),
    TRANSLATE("translate"),
    GENERAL("general"),
    ;

    companion object {
        fun from(raw: String): ResolvedMode =
            entries.firstOrNull { it.apiValue.equals(raw.trim(), ignoreCase = true) } ?: GENERAL
    }
}

/**
 * The model's landmark section (P6.4).
 *
 * History, culture and visiting guidance are **AI context**, not a map record. A place is
 * only a geographic fact after [LandmarkMatch] returns provider candidates.
 */
data class LandmarkSection(
    val name: String,
    val alternatives: List<String>,
    val historicalContext: String,
    val architecturalCharacteristics: List<String>,
    val whyInteresting: String,
    val visitingInformation: String,
    val uncertainty: AnalysisConfidence,
    val limitations: List<String>,
)

/**
 * The model's dish section (P6.5).
 *
 * [visibleIngredients] were seen in the photo; [likelyIngredients] are typical for the dish
 * but unconfirmed. Mixing the two would turn a guess into an observation.
 */
data class FoodSection(
    val dishName: String,
    val alternatives: List<String>,
    val origin: String,
    val description: String,
    val flavourProfile: List<String>,
    val visibleIngredients: List<String>,
    val likelyIngredients: List<String>,
    val culturalContext: String,
    val uncertainty: AnalysisConfidence,
    val limitations: List<String>,
)

/**
 * The model's translation section (P6.6).
 *
 * [originalText] is transcription of the photo; [unreadable] records the gaps so an
 * incomplete menu is never presented as complete.
 */
data class TranslationSection(
    val sourceLanguage: String,
    val targetLanguage: String,
    val originalText: String,
    val translatedText: String,
    val explanations: List<String>,
    val unreadable: List<String>,
    val uncertainty: AnalysisConfidence,
    val limitations: List<String>,
) {
    val isComplete: Boolean get() = unreadable.isEmpty()
}

/** One answer to a follow-up question about the same image (P6.7). */
data class FollowUpAnswer(
    val answer: String,
    val basedOn: List<String>,
    val uncertainty: AnalysisConfidence,
    val limitations: List<String>,
)

/** One provider record that may be the landmark in the photo. */
data class LandmarkCandidate(
    val placeId: String,
    val name: String,
    val formattedAddress: String,
    val point: GeoPoint,
    val categories: List<String>,
    val distanceMeters: Double?,
    val openingHours: String?,
)

/**
 * Provider records for a landmark hypothesis.
 *
 * [coordinateSource] is what makes this honest: `provider` means the coordinates came from
 * the map, `user_shared` means only the user's own fix is available, `none` means there are
 * no coordinates at all. Image recognition never supplies one.
 */
data class LandmarkMatch(
    val query: String,
    val candidates: List<LandmarkCandidate>,
    val coordinateSource: CoordinateSource,
    val locationShared: Boolean,
    val warnings: List<String>,
) {
    val isEmpty: Boolean get() = candidates.isEmpty()
}

enum class CoordinateSource(val apiValue: String) {
    PROVIDER("provider"),
    USER_SHARED("user_shared"),
    NONE("none"),
    ;

    companion object {
        fun from(raw: String): CoordinateSource =
            entries.firstOrNull { it.apiValue.equals(raw.trim(), ignoreCase = true) } ?: NONE
    }
}

/** A restaurant that may be relevant to the photographed dish. Never confirmed to serve it. */
data class NearbyRestaurant(
    val placeId: String,
    val name: String,
    val formattedAddress: String,
    val point: GeoPoint,
    val categories: List<String>,
    val distanceMeters: Double?,
)

data class RestaurantSuggestions(
    val items: List<NearbyRestaurant>,
    val warnings: List<String>,
    val limitations: List<String>,
) {
    val isEmpty: Boolean get() = items.isEmpty()
}
