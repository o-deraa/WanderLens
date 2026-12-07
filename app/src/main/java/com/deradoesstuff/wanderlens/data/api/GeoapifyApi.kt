package com.deradoesstuff.wanderlens.data.api

import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyGeocodeResponseDto
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Retrofit service interface for Geoapify Geocoding API endpoints.
 *
 * Uses Kotlinx Serialization DTOs.
 */
interface GeoapifyApi {

    @GET("v1/geocode/autocomplete")
    suspend fun autocomplete(
        @Query("text") text: String,
        @Query("filter") filter: String? = null,
        @Query("bias") bias: String? = null,
        @Query("limit") limit: Int = 10,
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

    companion object {
        const val BASE_URL = "https://api.geoapify.com/"
    }
}
