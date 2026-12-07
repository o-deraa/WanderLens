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
 *
 * Checks `GEOAPIFY_API_KEY`, reserves credits via [QuotaTracker], maps DTOs to domain models, and
 * maps exceptions to typed [GeocodingError]s.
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

        val filterParam = biasPoint?.let { "circle:${it.longitude},${it.latitude},${BIAS_RADIUS_METERS}" }
        val biasParam = biasPoint?.let { "proximity:${it.longitude},${it.latitude}" }

        return try {
            val response = api.autocomplete(
                text = trimmed,
                filter = filterParam,
                bias = biasParam,
                limit = limit.coerceIn(1, MAX_LIMIT),
                apiKey = apiKey,
            )
            quotaTracker.recordUsage(credits = 1)
            val places = response.features.mapNotNull { it.toPlaceOrNull() }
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

    private fun handleHttpException(e: HttpException): GeocodingResult.Error = when (e.code()) {
        401, 403 -> GeocodingResult.Error(GeocodingError.MissingApiKey)
        429 -> GeocodingResult.Error(GeocodingError.QuotaExhausted)
        in 500..599 -> GeocodingResult.Error(GeocodingError.ServerError(e.code(), e.message()))
        else -> GeocodingResult.Error(GeocodingError.Unknown("HTTP ${e.code()}: ${e.message()}"))
    }

    companion object {
        const val MIN_QUERY_LENGTH = 3
        const val BIAS_RADIUS_METERS = 50_000
        const val MAX_LIMIT = 20
    }
}
