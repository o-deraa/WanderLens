package com.deradoesstuff.wanderlens.domain.model

/**
 * Standard POI and search categories used in WanderLens.
 *
 * Provider-independent: maps to/from Geoapify categories (`catering`, `tourism`, `accommodation`,
 * `commercial`, `entertainment`, etc.).
 */
enum class PlaceCategory(val label: String, val geoapifyCategory: String) {
    TOURISM("Attraction", "tourism"),
    CATERING("Food & Drink", "catering"),
    ACCOMMODATION("Stay", "accommodation"),
    SHOPPING("Shopping", "commercial"),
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
