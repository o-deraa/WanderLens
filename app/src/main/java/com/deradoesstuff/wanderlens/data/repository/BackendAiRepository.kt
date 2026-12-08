package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.AiBackendApi
import com.deradoesstuff.wanderlens.data.api.AiBackendClientFactory
import com.deradoesstuff.wanderlens.data.api.AiBackendEndpoints
import com.deradoesstuff.wanderlens.data.api.dto.AiStatusDto
import com.deradoesstuff.wanderlens.data.api.dto.ApiErrorBodyDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatTurnDto
import com.deradoesstuff.wanderlens.data.api.dto.ConversationContextDto
import com.deradoesstuff.wanderlens.data.api.dto.DestinationInputDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.LocationDto
import com.deradoesstuff.wanderlens.data.api.dto.PlaceReferenceDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryLegDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryStopDto
import com.deradoesstuff.wanderlens.data.api.dto.PlaceRecommendationDto
import com.deradoesstuff.wanderlens.data.api.dto.ProviderStateDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.RouteInfoDto
import com.deradoesstuff.wanderlens.data.api.dto.SourceAttributionDto
import com.deradoesstuff.wanderlens.data.api.dto.TokenUsageDto
import com.deradoesstuff.wanderlens.data.api.dto.ToolCallReportDto
import com.deradoesstuff.wanderlens.data.api.dto.TravelIntentDto
import com.deradoesstuff.wanderlens.data.api.dto.VerifiedPlaceDto
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiProvider
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.AiRoute
import com.deradoesstuff.wanderlens.domain.model.AiSource
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.AiToolCall
import com.deradoesstuff.wanderlens.domain.model.AiUsage
import com.deradoesstuff.wanderlens.domain.model.AreaOrigin
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.InferredAttributes
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.ItineraryLeg
import com.deradoesstuff.wanderlens.domain.model.ItineraryStatus
import com.deradoesstuff.wanderlens.domain.model.ItineraryStop
import com.deradoesstuff.wanderlens.domain.model.ItineraryTotals
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.ProviderState
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.SearchArea
import com.deradoesstuff.wanderlens.domain.model.ScheduleConflict
import com.deradoesstuff.wanderlens.domain.model.TravelIntent
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.ResponseBody

/**
 * [AiRepository] backed by the local FastAPI service.
 *
 * Responsibilities kept deliberately narrow and testable:
 * * resolve which base URL answers (emulator vs `adb reverse` vs configured),
 * * map wire DTOs to domain models,
 * * translate the backend error envelope into typed [AiError]s,
 * * never swallow [CancellationException] (so UI cancellation stays responsive).
 */
