package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.TravelMode

/** Which surface the Planner tab is showing. Chat stays available at all times. */
enum class PlannerMode { CHAT, EXPLORE, TRIP }

/** Travel filters the user can set explicitly; null means "let the request decide". */
data class ExploreFilters(
    val transport: TravelMode? = null,
    val maxResults: Int = 5,
) {
    val isDefault: Boolean get() = transport == null && maxResults == 5
}

/**
 * Smart Explore state.
 *
 * Kept separate from the chat transcript so switching modes cannot corrupt either one,
 * and so recommendation results survive a chat exchange.
 */
data class SmartExploreUiState(
    val mode: PlannerMode = PlannerMode.CHAT,
    val query: String = "",
    val filters: ExploreFilters = ExploreFilters(),
    val isSearching: Boolean = false,
    val result: RecommendationResult? = null,
    val error: AiError? = null,
    val failedQuery: String? = null,
    val draft: ItineraryDraft = ItineraryDraft(),
    /** Non-blocking notice, e.g. a rejected duplicate or a full draft. */
    val notice: String? = null,
) {
    val canSearch: Boolean get() = query.isNotBlank() && !isSearching
    val canRetry: Boolean get() = failedQuery != null && !isSearching
    val recommendations: List<PlaceRecommendation> get() = result?.recommendations.orEmpty()
    val hasResults: Boolean get() = recommendations.isNotEmpty()
    val isEmptyResult: Boolean
        get() = result != null && recommendations.isEmpty() && !isSearching

    /** True when the result is backed by a default region rather than a user position. */
    val usedDefaultArea: Boolean
        get() = result?.intent?.area?.isUserSelected == false

    fun isInDraft(placeId: String): Boolean = draft.contains(placeId)
}

/** Convenience for the caller: only surface a message for a real failure. */
val AiResult<*>.errorOrNull: AiError?
    get() = (this as? AiResult.Failure)?.error
