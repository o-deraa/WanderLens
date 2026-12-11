package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.GeoapifyApi
import com.deradoesstuff.wanderlens.data.api.dto.toRouteOrNull
import com.deradoesstuff.wanderlens.data.quota.QuotaTracker
import com.deradoesstuff.wanderlens.domain.model.GeocodingError
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.Route
import com.deradoesstuff.wanderlens.domain.model.RouteWaypoint
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.repository.RoutingRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * Geoapify implementation of [RoutingRepository].
 */
class GeoapifyRoutingRepository(
    private val api: GeoapifyApi,
    private val apiKey: String,
    private val quotaTracker: QuotaTracker = QuotaTracker(),
) : RoutingRepository {

    override suspend fun calculateRoute(
        waypoints: List<RouteWaypoint>,
        mode: TravelMode,
    ): GeocodingResult<Route> {
        if (!mode.routable) {
            return GeocodingResult.Error(GeocodingError.Unknown("Public transit routing is not available here."))
        }
        if (waypoints.size < 2) {
            return GeocodingResult.Error(GeocodingError.Unknown("At least two waypoints are required for routing."))
        }
        if (waypoints.size > 10) {
            return GeocodingResult.Error(GeocodingError.Unknown("Maximum 10 waypoints allowed per route."))
        }

        if (apiKey.isBlank()) {
            return GeocodingResult.Error(GeocodingError.MissingApiKey)
        }

        if (!quotaTracker.canRequest(estimatedCredits = 1)) {
            return GeocodingResult.Error(GeocodingError.QuotaExhausted)
        }

        val waypointsParam = waypoints.joinToString("|") { "${it.point.latitude},${it.point.longitude}" }

        return try {
            val response = executeWithRetry {
                api.routing(
                    waypoints = waypointsParam,
                    mode = mode.apiValue,
                    apiKey = apiKey,
                )
            }
            quotaTracker.recordUsage(credits = 1)
            val route = response.toRouteOrNull(waypoints, mode)
                ?: return GeocodingResult.Error(GeocodingError.Unknown("No route found between the specified waypoints."))
            GeocodingResult.Success(route)
        } catch (e: HttpException) {
            handleHttpException(e)
        } catch (e: IOException) {
            GeocodingResult.Error(GeocodingError.NetworkError(e.message ?: "Network error"))
        } catch (e: SerializationException) {
            GeocodingResult.Error(GeocodingError.MalformedResponse(e.message ?: "Invalid JSON"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GeocodingResult.Error(GeocodingError.Unknown(e.message ?: "Unexpected error"))
        }
    }

    private suspend fun <T> executeWithRetry(
        maxAttempts: Int = 2,
        block: suspend () -> T,
    ): T {
        var lastError: Throwable? = null
        for (attempt in 1..maxAttempts) {
            try {
                return block()
            } catch (e: HttpException) {
                lastError = e
                if (e.code() in listOf(502, 503, 504) && attempt < maxAttempts) {
                    val retryAfterSeconds = e.response()?.headers()?.get("Retry-After")?.toLongOrNull() ?: (attempt * 1L)
                    delay((retryAfterSeconds * 1000L).coerceAtMost(3000L))
                } else {
                    throw e
                }
            } catch (e: IOException) {
                lastError = e
                if (attempt < maxAttempts) {
                    delay(attempt * 500L)
                } else {
                    throw e
                }
            }
        }
        throw lastError ?: IOException("Request failed after retries")
    }

    private fun handleHttpException(e: HttpException): GeocodingResult.Error = when (e.code()) {
        401, 403 -> GeocodingResult.Error(GeocodingError.MissingApiKey)
        429 -> GeocodingResult.Error(GeocodingError.QuotaExhausted)
        in 500..599 -> GeocodingResult.Error(GeocodingError.ServerError(e.code(), e.message()))
        else -> GeocodingResult.Error(GeocodingError.Unknown("HTTP ${e.code()}: ${e.message()}"))
    }
}
