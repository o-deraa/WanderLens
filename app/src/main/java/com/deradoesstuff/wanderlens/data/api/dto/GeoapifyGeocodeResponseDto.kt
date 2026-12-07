package com.deradoesstuff.wanderlens.data.api.dto

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GeoapifyGeocodeResponseDto(
    @SerialName("type") val type: String = "FeatureCollection",
    @SerialName("features") val features: List<GeoapifyFeatureDto> = emptyList(),
)

@Serializable
data class GeoapifyFeatureDto(
    @SerialName("type") val type: String = "Feature",
    @SerialName("properties") val properties: GeoapifyPropertiesDto = GeoapifyPropertiesDto(),
    @SerialName("geometry") val geometry: GeoapifyGeometryDto? = null,
)

@Serializable
data class GeoapifyPropertiesDto(
    @SerialName("place_id") val placeId: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("formatted") val formatted: String? = null,
    @SerialName("country") val country: String? = null,
    @SerialName("city") val city: String? = null,
    @SerialName("district") val district: String? = null,
    @SerialName("suburb") val suburb: String? = null,
    @SerialName("street") val street: String? = null,
    @SerialName("housenumber") val houseNumber: String? = null,
    @SerialName("postcode") val postcode: String? = null,
    @SerialName("lat") val lat: Double? = null,
    @SerialName("lon") val lon: Double? = null,
    @SerialName("category") val category: String? = null,
    @SerialName("categories") val categories: List<String> = emptyList(),
)

@Serializable
data class GeoapifyGeometryDto(
    @SerialName("type") val type: String = "Point",
    @SerialName("coordinates") val coordinates: List<Double> = emptyList(),
)

/** Converts DTO to domain model [Place]. */
fun GeoapifyFeatureDto.toPlaceOrNull(): Place? {
    val props = properties
    val latitude = props.lat
        ?: geometry?.coordinates?.getOrNull(1)
        ?: return null
    val longitude = props.lon
        ?: geometry?.coordinates?.getOrNull(0)
        ?: return null

    val rawId = props.placeId
        ?: "geoapify_${latitude}_${longitude}"

    val formattedAddress = props.formatted
        ?: listOfNotNull(props.name, props.street, props.city, props.country)
            .filter { it.isNotBlank() }
            .joinToString(", ")
            .ifBlank { "Coordinates (${latitude}, ${longitude})" }

    val placeName = props.name
        ?: props.street
        ?: props.district
        ?: formattedAddress.substringBefore(",")

    val category = props.categories.firstNotNullOfOrNull { PlaceCategory.fromGeoapifyString(it) }
        ?: PlaceCategory.fromGeoapifyString(props.category)

    return Place(
        id = rawId,
        name = placeName,
        formattedAddress = formattedAddress,
        point = GeoPoint.clamped(latitude, longitude),
        category = category,
        city = props.city,
        district = props.district ?: props.suburb,
        street = props.street,
        country = props.country,
        postcode = props.postcode,
    )
}
