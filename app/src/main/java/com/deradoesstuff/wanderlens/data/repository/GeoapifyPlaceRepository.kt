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
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * Geoapify implementation of [PlaceRepository].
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
            val response = api.autocomplete(
                text = trimmed,
                bias = biasParam,
                limit = limit.coerceIn(1, MAX_LIMIT),
                apiKey = apiKey,
            )
            quotaTracker.recordUsage(credits = 1)
            val places = response.features.mapNotNull { it.toPlaceOrNull() }.distinctBy { it.id }
            GeocodingResult.Success(places)
        } catch (e: HttpException) {
            handleHttpException(e)
        } catch (e: IOException) {
            GeocodingResult.Error(GeocodingError.NetworkError(e.message ?: "Network error"))
        } catch (e: SerializationException) {
            GeocodingResult.Error(GeocodingError.MalformedResponse(e.message ?: "Invalid JSON"))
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
            val response = api.search(
                text = trimmed,
                bias = biasParam,
                limit = limit.coerceIn(1, 50),
                apiKey = apiKey,
            )
            quotaTracker.recordUsage(credits = 1)
            val places = response.features.mapNotNull { it.toPlaceOrNull() }.distinctBy { it.id }
            GeocodingResult.Success(places)
        } catch (e: HttpException) {
            handleHttpException(e)
        } catch (e: IOException) {
            GeocodingResult.Error(GeocodingError.NetworkError(e.message ?: "Network error"))
        } catch (e: SerializationException) {
            GeocodingResult.Error(GeocodingError.MalformedResponse(e.message ?: "Invalid JSON"))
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
            val response = api.reverseGeocode(
                latitude = point.latitude,
                longitude = point.longitude,
                apiKey = apiKey,
            )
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
            val response = api.places(
                categories = categoryString,
                filter = filterParam,
                bias = biasParam,
                limit = limit.coerceIn(1, 50),
                apiKey = apiKey,
            )
            quotaTracker.recordUsage(credits = 1)
            val places = response.features.mapNotNull { it.toPlaceOrNull() }.distinctBy { it.id }
            GeocodingResult.Success(places)
        } catch (e: HttpException) {
            handleHttpException(e)
        } catch (e: IOException) {
            GeocodingResult.Error(GeocodingError.NetworkError(e.message ?: "Network error"))
        } catch (e: SerializationException) {
            GeocodingResult.Error(GeocodingError.MalformedResponse(e.message ?: "Invalid JSON"))
        } catch (e: Exception) {
            GeocodingResult.Error(GeocodingError.Unknown(e.message ?: "Unexpected error"))
        }
    }

    override suspend fun getPlaceDetails(placeId: String): GeocodingResult<Place> {
        if (apiKey.isBlank()) {
            return GeocodingResult.Error(GeocodingError.MissingApiKey)
        }

        if (placeId.isBlank()) {
            return GeocodingResult.Error(GeocodingError.Unknown("Invalid place ID"))
        }

        if (!quotaTracker.canRequest(estimatedCredits = 1)) {
            return GeocodingResult.Error(GeocodingError.QuotaExhausted)
        }

        return try {
            val response = api.placeDetails(placeId = placeId, apiKey = apiKey)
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
        } catch (e: Exception) {
            GeocodingResult.Error(GeocodingError.Unknown(e.message ?: "Unexpected error"))
        }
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
