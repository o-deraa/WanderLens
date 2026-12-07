package com.deradoesstuff.wanderlens.data.api.dto

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Route
import com.deradoesstuff.wanderlens.domain.model.RouteLeg
import com.deradoesstuff.wanderlens.domain.model.RouteWaypoint
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class GeoapifyRoutingResponseDto(
    @SerialName("type") val type: String = "FeatureCollection",
    @SerialName("features") val features: List<GeoapifyRouteFeatureDto> = emptyList(),
)

@Serializable
data class GeoapifyRouteFeatureDto(
    @SerialName("properties") val properties: GeoapifyRoutePropertiesDto = GeoapifyRoutePropertiesDto(),
    @SerialName("geometry") val geometry: GeoapifyRouteGeometryDto? = null,
)

@Serializable
data class GeoapifyRoutePropertiesDto(
    @SerialName("distance") val distance: Double = 0.0,
    @SerialName("time") val time: Double = 0.0,
    @SerialName("legs") val legs: List<GeoapifyRouteLegDto> = emptyList(),
)

@Serializable
data class GeoapifyRouteLegDto(
    @SerialName("distance") val distance: Double = 0.0,
    @SerialName("time") val time: Double = 0.0,
)

@Serializable
data class GeoapifyRouteGeometryDto(
    @SerialName("type") val type: String = "LineString",
    @SerialName("coordinates") val coordinates: JsonElement? = null,
) {
    constructor(coords: List<List<Double>>) : this(
        type = "LineString",
        coordinates = Json.parseToJsonElement(
            Json.encodeToString(
                ListSerializer(ListSerializer(kotlinx.serialization.serializer<Double>())),
                coords,
            ),
        ),
    )
}

fun GeoapifyRoutingResponseDto.toRouteOrNull(
    waypoints: List<RouteWaypoint>,
    travelMode: TravelMode,
): Route? {
    val feature = features.firstOrNull() ?: return null
    val geom = feature.geometry ?: return null
    val elem = geom.coordinates ?: return null

    val points = mutableListOf<GeoPoint>()
    if (elem is JsonArray) {
        for (item in elem) {
            if (item is JsonArray) {
                // Check if item is [lon, lat] coordinate pair
                if (item.size >= 2 && item[0] is JsonPrimitive && item[1] is JsonPrimitive) {
                    val lon = item[0].jsonPrimitive.doubleOrNull ?: continue
                    val lat = item[1].jsonPrimitive.doubleOrNull ?: continue
                    points.add(GeoPoint.clamped(lat, lon))
                } else {
                    // MultiLineString: item is a list of coordinate pairs
                    for (subItem in item) {
                        if (subItem is JsonArray && subItem.size >= 2) {
                            val lon = subItem[0].jsonPrimitive.doubleOrNull ?: continue
                            val lat = subItem[1].jsonPrimitive.doubleOrNull ?: continue
                            points.add(GeoPoint.clamped(lat, lon))
                        }
                    }
                }
            }
        }
    }
    if (points.isEmpty()) return null

    val distanceMeters = feature.properties.distance
    val durationSeconds = feature.properties.time
    val legs = feature.properties.legs.map { leg ->
        RouteLeg(distanceMeters = leg.distance, durationSeconds = leg.time)
    }.ifEmpty {
        listOf(RouteLeg(distanceMeters = distanceMeters, durationSeconds = durationSeconds))
    }

    return Route(
        geometry = points,
        distanceMeters = distanceMeters,
        durationSeconds = durationSeconds,
        legs = legs,
        waypoints = waypoints,
        travelMode = travelMode,
    )
}
