package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.GeoapifyApi
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyGeocodeResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyRouteFeatureDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyRouteGeometryDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyRoutePropertiesDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoapifyRoutingResponseDto
import com.deradoesstuff.wanderlens.data.quota.QuotaTracker
import com.deradoesstuff.wanderlens.domain.model.GeocodingError
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.RouteWaypoint
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoapifyRoutingRepositoryTest {

    private class FakeRoutingApi(
        private val response: GeoapifyRoutingResponseDto = GeoapifyRoutingResponseDto(),
        private val throwError: Exception? = null,
    ) : GeoapifyApi {
        override suspend fun autocomplete(text: String, filter: String?, bias: String?, limit: Int, lang: String, apiKey: String) = GeoapifyGeocodeResponseDto()
        override suspend fun search(text: String, filter: String?, bias: String?, limit: Int, lang: String, apiKey: String) = GeoapifyGeocodeResponseDto()
        override suspend fun reverseGeocode(latitude: Double, longitude: Double, lang: String, apiKey: String) = GeoapifyGeocodeResponseDto()
        override suspend fun places(categories: String, filter: String, bias: String?, limit: Int, lang: String, apiKey: String) = GeoapifyGeocodeResponseDto()
        override suspend fun placeDetails(placeId: String, features: String, apiKey: String) = GeoapifyGeocodeResponseDto()

        override suspend fun routing(waypoints: String, mode: String, format: String, apiKey: String): GeoapifyRoutingResponseDto {
            if (throwError != null) throw throwError
            return response
        }
    }

    @Test
    fun insufficientWaypointsReturnsError() = runBlocking {
        val api = FakeRoutingApi()
        val repo = GeoapifyRoutingRepository(api = api, apiKey = "test_key", quotaTracker = QuotaTracker())

        val result = repo.calculateRoute(listOf(RouteWaypoint(GeoPoint(0.0, 0.0), "Start")))

        assertTrue(result is GeocodingResult.Error)
    }

    @Test
    fun missingApiKeyReturnsError() = runBlocking {
        val api = FakeRoutingApi()
        val repo = GeoapifyRoutingRepository(api = api, apiKey = "", quotaTracker = QuotaTracker())

        val waypoints = listOf(
            RouteWaypoint(GeoPoint(0.0, 0.0), "Start"),
            RouteWaypoint(GeoPoint(1.0, 1.0), "End"),
        )
        val result = repo.calculateRoute(waypoints)

        assertTrue(result is GeocodingResult.Error)
        assertEquals(GeocodingError.MissingApiKey, (result as GeocodingResult.Error).error)
    }

    @Test
    fun successfulRoutingMapsToRouteModel() = runBlocking {
        val dto = GeoapifyRoutingResponseDto(
            features = listOf(
                GeoapifyRouteFeatureDto(
                    properties = GeoapifyRoutePropertiesDto(
                        distance = 1500.0,
                        time = 300.0,
                    ),
                    geometry = GeoapifyRouteGeometryDto(
                        coords = listOf(listOf(0.0, 0.0), listOf(1.0, 1.0)),
                    ),
                ),
            ),
        )
        val api = FakeRoutingApi(response = dto)
        val repo = GeoapifyRoutingRepository(api = api, apiKey = "test_key", quotaTracker = QuotaTracker())

        val waypoints = listOf(
            RouteWaypoint(GeoPoint(0.0, 0.0), "Start"),
            RouteWaypoint(GeoPoint(1.0, 1.0), "End"),
        )
        val result = repo.calculateRoute(waypoints, TravelMode.DRIVE)

        assertTrue(result is GeocodingResult.Success)
        val route = (result as GeocodingResult.Success).data
        assertEquals(1500.0, route.distanceMeters, 1e-4)
        assertEquals(300.0, route.durationSeconds, 1e-4)
        assertEquals(2, route.geometry.size)
        assertEquals(TravelMode.DRIVE, route.travelMode)
    }
}
