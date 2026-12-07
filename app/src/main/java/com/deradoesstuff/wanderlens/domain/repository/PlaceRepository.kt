package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place

/**
 * Provider-independent interface for geocoding, autocomplete search, full search,
 * nearby POI discovery, and place details.
 */
interface PlaceRepository {

    /** Autocomplete search (limit 15) for live dropdown suggestions. */
    suspend fun searchPlaces(
        query: String,
        biasPoint: GeoPoint? = null,
        limit: Int = 15,
    ): GeocodingResult<List<Place>>

    /** Full search (limit 30) for explicit search submission. */
    suspend fun fullSearch(
        query: String,
        biasPoint: GeoPoint? = null,
        limit: Int = 30,
    ): GeocodingResult<List<Place>>

    /** Resolve human-readable place details and street address for [point] (reverse geocoding). */
    suspend fun reverseGeocode(point: GeoPoint): GeocodingResult<Place>

    /** Nearby POI discovery around [center] within [radiusMeters] matching [categories]. */
    suspend fun searchNearby(
        categories: List<String>,
        center: GeoPoint,
        radiusMeters: Double,
        limit: Int = 20,
    ): GeocodingResult<List<Place>>

    /** Fetch extended place details using stable [placeId]. */
    suspend fun getPlaceDetails(placeId: String): GeocodingResult<Place>
}
