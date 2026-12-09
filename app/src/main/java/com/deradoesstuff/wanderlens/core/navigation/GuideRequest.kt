package com.deradoesstuff.wanderlens.core.navigation

import com.deradoesstuff.wanderlens.domain.model.GuideDestination

/**
 * One-shot request to open the Tour Guide for a destination.
 *
 * The destination is a structured object, so it is held above the destinations like
 * [ExploreRequest] rather than encoded in a nav argument. [itineraryStops] carries the active
 * trip, so the guide can offer Previous/Next and show the stop's position. [id] makes repeated
 * requests for the same place distinguishable.
 */
data class GuideRequest(
    val destination: GuideDestination,
    val itineraryStops: List<GuideDestination> = emptyList(),
    val visitMinutes: Int? = null,
    val id: Long,
)