class BackendAiRepository(
    private val configuredBaseUrl: String = "",
    private val apiFactory: (String) -> AiBackendApi = { AiBackendClientFactory.create(it) },
    private val probe: (suspend (String) -> Boolean)? = null,
) : AiRepository {

    @Volatile
    private var resolvedBaseUrl: String? = null

    @Volatile
    private var resolvedApi: AiBackendApi? = null

    override suspend fun resolveBackend(): String? {
        resolvedBaseUrl?.let { return it }
        val candidates = AiBackendEndpoints.candidates(configuredBaseUrl)
        for (candidate in candidates) {
            val reachable = probe?.invoke(candidate) ?: defaultProbe(candidate)
            if (reachable) {
                resolvedBaseUrl = candidate
                resolvedApi = apiFactory(candidate)
                return candidate
            }
        }
        return null
    }

    override suspend fun isReachable(): Boolean = resolveBackend() != null

    override suspend fun status(): AiResult<AiStatus> = safeCall {
        val response = it.status()
        val body = response.body()
        if (response.isSuccessful && body != null) {
            AiResult.Success(mapStatus(body))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty status response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun groundedChat(
        prompt: String,
        history: List<AiMessage>,
        location: GeoPoint?,
        locationLabel: String?,
        knownPlaces: List<VerifiedPlace>,
    ): AiResult<GroundedAnswer> = safeCall { api ->
        val request = GroundedChatRequestDto(
            prompt = prompt,
            context = ConversationContextDto(
                history = history.toWireHistory(),
                knownPlaces = knownPlaces.map {
                    PlaceReferenceDto(
                        placeId = it.placeId,
                        name = it.name,
                        point = GeoPointDto(it.point.latitude, it.point.longitude),
                    )
                },
                // Location is only ever sent when the caller explicitly passes it.
                location = location?.let {
                    LocationDto(
                        latitude = it.latitude,
                        longitude = it.longitude,
                        label = locationLabel,
                    )
                },
            ),
        )
        val response = api.grounded(request)
        val body = response.body()
        if (response.isSuccessful && body != null) {
            AiResult.Success(mapGrounded(body))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty AI response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun chat(
        prompt: String,
        history: List<AiMessage>,
    ): AiResult<String> = safeCall { api ->
        val request = ChatRequestDto(prompt = prompt, history = history.toWireHistory())
        val response = api.chat(request)
        val body = response.body()
        if (response.isSuccessful && body != null) {
            AiResult.Success(body.text)
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty chat response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun recommendations(
        prompt: String,
        location: GeoPoint?,
        locationLabel: String?,
        transport: String?,
        maxResults: Int,
    ): AiResult<RecommendationResult> = safeCall { api ->
        val request = RecommendationRequestDto(
            prompt = prompt,
            // Consent gate: null keeps coordinates on the device.
            location = location?.let { GeoPointDto(it.latitude, it.longitude) },
            locationLabel = if (location != null) locationLabel else null,
            transport = transport,
            maxResults = maxResults.coerceIn(1, 10),
        )
        val response = api.recommendations(request)
        val body = response.body()
        if (response.isSuccessful && body != null) {
            AiResult.Success(mapRecommendations(body))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty recommendation response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun itinerary(
        prompt: String,
        origin: GeoPoint?,
        originLabel: String?,
        destinations: List<ItineraryDestination>,
        departureTime: String?,
        availableMinutes: Int?,
        transport: TravelMode?,
        allowReplacement: Boolean,
        recalculateOnly: Boolean,
    ): AiResult<Itinerary> = safeCall { api ->
        val request = ItineraryRequestDto(
            prompt = prompt,
            origin = origin?.let { GeoPointDto(it.latitude, it.longitude) },
            originLabel = if (origin != null) originLabel else null,
            destinations = destinations.map { destination ->
                val place = destination.place
                DestinationInputDto(
                    placeId = place.placeId,
                    name = place.name,
                    point = GeoPointDto(place.point.latitude, place.point.longitude),
                    // Every destination here came from a provider result on this or a
                    // previous turn; a client-claimed identity is never sent as verified.
                    origin = "provider",
                    visitMinutes = destination.visitMinutes,
                    activity = destination.activity,
                    openingHours = place.verified.openingHours,
                    formattedAddress = place.verified.formattedAddress,
                )
            },
            departureTime = departureTime,
            availableMinutes = availableMinutes,
            transport = transport?.apiValue,
            allowReplacement = allowReplacement,
            recalculateOnly = recalculateOnly,
        )
        val response = api.itinerary(request)
        val body = response.body()
        if (response.isSuccessful && body != null) {
            AiResult.Success(mapItinerary(body))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty itinerary response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    // ------------------------------------------------------------------ internals
    private suspend fun defaultProbe(baseUrl: String): Boolean = try {
        val response = apiFactory(baseUrl).health()
        response.isSuccessful
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Resolves the API, then runs [block], translating every failure into [AiResult.Failure]. */
    private suspend fun <T> safeCall(
        block: suspend (AiBackendApi) -> AiResult<T>,
    ): AiResult<T> {
        val api = resolvedApi ?: run {
            val baseUrl = resolveBackend()
                ?: return AiResult.Failure(
                    AiError.NetworkUnavailable(
                        "No backend answered at ${AiBackendEndpoints.candidates(configuredBaseUrl).joinToString()}.",
                    ),
                )
            apiFactory(baseUrl).also { resolvedApi = it }
        }
        return try {
            block(api)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            AiResult.Failure(AiError.Timeout(e.message ?: "Timed out."))
        } catch (e: UnknownHostException) {
            AiResult.Failure(AiError.NetworkUnavailable(e.message ?: "Host not found."))
        } catch (e: ConnectException) {
            AiResult.Failure(AiError.NetworkUnavailable(e.message ?: "Connection refused."))
        } catch (e: IOException) {
            AiResult.Failure(AiError.NetworkUnavailable(e.message ?: "Network error."))
        } catch (e: SerializationException) {
            AiResult.Failure(AiError.MalformedResponse(e.message ?: "Unexpected response shape."))
        } catch (e: Exception) {
            AiResult.Failure(AiError.Unknown(e.message ?: "Unexpected error."))
        }
    }

    /**
     * Maps HTTP status + the backend error envelope to a typed error.
     *
     * The backend's stable `code` is authoritative; the status code is the fallback so a proxy or
     * an older backend still produces a sensible error.
     */
    private fun mapHttpError(code: Int, errorBody: ResponseBody?): AiError {
        val envelope = parseErrorEnvelope(errorBody)
        val backendCode = envelope?.error?.code
        val message = envelope?.error?.message?.takeIf { it.isNotBlank() }
            ?: "Backend returned HTTP $code."
        val retryable = envelope?.error?.retryable ?: (code >= 500)

        return when {
            backendCode == "ai_quota_exceeded" || backendCode == "ai_request_budget_exhausted" ->
                AiError.QuotaExhausted(message)

            backendCode == "ai_providers_unavailable" || backendCode == "ai_unavailable" ->
                AiError.Unavailable(message)

            backendCode == "ai_timeout" -> AiError.Timeout(message)

            backendCode == "ai_provider_error" ->
                AiError.ProviderError(message, retryable = retryable)

            backendCode == "ai_invalid_response" || backendCode == "ai_schema_violation" ->
                AiError.MalformedResponse(message)

            backendCode == "invalid_request" -> AiError.InvalidRequest(message)

            code == 429 -> AiError.QuotaExhausted(message)
            code == 503 -> AiError.Unavailable(message)
            code == 504 -> AiError.Timeout(message)
            code >= 500 -> AiError.ProviderError(message, retryable = true)
            code >= 400 -> AiError.InvalidRequest(message)
            else -> AiError.Unknown(message)
        }
    }

    private fun parseErrorEnvelope(errorBody: ResponseBody?): ApiErrorBodyDto? = try {
        errorBody?.string()?.takeIf { it.isNotBlank() }?.let {
            AiBackendClientFactory.json.decodeFromString<ApiErrorBodyDto>(it)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun List<AiMessage>.toWireHistory(): List<ChatTurnDto> =
        // Only finished assistant turns are valid context; errors are never replayed.
        filter { it.text.isNotBlank() && !it.isError }
            .takeLast(MAX_HISTORY_MESSAGES)
            .map { message ->
                ChatTurnDto(
                    role = if (message.role == AiRole.USER) "user" else "model",
                    text = message.text,
                )
            }

    companion object {
        /** Backend contract: at most 10 history turns are accepted. */
        const val MAX_HISTORY_MESSAGES = 10
    }
}

// ------------------------------------------------------------------------------ DTO -> domain
internal fun mapGrounded(dto: GroundedChatResponseDto): GroundedAnswer = GroundedAnswer(
    answer = dto.answer,
    grounding = AiGrounding.fromWire(dto.grounding),
    places = dto.places.map { it.toDomain() },
    route = dto.route?.toDomain(),
    sources = dto.sources.map { it.toDomain() },
    warnings = dto.warnings,
    limitations = dto.limitations,
    toolCalls = dto.toolCalls.map { it.toDomain() },
    provider = AiProvider.fromWire(dto.provider),
    model = dto.model,
    fallbackUsed = dto.fallbackUsed,
    usage = dto.usage?.toDomain(),
    requestId = dto.requestId,
)

internal fun VerifiedPlaceDto.toDomain(): VerifiedPlace = VerifiedPlace(
    placeId = placeId,
    name = name,
    formattedAddress = formattedAddress,
    point = GeoPoint(
        latitude = point.latitude.coerceIn(-90.0, 90.0),
        longitude = point.longitude.coerceIn(-180.0, 180.0),
    ),
    category = categories.firstNotNullOfOrNull { PlaceCategory.fromGeoapifyString(it) }
        ?: PlaceCategory.OTHER,
    city = city,
    district = district,
    country = country,
    openingHours = openingHours,
    attribution = attribution,
)

internal fun RouteInfoDto.toDomain(): AiRoute = AiRoute(
    mode = mode,
    distanceMeters = distanceMeters,
    durationSeconds = durationSeconds,
    straightLineDistanceMeters = straightLineDistanceMeters,
    attribution = attribution,
)

internal fun SourceAttributionDto.toDomain(): AiSource = AiSource(
    provider = AiProvider.fromWire(provider),
    detail = detail,
    attribution = attribution,
)

internal fun ToolCallReportDto.toDomain(): AiToolCall = AiToolCall(
    name = name,
    status = status,
    errorKind = errorKind,
    resultCount = resultCount,
)

internal fun TokenUsageDto.toDomain(): AiUsage = AiUsage(
    promptTokens = promptTokens,
    outputTokens = outputTokens,
    thoughtTokens = thoughtTokens,
    totalTokens = totalTokens,
)

internal fun mapStatus(dto: AiStatusDto): AiStatus {
    val providers = dto.providers?.providers.orEmpty().map { (key, state) ->
        state.toDomain(key)
    }
    return AiStatus(
        available = dto.status.equals("available", ignoreCase = true),
        reason = dto.reason,
        primary = AiProvider.fromWire(dto.providers?.primary ?: dto.model.provider),
        fallback = AiProvider.fromWire(dto.providers?.fallback),
        fallbackEnabled = dto.providers?.fallbackEnabled ?: false,
        modelIdentifier = dto.model.identifier,
        providers = providers,
        geospatialAvailable = dto.geospatial?.string("status")
            ?.equals("available", ignoreCase = true) == true,
        requestsRemaining = dto.limits.long("requests_remaining"),
        maxHistoryMessages = (dto.limits.long("max_history_messages") ?: 10L).toInt(),
        groundedChatEnabled = dto.features["grounded_chat"] == true,
    )
}

/** Read a numeric value from a mixed-type JSON object without failing the whole parse. */
private fun Map<String, JsonElement>.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

/** Read a string value from a mixed-type JSON object. */
private fun Map<String, JsonElement>.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

internal fun ProviderStateDto.toDomain(providerKey: String): ProviderState = ProviderState(
    provider = AiProvider.fromWire(providerKey),
    available = available,
    model = model,
    circuitOpen = circuit?.open ?: false,
    requestsRemaining = requestsRemaining,
    tokensRemaining = tokensRemaining,
)

// ----------------------------------------------------------- Smart Explore mapping
internal fun mapRecommendations(dto: RecommendationResponseDto): RecommendationResult =
    RecommendationResult(
        intent = dto.intent.toDomain(),
        recommendations = dto.recommendations.map { it.toDomain() },
        grounding = AiGrounding.fromWire(dto.grounding),
        warnings = dto.warnings,
        limitations = dto.limitations,
        provider = AiProvider.fromWire(dto.provider),
        model = dto.model,
        fallbackUsed = dto.fallbackUsed,
    )

internal fun TravelIntentDto.toDomain(): TravelIntent = TravelIntent(
    activities = activities,
    categories = categories,
    area = area?.let {
        SearchArea(
            center = GeoPoint(
                latitude = it.center.latitude.coerceIn(-90.0, 90.0),
                longitude = it.center.longitude.coerceIn(-180.0, 180.0),
            ),
            origin = AreaOrigin.fromWire(it.origin),
            label = it.label,
        )
    },
    searchRadiusMeters = searchRadiusMeters,
    // A missing constraint stays null: never converted to a fabricated default.
    availableMinutes = availableMinutes,
    budgetAmount = budgetAmount,
    budgetCurrency = budgetCurrency,
    transport = transport?.let { raw -> TravelMode.entries.firstOrNull { it.apiValue == raw } },
    preferences = preferences,
    accessibility = accessibility,
    assumptions = assumptions,
    unknown = unknown,
)

internal fun PlaceRecommendationDto.toDomain(): PlaceRecommendation = PlaceRecommendation(
    placeId = placeId,
    name = name,
    point = GeoPoint(
        latitude = point.latitude.coerceIn(-90.0, 90.0),
        longitude = point.longitude.coerceIn(-180.0, 180.0),
    ),
    verified = VerifiedAttributes(
        formattedAddress = verified.formattedAddress,
        categories = verified.categories,
        city = verified.city,
        district = verified.district,
        country = verified.country,
        postcode = verified.postcode,
        // Kept null when the provider did not return it; never synthesised.
        openingHours = verified.openingHours,
    ),
    inferred = InferredAttributes(
        reason = inferred.reason,
        confidence = inferred.confidence.coerceIn(0.0, 1.0),
        matches = inferred.matches,
    ),
    distanceMeters = distanceMeters,
    attribution = attribution,
)

// ------------------------------------------------------------- Itinerary mapping
internal fun mapItinerary(dto: ItineraryResponseDto): Itinerary = Itinerary(
    title = dto.title,
    summary = dto.summary,
    stops = dto.stops.map { it.toDomain() },
    legs = dto.legs.map { it.toDomain() },
    originLeg = dto.originLeg?.toDomain(),
    totals = ItineraryTotals(
        travelMinutes = dto.totals.travelMinutes,
        visitMinutes = dto.totals.visitMinutes,
        totalMinutes = dto.totals.totalMinutes,
        distanceMeters = dto.totals.distanceMeters,
        stopCount = dto.totals.stopCount,
        legCount = dto.totals.legCount,
        unroutableLegs = dto.totals.unroutableLegs,
    ),
    status = when (dto.status.lowercase()) {
        "ok" -> ItineraryStatus.OK
        "partial" -> ItineraryStatus.PARTIAL
        "unroutable" -> ItineraryStatus.UNROUTABLE
        else -> ItineraryStatus.UNKNOWN
    },
    geometry = dto.geometry.map { segment ->
        segment.map { GeoPoint(it.latitude, it.longitude) }
    },
    grounding = AiGrounding.fromWire(dto.grounding),
    assumptions = dto.assumptions,
    warnings = dto.warnings,
    conflicts = dto.conflicts.map { ScheduleConflict(kind = it.kind, message = it.message) },
    limitations = dto.limitations,
    provider = AiProvider.fromWire(dto.provider),
    model = dto.model,
    fallbackUsed = dto.fallbackUsed,
)

internal fun ItineraryStopDto.toDomain(): ItineraryStop = ItineraryStop(
    order = order,
    placeId = placeId,
    name = name,
    point = GeoPoint(
        latitude = point.latitude.coerceIn(-90.0, 90.0),
        longitude = point.longitude.coerceIn(-180.0, 180.0),
    ),
    activity = activity,
    visitMinutes = visitMinutes,
    visitSource = visitSource,
    arrivalTime = arrivalTime,
    departureTime = departureTime,
    openingHours = openingHours,
    formattedAddress = formattedAddress,
)

internal fun ItineraryLegDto.toDomain(): ItineraryLeg = ItineraryLeg(
    order = order,
    fromPlaceId = fromPlaceId,
    toPlaceId = toPlaceId,
    mode = TravelMode.entries.firstOrNull { it.apiValue == mode } ?: TravelMode.WALK,
    // Null stays null: an unrouted leg is unknown, not zero.
    distanceMeters = distanceMeters,
    durationSeconds = durationSeconds,
    isRouted = status == "ok",
)

