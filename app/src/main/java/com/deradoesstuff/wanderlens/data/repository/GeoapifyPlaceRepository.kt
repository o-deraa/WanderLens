package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.GeoapifyApi
import com.deradoesstuff.wanderlens.data.api.dto.toPlaceOrNull
import com.deradoesstuff.wanderlens.data.quota.QuotaTracker
import com.deradoesstuff.wanderlens.domain.model.GeocodingError
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.repository.PlaceRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * Geoapify implementation of [PlaceRepository].
 *
 * Handles API keys, credit quota tracking via [QuotaTracker], bounded retries for transient HTTP errors,
 * DTO-to-domain mapping, and typed error results.
 */
class GeoapifyPlaceRepository(
    private val api: GeoapifyApi,
    private val apiKey: String,
    private val quotaTracker: QuotaTracker = QuotaTracker(),
) : PlaceRepository {

    override suspend fun searchPlaces(
        query: String,
        biasPoint: GeoPoint?,
        limit: Int,
    ): GeocodingResult<List<Place>> {
        val trimmed = query.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) {
            return GeocodingResult.Success(emptyList())
        }

        if (apiKey.isBlank()) {
            return GeocodingResult.Error(GeocodingError.MissingApiKey)
        }

        if (!quotaTracker.canRequest(estimatedCredits = 1)) {
            return GeocodingResult.Error(GeocodingError.QuotaExhausted)
        }

        val biasParam = biasPoint?.let { "proximity:${it.longitude},${it.latitude}" }

        return try {
            val response = executeWithRetry {
                api.autocomplete(
                    text = trimmed,
                    bias = biasParam,
                    limit = limit.coerceIn(1, MAX_LIMIT),
                    apiKey = apiKey,
                )
            }
            quotaTracker.recordUsage(credits = 1)
            val places = response.features.mapNotNull { it.toPlaceOrNull() }.distinctBy { it.id }
            GeocodingResult.Success(places)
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

    override suspend fun fullSearch(
        query: String,
        biasPoint: GeoPoint?,
        limit: Int,
    ): GeocodingResult<List<Place>> {
        val trimmed = query.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) {
            return GeocodingResult.Success(emptyList())
        }

        if (apiKey.isBlank()) {
            return GeocodingResult.Error(GeocodingError.MissingApiKey)
        }

        if (!quotaTracker.canRequest(estimatedCredits = 1)) {
            return GeocodingResult.Error(GeocodingError.QuotaExhausted)
        }

        val biasParam = biasPoint?.let { "proximity:${it.longitude},${it.latitude}" }

        return try {
            val response = executeWithRetry {
                api.search(
                    text = trimmed,
                    bias = biasParam,
                    limit = limit.coerceIn(1, 50),
                    apiKey = apiKey,
                )
            }
            quotaTracker.recordUsage(credits = 1)
            val places = response.features.mapNotNull { it.toPlaceOrNull() }.distinctBy { it.id }
            GeocodingResult.Success(places)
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

    override suspend fun reverseGeocode(point: GeoPoint): GeocodingResult<Place> {
        if (apiKey.isBlank()) {
            return GeocodingResult.Error(GeocodingError.MissingApiKey)
        }

        if (!quotaTracker.canRequest(estimatedCredits = 1)) {
            return GeocodingResult.Error(GeocodingError.QuotaExhausted)
        }

        return try {
            val response = executeWithRetry {
                api.reverseGeocode(
                    latitude = point.latitude,
                    longitude = point.longitude,
                    apiKey = apiKey,
                )
            }
            quotaTracker.recordUsage(credits = 1)
            val firstPlace = response.features.firstNotNullOfOrNull { it.toPlaceOrNull() }
                ?: Place(
                    id = "reverse_${point.latitude}_${point.longitude}",
                    name = "Selected Location",
                    formattedAddress = point.toDisplayString(),
                    point = point,
                )
            GeocodingResult.Success(firstPlace)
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

    override suspend fun searchNearby(
        categories: List<String>,
        center: GeoPoint,
        radiusMeters: Double,
        limit: Int,
    ): GeocodingResult<List<Place>> {
        if (apiKey.isBlank()) {
            return GeocodingResult.Error(GeocodingError.MissingApiKey)
        }

        if (categories.isEmpty()) {
            return GeocodingResult.Success(emptyList())
        }

        if (!quotaTracker.canRequest(estimatedCredits = 1)) {
            return GeocodingResult.Error(GeocodingError.QuotaExhausted)
        }

        val categoryString = categories.joinToString(",")
        val filterParam = "circle:${center.longitude},${center.latitude},${radiusMeters.toInt()}"
        val biasParam = "proximity:${center.longitude},${center.latitude}"

        return try {
            val response = executeWithRetry {
                api.places(
                    categories = categoryString,
                    filter = filterParam,
                    bias = biasParam,
                    limit = limit.coerceIn(1, 50),
                    apiKey = apiKey,
                )
            }
            quotaTracker.recordUsage(credits = 1)
            val places = response.features.mapNotNull { it.toPlaceOrNull() }.distinctBy { it.id }
            GeocodingResult.Success(places)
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

    override suspend fun getPlaceDetails(placeId: String): GeocodingResult<Place> {
        if (placeId.isBlank() || placeId.startsWith("user_") || placeId.startsWith("gps_") || !placeId.contains("geoapify")) {
            return GeocodingResult.Success(
                Place(
                    id = placeId,
                    name = "Current Location",
                    formattedAddress = "GPS Fix coordinate",
                    point = GeoPoint(0.0, 0.0),
                ),
            )
        }

        if (apiKey.isBlank()) {
            return GeocodingResult.Error(GeocodingError.MissingApiKey)
        }

        if (!quotaTracker.canRequest(estimatedCredits = 1)) {
            return GeocodingResult.Error(GeocodingError.QuotaExhausted)
        }

        return try {
            val response = executeWithRetry {
                api.placeDetails(placeId = placeId, apiKey = apiKey)
            }
            quotaTracker.recordUsage(credits = 1)
            val place = response.features.firstNotNullOfOrNull { it.toPlaceOrNull() }
                ?: return GeocodingResult.Error(GeocodingError.Unknown("Place details not found"))
            GeocodingResult.Success(place)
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

    companion object {
        const val MIN_QUERY_LENGTH = 3
        const val MAX_LIMIT = 30
    }
}
