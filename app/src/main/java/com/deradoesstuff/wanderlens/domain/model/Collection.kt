package com.deradoesstuff.wanderlens.domain.model

/**
 * Travel Collection domain models (P9.1–P9.5).
 *
 * These are the plain values the UI renders. Storage lives behind repositories, so the
 * screens never see a Room entity and a future storage swap changes nothing above this line.
 */

/** A place the user deliberately saved. Never created automatically from a recommendation. */
data class SavedPlace(
    val placeId: String,
    val name: String,
    val point: GeoPoint,
    val category: PlaceCategory = PlaceCategory.OTHER,
    val address: String = "",
    val city: String? = null,
    val district: String? = null,
    val country: String? = null,
    /** `provider` when the map provider returned the record; `client` otherwise. */
    val provenance: String = "provider",
    val attribution: String? = null,
    val savedAtMillis: Long = 0L,
    val notes: String? = null,
) {
    val displayTitle: String get() = name.ifBlank { address.substringBefore(",") }

    /** Only a provider record may claim to be a mapped, verified place. */
    val isProviderVerified: Boolean get() = provenance == "provider"
}

/**
 * A saved trip: the draft the user was editing, plus a snapshot of the route that was
 * generated for it.
 *
 * The snapshot is stored, never regenerated on open — opening a saved trip must not spend an
 * AI or routing request, and a stored route is a record of what was planned, not a promise
 * about today's roads.
 */
data class SavedTrip(
    val tripId: String,
    val title: String,
    val summary: String = "",
    val draft: ItineraryDraft = ItineraryDraft(),
    /** Route snapshot as generated. Null when the trip was saved before a plan existed. */
    val itinerary: Itinerary? = null,
    /** True when the draft changed after this snapshot was taken. */
    val isStale: Boolean = false,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
) {
    val stopCount: Int get() = draft.size
}

/** Where a saved piece of content came from. */
enum class DiscoveryKind(val label: String) {
    LENS("Lens analysis"),
    LANDMARK("Landmark"),
    FOOD("Food"),
    TRANSLATION("Translation"),
    GUIDE("Guide"),
    ;

    companion object {
        fun fromWire(value: String): DiscoveryKind =
            entries.firstOrNull { it.name == value.trim().uppercase() } ?: LENS
    }
}

/** How much a saved identification can be trusted. */
enum class DiscoveryProvenance(val label: String) {
    AI_OPINION("AI identification"),
    PROVIDER_MATCH("Map provider record"),
    ;

    companion object {
        fun fromWire(value: String): DiscoveryProvenance =
            entries.firstOrNull { it.name == value.trim().uppercase() } ?: AI_OPINION
    }
}

/**
 * A saved discovery or guide.
 *
 * [provenance] is the honesty marker: an `AI_OPINION` is an identification, a
 * `PROVIDER_MATCH` came from the map provider. The two are never merged or displayed alike.
 */
data class SavedDiscovery(
    val discoveryId: String,
    val kind: DiscoveryKind,
    val title: String,
    val body: String,
    val targetLanguage: String? = null,
    /** Qualitative only (low/medium/high); never a percentage. */
    val uncertainty: String? = null,
    val provenance: DiscoveryProvenance = DiscoveryProvenance.AI_OPINION,
    val placeId: String? = null,
    val placeName: String? = null,
    val placePoint: GeoPoint? = null,
    val notes: String? = null,
    val createdAtMillis: Long = 0L,
) {
    val isProviderMatched: Boolean get() = provenance == DiscoveryProvenance.PROVIDER_MATCH
}

/**
 * A local journal entry.
 *
 * [aiSummary] is kept apart from [body] on purpose: asking the AI for a summary must never be
 * able to overwrite what the user actually wrote.
 */
data class JournalEntry(
    val entryId: String,
    val title: String,
    val body: String,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val tripId: String? = null,
    val placeIds: List<String> = emptyList(),
    val discoveryIds: List<String> = emptyList(),
    val questIds: List<String> = emptyList(),
    val aiSummary: String? = null,
) {
    val hasAiSummary: Boolean get() = !aiSummary.isNullOrBlank()
}

/**
 * An AI-written summary of the user's own journal entry (P9.5).
 *
 * Kept as its own type so it can never be stored in place of [JournalEntry.body].
 */
data class JournalSummary(
    val summary: String,
    val limitations: List<String> = emptyList(),
)
