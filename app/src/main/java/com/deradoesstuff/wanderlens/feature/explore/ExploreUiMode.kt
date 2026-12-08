package com.deradoesstuff.wanderlens.feature.explore

/**
 * Coordinated UI interaction modes for the Explore screen.
 */
enum class ExploreUiMode {
    EXPLORE,
    SEARCH,
    NEARBY_DISCOVERY,
    PLACE_DETAILS,
    ROUTE_PLANNING,
    ROUTE_PREVIEW
}

/**
 * Target intent for search results when selected in different workflows.
 */
enum class SearchTarget {
    GENERAL,
    ORIGIN,
    DESTINATION,
    STOP
}
