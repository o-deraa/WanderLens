package com.deradoesstuff.wanderlens.domain.model

/**
 * Framework-free AI domain models.
 *
 * Provider identity, fallback status, grounding and usage are carried explicitly so the UI never
 * has to guess where an answer came from or how trustworthy its geography is.
 */

/** AI provider. Unknown values from a newer backend degrade to [UNKNOWN] instead of crashing. */
enum class AiProvider(val wireName: String, val label: String) {
    GEMINI("gemini", "Gemini"),
    GROQ("groq", "Groq"),
    NUTARALINE("nutaraline", "Nutaraline"),
    UNKNOWN("", "Unknown");

    companion object {
        fun fromWire(raw: String?): AiProvider =
            entries.firstOrNull { it != UNKNOWN && it.wireName.equals(raw, ignoreCase = true) }
                ?: UNKNOWN
    }
}

/** How much of an answer is backed by verified provider data. */
enum class AiGrounding(val wireName: String) {
    /** Geospatial facts came from tools and no tool failed. */
    VERIFIED("verified"),

    /** Some facts verified, but at least one tool failed. */
    PARTIAL("partial"),

    /** No map data was retrieved; treat the answer as unverified. */
    UNVERIFIED("unverified"),

    UNKNOWN("");

    companion object {
        fun fromWire(raw: String?): AiGrounding =
            entries.firstOrNull { it != UNKNOWN && it.wireName.equals(raw, ignoreCase = true) }
                ?: UNKNOWN
    }
}

/** Token counts reported by the backend, when available. */
data class AiUsage(
    val promptTokens: Int? = null,
    val outputTokens: Int? = null,
    val thoughtTokens: Int? = null,
    val totalTokens: Int? = null,
)

/** A place returned by the backend's geospatial tools. Always provider-sourced. */
data class VerifiedPlace(
    val placeId: String,
    val name: String,
    val formattedAddress: String,
    val point: GeoPoint,
    val category: PlaceCategory = PlaceCategory.OTHER,
    val city: String? = null,
    val district: String? = null,
    val country: String? = null,
    val openingHours: String? = null,
    val attribution: String? = null,
) {
    /** Short subtitle for the place card. */
    val displaySubtitle: String
        get() {
            val parts = listOfNotNull(district, city, country).filter { it.isNotBlank() }
            return if (parts.isNotEmpty()) parts.joinToString(", ") else formattedAddress
        }
}

/** A routed path. [distanceMeters] is the routed length, not the straight line. */
data class AiRoute(
    /** Wire travel mode: walk, drive, bicycle or transit. */
    val mode: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val straightLineDistanceMeters: Double,
    val attribution: String? = null,
) {
    /** Display label for the travel mode. */
    val modeLabel: String
        get() = when (mode.lowercase()) {
            "walk" -> "Walking"
            "drive" -> "Driving"
            "bicycle" -> "Cycling"
            "transit" -> "Transit"
            else -> mode.replaceFirstChar { it.uppercase() }
        }
}

/** Where a fact or sentence came from. */
data class AiSource(
    val provider: AiProvider,
    val detail: String,
    val attribution: String? = null,
)

/** One tool call the backend executed, for transparency. */
data class AiToolCall(
    val name: String,
    val status: String,
    val errorKind: String? = null,
    val resultCount: Int = 0,
)

/** A grounded answer plus everything needed to render it honestly. */
data class GroundedAnswer(
    val answer: String,
    val grounding: AiGrounding,
    val places: List<VerifiedPlace> = emptyList(),
    val route: AiRoute? = null,
    val sources: List<AiSource> = emptyList(),
    val warnings: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val toolCalls: List<AiToolCall> = emptyList(),
    val provider: AiProvider = AiProvider.UNKNOWN,
    val model: String = "",
    val fallbackUsed: Boolean = false,
    val usage: AiUsage? = null,
    val requestId: String = "",
) {
    /** True when the answer contains no verified geography. */
    val hasVerifiedGeography: Boolean
        get() = grounding == AiGrounding.VERIFIED || grounding == AiGrounding.PARTIAL
}

/** Health of one provider as reported by the backend. */
data class ProviderState(
    val provider: AiProvider,
    val available: Boolean,
    val model: String,
    val circuitOpen: Boolean = false,
    val requestsRemaining: Long? = null,
    val tokensRemaining: Long? = null,
)

