package com.deradoesstuff.wanderlens.data.api

import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyGeocodeResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyRoutingResponseDto
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Retrofit service interface for Geoapify Geocoding and Places API endpoints.
 *
 * Uses Kotlinx Serialization DTOs.
 */
interface GeoapifyApi {

    @GET("v1/geocode/autocomplete")
    suspend fun autocomplete(
        @Query("text") text: String,
        @Query("filter") filter: String? = null,
        @Query("bias") bias: String? = null,
        @Query("limit") limit: Int = 15,
        @Query("lang") lang: String = "id",
        @Query("apiKey") apiKey: String,
    ): GeoapifyGeocodeResponseDto

    @GET("v1/geocode/search")
    suspend fun search(
        @Query("text") text: String,
        @Query("filter") filter: String? = null,
        @Query("bias") bias: String? = null,
        @Query("limit") limit: Int = 30,
        @Query("lang") lang: String = "id",
        @Query("apiKey") apiKey: String,
    ): GeoapifyGeocodeResponseDto

    @GET("v1/geocode/reverse")
    suspend fun reverseGeocode(
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double,
        @Query("lang") lang: String = "id",
        @Query("apiKey") apiKey: String,
    ): GeoapifyGeocodeResponseDto

    @GET("v2/places")
    suspend fun places(
        @Query("categories") categories: String,
        @Query("filter") filter: String,
        @Query("bias") bias: String? = null,
        @Query("limit") limit: Int = 20,
        @Query("lang") lang: String = "id",
        @Query("apiKey") apiKey: String,
    ): GeoapifyGeocodeResponseDto

    @GET("v2/place-details")
    suspend fun placeDetails(
        @Query("id") placeId: String,
        @Query("features") features: String = "details",
        @Query("apiKey") apiKey: String,
    ): GeoapifyGeocodeResponseDto

    @GET("v1/routing")
    suspend fun routing(
        @Query("waypoints") waypoints: String,
        @Query("mode") mode: String,
        @Query("format") format: String = "geojson",
        @Query("apiKey") apiKey: String,
    ): GeoapifyRoutingResponseDto

    companion object {
        const val BASE_URL = "https://api.geoapify.com/"
    }
}
