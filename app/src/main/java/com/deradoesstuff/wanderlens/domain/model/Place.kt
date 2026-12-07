package com.deradoesstuff.wanderlens.domain.model

/**
 * Framework-free representation of a place, point of interest, or search result.
 *
 * Used across ViewModels and UI; decoupled from any Geoapify DTO or MapLibre object.
 */
data class Place(
    val id: String,
    val name: String,
    val formattedAddress: String,
    val point: GeoPoint,
    val category: PlaceCategory = PlaceCategory.OTHER,
    val city: String? = null,
    val district: String? = null,
    val street: String? = null,
    val country: String? = null,
    val postcode: String? = null,
) {

    /** Short display title: place name or first line of address. */
    val displayTitle: String get() = name.ifBlank { street ?: formattedAddress.substringBefore(",") }

    /** Short display subtitle: address omitting the name. */
    val displaySubtitle: String
        get() {
            val parts = listOfNotNull(street, district, city, country).filter { it.isNotBlank() }
            return if (parts.isNotEmpty()) parts.joinToString(", ") else formattedAddress
        }
}