/** Backend AI availability, including provider routing state. */
data class AiStatus(
    val available: Boolean,
    val reason: String? = null,
    val primary: AiProvider = AiProvider.UNKNOWN,
    val fallback: AiProvider = AiProvider.UNKNOWN,
    val fallbackEnabled: Boolean = false,
    val modelIdentifier: String = "",
    val providers: List<ProviderState> = emptyList(),
    val geospatialAvailable: Boolean = false,
    val requestsRemaining: Long? = null,
    val maxHistoryMessages: Int = 10,
    val groundedChatEnabled: Boolean = false,
) {
    /** The provider that will serve the next request, if any. */
    val activeProvider: AiProvider
        get() = providers.firstOrNull { it.available }?.provider ?: primary
}

/** One turn in the local conversation. */
data class AiMessage(
    val id: Long,
    val role: AiRole,
    val text: String,
    val places: List<VerifiedPlace> = emptyList(),
    val route: AiRoute? = null,
    val sources: List<AiSource> = emptyList(),
    val warnings: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val grounding: AiGrounding = AiGrounding.UNKNOWN,
    val provider: AiProvider = AiProvider.UNKNOWN,
    val model: String = "",
    val fallbackUsed: Boolean = false,
    val isError: Boolean = false,
    val retryable: Boolean = false,
)

enum class AiRole { USER, ASSISTANT }

/** Result wrapper with typed AI failures. */
sealed interface AiResult<out T> {
    data class Success<out T>(val data: T) : AiResult<T>
    data class Failure(val error: AiError) : AiResult<Nothing>
}

/** Typed AI failures, mapped from the backend error envelope or transport problems. */
sealed interface AiError {
    /** Both providers are down, or no credentials are configured. */
    data class Unavailable(val message: String) : AiError

    /**
     * Free-tier quota is exhausted, or the provider is rate limiting.
     *
     * [retryAfterSeconds] is the provider's own interval when it supplied one. A 429 on a free
     * tier is usually a per-minute limit, not the day's budget, so the UI must not tell the user
     * to come back tomorrow when the real wait is seconds.
     */
    data class QuotaExhausted(
        val message: String,
        val retryAfterSeconds: Int? = null,
    ) : AiError

    /** Backend could not reach any provider in time. */
    data class Timeout(val message: String) : AiError

    /** Backend is unreachable: not started, wrong host, or no network. */
    data class NetworkUnavailable(val message: String) : AiError

    /** Provider-side failure (5xx). */
    data class ProviderError(val message: String, val retryable: Boolean) : AiError

    /** The answer could not be parsed or validated. */
    data class MalformedResponse(val message: String) : AiError

    /** The backend rejected the request (4xx other than 429). */
    data class InvalidRequest(val message: String) : AiError

    /**
     * The session was rejected (401). Signing in again is the only fix, so this must never be
     * reported as a rejected request or an AI failure. Local data is untouched.
     */
    data class SessionRejected(val message: String) : AiError

    /** The caller cancelled the request. */
    data object Cancelled : AiError

    data class Unknown(val message: String) : AiError
}

/** Whether the user can usefully press "Retry" for this error. */
val AiError.isRetryable: Boolean
    get() = when (this) {
        is AiError.NetworkUnavailable -> true
        is AiError.Timeout -> true
        is AiError.ProviderError -> retryable
        is AiError.Unavailable -> true
        is AiError.QuotaExhausted -> false
        is AiError.MalformedResponse -> true
        is AiError.InvalidRequest -> false
        // Re-sending the same request cannot fix a rejected session.
        is AiError.SessionRejected -> false
        AiError.Cancelled -> false
        is AiError.Unknown -> true
    }

/** Human-readable, non-technical message suitable for the chat surface. */
fun AiError.userFacingMessage(): String = when (this) {
    is AiError.Unavailable ->
        "The AI assistant is unavailable right now. Make sure the backend is running and at least one provider key is configured."
    is AiError.QuotaExhausted ->
        "The free-tier AI quota is exhausted for today. Try again later — no paid fallback is enabled."
    is AiError.Timeout -> "The AI provider took too long to respond. You can retry."
    is AiError.NetworkUnavailable ->
        "Cannot reach the WanderLens backend. Start it locally and check the device connection."
    is AiError.ProviderError -> "The AI provider reported an error. You can retry."
    is AiError.MalformedResponse -> "The AI response could not be read. You can retry."
    is AiError.InvalidRequest -> "The request was rejected: $message"
    is AiError.SessionRejected -> "Your session has ended. Sign in again."
    AiError.Cancelled -> "Request cancelled."
    is AiError.Unknown -> "Something went wrong. Please try again."
}
