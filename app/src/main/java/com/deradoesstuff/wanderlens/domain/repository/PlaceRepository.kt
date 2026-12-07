package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place

/**
 * Provider-independent interface for geocoding and place search.
 *
 * Free of Retrofit, Geoapify, or OkHttp types so ViewModels remain unit-testable with mock
 * implementations.
 */
interface PlaceRepository {

    /**
     * Search places matching [query], optionally biased toward [biasPoint] (e.g. current viewport).
     *
     * Result is limited to [limit] items (default 10).
     */
    suspend fun searchPlaces(
        query: String,
        biasPoint: GeoPoint? = null,
        limit: Int = 10,
    ): GeocodingResult<List<Place>>

    /** Resolve human-readable place details and street address for [point]. */
    suspend fun reverseGeocode(point: GeoPoint): GeocodingResult<Place>
}
