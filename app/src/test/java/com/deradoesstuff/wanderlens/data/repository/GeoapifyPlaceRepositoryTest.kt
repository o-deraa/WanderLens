package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.GeoapifyApi
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyFeatureDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyGeocodeResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyGeometryDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyPropertiesDto
import com.deradoesstuff.wanderlens.data.quota.QuotaTracker
import com.deradoesstuff.wanderlens.domain.model.GeocodingError
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoapifyPlaceRepositoryTest {

    private class FakeGeoapifyApi(
        private val response: GeoapifyGeocodeResponseDto = GeoapifyGeocodeResponseDto(),
        private val throwError: Exception? = null,
    ) : GeoapifyApi {
        override suspend fun autocomplete(
            text: String,
            filter: String?,
            bias: String?,
            limit: Int,
            lang: String,
            apiKey: String,
        ): GeoapifyGeocodeResponseDto {
            if (throwError != null) throw throwError
            return response
        }

        override suspend fun reverseGeocode(
            latitude: Double,
            longitude: Double,
            lang: String,
            apiKey: String,
        ): GeoapifyGeocodeResponseDto {
            if (throwError != null) throw throwError
            return response
        }

        override suspend fun search(
            text: String,
            filter: String?,
            bias: String?,
            limit: Int,
            lang: String,
            apiKey: String,
        ): GeoapifyGeocodeResponseDto {
            if (throwError != null) throw throwError
            return response
        }

        override suspend fun places(
            categories: String,
            filter: String,
            bias: String?,
            limit: Int,
            lang: String,
            apiKey: String,
        ): GeoapifyGeocodeResponseDto {
            if (throwError != null) throw throwError
            return response
        }

        override suspend fun placeDetails(
            placeId: String,
            features: String,
            apiKey: String,
        ): GeoapifyGeocodeResponseDto {
            if (throwError != null) throw throwError
            return response
        }

        override suspend fun routing(
            waypoints: String,
            mode: String,
            format: String,
            apiKey: String,
        ): com.deradoesstuff.wanderlens.data.api.dto.GeoapifyRoutingResponseDto {
            if (throwError != null) throw throwError
            return com.deradoesstuff.wanderlens.data.api.dto.GeoapifyRoutingResponseDto()
        }
    }

    @Test
    fun missingApiKeyReturnsErrorWithoutCallingApi() = runBlocking {
        val api = FakeGeoapifyApi()
        val repo = GeoapifyPlaceRepository(api = api, apiKey = "", quotaTracker = QuotaTracker())

        val result = repo.searchPlaces("Surabaya")

        assertTrue(result is GeocodingResult.Error)
        assertEquals(GeocodingError.MissingApiKey, (result as GeocodingResult.Error).error)
    }

    @Test
    fun shortQueryReturnsEmptyListWithoutCallingApi() = runBlocking {
        val api = FakeGeoapifyApi()
        val repo = GeoapifyPlaceRepository(api = api, apiKey = "test_key", quotaTracker = QuotaTracker())

        val result = repo.searchPlaces("Su")

        assertTrue(result is GeocodingResult.Success)
        assertTrue((result as GeocodingResult.Success).data.isEmpty())
    }

    @Test
    fun successfulAutocompleteMapsToPlaces() = runBlocking {
        val dto = GeoapifyGeocodeResponseDto(
            features = listOf(
                GeoapifyFeatureDto(
                    properties = GeoapifyPropertiesDto(
                        placeId = "p1",
                        name = "Submarine Monument",
                        formatted = "Jl. Pemuda 39, Surabaya",
                        city = "Surabaya",
                        country = "Indonesia",
                        lat = -7.2655,
                        lon = 112.7508,
                        categories = listOf("tourism.attraction"),
                    ),
                    geometry = GeoapifyGeometryDto(coordinates = listOf(112.7508, -7.2655)),
                ),
            ),
        )
        val api = FakeGeoapifyApi(response = dto)
        val repo = GeoapifyPlaceRepository(api = api, apiKey = "test_key", quotaTracker = QuotaTracker())

        val result = repo.searchPlaces("Surabaya")

        assertTrue(result is GeocodingResult.Success)
        val places = (result as GeocodingResult.Success).data
        assertEquals(1, places.size)
        assertEquals("Submarine Monument", places[0].name)
        assertEquals(-7.2655, places[0].point.latitude, 1e-4)
        assertEquals(112.7508, places[0].point.longitude, 1e-4)
    }
}
