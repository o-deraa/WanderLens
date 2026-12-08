package com.deradoesstuff.wanderlens.domain.model

/**
 * Standard POI and search categories used in WanderLens.
 *
 * Provider-independent: maps to/from Geoapify categories.
 */
enum class PlaceCategory(val label: String, val geoapifyCategory: String) {
    CATERING("Food & Drink", "catering"),
    CAFES("Cafés", "catering.cafe"),
    TOURISM("Attractions", "tourism"),
    ACCOMMODATION("Hotels", "accommodation"),
    PARKS("Parks", "leisure.park"),
    SHOPPING("Shopping", "commercial"),
    TRANSPORT("Transport", "public_transport"),
    HOSPITALS("Hospitals", "healthcare"),
    ENTERTAINMENT("Entertainment", "entertainment"),
    SERVICES("Services", "service"),
    OTHER("Place", "building");

    companion object {
        fun fromGeoapifyString(raw: String?): PlaceCategory {
            val lower = raw?.lowercase().orEmpty()
            if (lower.isBlank()) return OTHER
            return entries.firstOrNull { lower.contains(it.geoapifyCategory) } ?: OTHER
        }
    }
}
