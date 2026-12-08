package com.deradoesstuff.wanderlens.core.navigation

import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay

/**
 * A one-shot request to show a generated itinerary on the Explore map.
 *
 * The counterpart of [ExploreRequest] for routes: the Trip surface raises it, Explore consumes
 * it and clears it, so a recomposition cannot re-trigger the camera fit. [id] makes repeated
 * requests for the same itinerary distinguishable.
 */
data class ItineraryMapRequest(val itinerary: ItineraryOverlay, val id: Long)
