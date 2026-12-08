package com.deradoesstuff.wanderlens.core.navigation

import com.deradoesstuff.wanderlens.domain.model.Place

/**
 * A one-shot request to focus a place on the Explore map.
 *
 * Held above the destinations rather than passed through a nav argument: the Place is a
 * structured object, and the Planner must keep its own state alive while Explore consumes
 * the request. [id] makes repeated requests for the same place distinguishable so the same
 * place can be focused again after the user pans away.
 *
 * Deliberately one-shot: Explore clears it after consuming, so a recomposition cannot
 * re-trigger the camera move.
 */
data class ExploreRequest(val place: Place, val id: Long)
