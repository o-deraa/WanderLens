package com.deradoesstuff.wanderlens.domain.model

/**
 * Domain outcome for geospatial network requests.
 *
 * Typed errors allow ViewModels to distinguish quota exhaustion, missing API keys, network
 * outages, and server errors without parsing raw HTTP exception messages.
 */
sealed interface GeocodingResult<out T> {
    data class Success<out T>(val data: T) : GeocodingResult<T>
    data class Error(val error: GeocodingError) : GeocodingResult<Nothing>
}

sealed interface GeocodingError {
    /** `GEOAPIFY_API_KEY` was not configured in `local.properties` or BuildConfig. */
    data object MissingApiKey : GeocodingError

    /** Local daily credit budget or HTTP 429 quota exhaustion. */
    data object QuotaExhausted : GeocodingError

    /** Network connection lost, timeout, or DNS failure. */
    data class NetworkError(val message: String) : GeocodingError

    /** HTTP 5xx or server response failure. */
    data class ServerError(val code: Int, val message: String) : GeocodingError

    /** Malformed JSON or unexpected response structure. */
    data class MalformedResponse(val message: String) : GeocodingError

    /** Generic unexpected failure. */
    data class Unknown(val message: String) : GeocodingError
}

/** Human-readable explanation suitable for UI status banners. */
fun GeocodingError.userFacingMessage(): String = when (this) {
    is GeocodingError.MissingApiKey -> "Geoapify API key is missing. Add GEOAPIFY_API_KEY to local.properties."
    is GeocodingError.QuotaExhausted -> "Daily free search quota reached (3,000 credits/day). Try again tomorrow."
    is GeocodingError.NetworkError -> "Network unavailable: $message"
    is GeocodingError.ServerError -> "Server error ($code): $message"
    is GeocodingError.MalformedResponse -> "Unable to parse search response."
    is GeocodingError.Unknown -> "Search error: $message"
}
