package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.AiBackendApi
import com.deradoesstuff.wanderlens.data.api.AiBackendClientFactory
import com.deradoesstuff.wanderlens.data.api.AiBackendEndpoints
import com.deradoesstuff.wanderlens.data.api.dto.AiStatusDto
import com.deradoesstuff.wanderlens.data.api.dto.ApiErrorBodyDto
import com.deradoesstuff.wanderlens.data.api.dto.ApiErrorDetailDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatTurnDto
import com.deradoesstuff.wanderlens.data.api.dto.ConversationContextDto
import com.deradoesstuff.wanderlens.data.api.dto.DestinationInputDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideDestinationDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideFollowUpRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideFollowUpResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideGenerationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideItineraryContextDto
import com.deradoesstuff.wanderlens.data.api.dto.GuidePlaceDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryStopContextDto
import com.deradoesstuff.wanderlens.data.api.dto.JournalSummaryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.PhotoValidationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestGenerationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestGenerationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.LocationDto
import com.deradoesstuff.wanderlens.data.api.dto.PlaceReferenceDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryLegDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryStopDto
import com.deradoesstuff.wanderlens.data.api.dto.LandmarkMatchRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.LandmarkMatchResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.NearbyRestaurantRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.NearbyRestaurantResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.VisionFollowUpResponseDto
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
import com.deradoesstuff.wanderlens.data.api.dto.VisionAnalysisResponseDto
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.CoordinateSource
import com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer
import com.deradoesstuff.wanderlens.domain.model.FoodSection
import com.deradoesstuff.wanderlens.domain.model.LandmarkCandidate
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.LandmarkSection
import com.deradoesstuff.wanderlens.domain.model.NearbyRestaurant
import com.deradoesstuff.wanderlens.domain.model.ResolvedMode
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.model.TranslationSection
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
import com.deradoesstuff.wanderlens.domain.model.AnalysisConfidence
import com.deradoesstuff.wanderlens.domain.model.DetectedObject
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideBody
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.GuideNarrationSection
import com.deradoesstuff.wanderlens.domain.model.GuidePlaceOrigin
import com.deradoesstuff.wanderlens.domain.model.InferredAttributes
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.ItineraryLeg
import com.deradoesstuff.wanderlens.domain.model.ItineraryStatus
import com.deradoesstuff.wanderlens.domain.model.ItineraryStop
import com.deradoesstuff.wanderlens.domain.model.ItineraryTotals
import com.deradoesstuff.wanderlens.domain.model.JournalSummary
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.PhotoValidation
import com.deradoesstuff.wanderlens.domain.model.PhotoValidationResult
import com.deradoesstuff.wanderlens.domain.model.ProviderState
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestEvidence
import com.deradoesstuff.wanderlens.domain.model.QuestGeneration
import com.deradoesstuff.wanderlens.domain.model.QuestObjective
import com.deradoesstuff.wanderlens.domain.model.QuestValidationType
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.SearchArea
import com.deradoesstuff.wanderlens.domain.model.ScheduleConflict
import com.deradoesstuff.wanderlens.domain.model.TravelIntent
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.TourGuide
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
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
    /** The traveler's preferred language, applied as a default. Never an override. */
    private val defaultLanguage: (() -> String?)? = null,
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
            // A default only: a language stated in the prompt is extracted by the backend
            // and still wins over this.
            language = defaultLanguage?.invoke()?.takeIf { it.isNotBlank() },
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

    override suspend fun analyzeImage(
        image: File,
        question: String?,
        mode: String,
        targetLanguage: String?,
    ): AiResult<VisionAnalysis> = safeCall { api ->
        if (!image.exists() || image.length() == 0L) {
            return@safeCall AiResult.Failure(
                AiError.InvalidRequest("The image could not be read, so nothing was uploaded."),
            )
        }
        val body = image.asRequestBody("image/jpeg".toMediaType())
        val part = MultipartBody.Part.createFormData("image", image.name, body)
        // Only the caller's own words, bounded; the backend owns the analysis instruction.
        val questionPart = question?.trim()?.takeIf { it.isNotEmpty() }
            ?.toRequestBody("text/plain".toMediaType())
        val modePart = mode.toRequestBody("text/plain".toMediaType())
        val languagePart = targetLanguage?.trim()?.takeIf { it.isNotEmpty() }
            ?.toRequestBody("text/plain".toMediaType())

        val response = api.analyzeImage(part, questionPart, modePart, languagePart)
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapVision(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty analysis response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun visionFollowUp(
        image: File,
        question: String,
        mode: String,
        history: List<AiMessage>,
    ): AiResult<FollowUpAnswer> = safeCall { api ->
        if (!image.exists() || image.length() == 0L) {
            return@safeCall AiResult.Failure(
                AiError.InvalidRequest("The image could not be read, so nothing was sent."),
            )
        }
        val imagePart = MultipartBody.Part.createFormData(
            "image",
            image.name.ifBlank { "photo.jpg" },
            image.asRequestBody("image/jpeg".toMediaType()),
        )
        // Only finished assistant turns are context; errors are never replayed.
        val transcript = history
            .filter { it.text.isNotBlank() && !it.isError }
            .takeLast(MAX_HISTORY_MESSAGES)
            .map { message ->
                mapOf(
                    "role" to if (message.role == AiRole.USER) "user" else "model",
                    "text" to message.text,
                )
            }
        val historyJson = AiBackendClientFactory.json.encodeToString(transcript)

        val response = api.visionFollowUp(
            image = imagePart,
            question = question.toRequestBody("text/plain".toMediaType()),
            mode = mode.toRequestBody("text/plain".toMediaType()),
            history = historyJson.toRequestBody("text/plain".toMediaType()),
        )
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapFollowUp(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty answer."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun matchLandmark(
        name: String,
        alternatives: List<String>,
        location: GeoPoint?,
        locationLabel: String?,
    ): AiResult<LandmarkMatch> = safeCall { api ->
        val response = api.matchLandmark(
            LandmarkMatchRequestDto(
                name = name,
                alternatives = alternatives,
                // Only coordinates the user explicitly chose to share for this action.
                location = location?.let { GeoPointDto(it.latitude, it.longitude) },
                locationLabel = locationLabel,
            ),
        )
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapLandmarkMatch(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty match response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun nearbyRestaurants(
        prompt: String,
        location: GeoPoint?,
        locationLabel: String?,
        maxResults: Int,
    ): AiResult<RestaurantSuggestions> = safeCall { api ->
        val response = api.nearbyRestaurants(
            NearbyRestaurantRequestDto(
                prompt = prompt,
                location = location?.let { GeoPointDto(it.latitude, it.longitude) },
                locationLabel = locationLabel,
                maxResults = maxResults,
            ),
        )
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapRestaurants(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty restaurant response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun generateGuide(
        destination: GuideDestination,
        language: String,
        depth: GuideDepth,
        interests: List<GuideInterest>,
        location: GeoPoint?,
        locationLabel: String?,
        stops: List<String>,
    ): AiResult<TourGuide> = safeCall { api ->
        val response = api.guideGenerate(
            GuideGenerationRequestDto(
                place = destination.toPlaceDto(),
                // Only coordinates the user explicitly shared for this request.
                location = location?.let { GeoPointDto(it.latitude, it.longitude) },
                locationLabel = locationLabel,
                language = language,
                depth = depth.wireName,
                interests = interests.map { it.wireName },
                itinerary = stops.take(10).takeIf { it.isNotEmpty() }?.let { names ->
                    GuideItineraryContextDto(
                        stops = names.mapIndexed { index, name ->
                            ItineraryStopContextDto(
                                placeId = "",
                                name = name,
                                position = index + 1,
                            )
                        },
                        totalStops = names.size,
                    )
                },
            ),
        )
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapGuide(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty guide response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun guideFollowUp(
        destination: GuideDestination,
        question: String,
        language: String,
        depth: GuideDepth,
        interests: List<GuideInterest>,
        history: List<AiMessage>,
    ): AiResult<GuideAnswer> = safeCall { api ->
        val response = api.guideFollowUp(
            GuideFollowUpRequestDto(
                place = destination.toPlaceDto(),
                question = question,
                language = language,
                depth = depth.wireName,
                interests = interests.map { it.wireName },
                // Only finished turns are context; errors are never replayed.
                history = history
                    .filter { it.text.isNotBlank() && !it.isError }
                    .takeLast(MAX_HISTORY_MESSAGES)
                    .map { message ->
                        ChatTurnDto(
                            role = if (message.role == AiRole.USER) "user" else "model",
                            text = message.text,
                        )
                    },
            ),
        )
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapGuideAnswer(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty answer."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun generateQuests(
        interests: List<String>,
        difficulty: String?,
        durationMinutes: Int?,
        location: GeoPoint?,
        locationLabel: String?,
        stops: List<String>,
        language: String,
    ): AiResult<QuestGeneration> = safeCall { api ->
        val response = api.questGenerate(
            QuestGenerationRequestDto(
                // Coordinates only when the user explicitly shared them for this action.
                location = location?.let { GeoPointDto(it.latitude, it.longitude) },
                locationLabel = locationLabel,
                interests = interests.take(5),
                difficulty = difficulty,
                availableDurationMinutes = durationMinutes,
                activeItineraryStops = stops.take(10),
                language = language,
            ),
        )
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapQuestGeneration(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty quest response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun validateQuestPhoto(
        image: File,
        objectiveDescription: String,
    ): AiResult<PhotoValidation> = safeCall { api ->
        if (!image.exists() || image.length() == 0L) {
            return@safeCall AiResult.Failure(
                AiError.InvalidRequest("The image could not be read, so nothing was uploaded."),
            )
        }
        val part = MultipartBody.Part.createFormData(
            "image",
            image.name,
            image.asRequestBody("image/jpeg".toMediaType()),
        )
        // Only the caller's own objective text; the backend owns the validation instruction.
        val objectivePart = objectiveDescription.trim()
            .toRequestBody("text/plain".toMediaType())

        val response = api.questValidatePhoto(part, objectivePart)
        val payload = response.body()
        if (response.isSuccessful && payload != null) {
            AiResult.Success(mapPhotoValidation(payload))
        } else if (response.isSuccessful) {
            AiResult.Failure(AiError.MalformedResponse("Empty validation response."))
        } else {
            AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
        }
    }

    override suspend fun summariseJournal(
        title: String,
        body: String,
        language: String,
    ): AiResult<JournalSummary> = safeCall { api ->
        // Only the caller's own text and a language; the instruction is server-controlled.
        val response = api.journalSummarise(
            JournalSummaryRequestDto(
                title = title.trim().take(120),
                body = body.trim().take(4000),
                language = language,
            ),
        )
        val payload = response.body()
        when {
            response.isSuccessful && payload != null -> AiResult.Success(
                JournalSummary(summary = payload.summary, limitations = payload.limitations),
            )
            response.isSuccessful -> AiResult.Failure(
                AiError.MalformedResponse("Empty summary response."),
            )
            else -> AiResult.Failure(mapHttpError(response.code(), response.errorBody()))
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
                AiError.QuotaExhausted(
                    message,
                    retryAfterSeconds = envelope.error.retryAfterSeconds(),
                )

            backendCode == "ai_providers_unavailable" || backendCode == "ai_unavailable" ->
                AiError.Unavailable(message)

            backendCode == "ai_timeout" -> AiError.Timeout(message)

            backendCode == "ai_provider_error" ->
                AiError.ProviderError(message, retryable = retryable)

            backendCode == "ai_invalid_response" || backendCode == "ai_schema_violation" ->
                AiError.MalformedResponse(message)

            backendCode == "invalid_request" -> AiError.InvalidRequest(message)

            code == 429 -> AiError.QuotaExhausted(
                message,
                retryAfterSeconds = envelope?.error?.retryAfterSeconds(),
            )
            code == 401 -> AiError.SessionRejected(
                message.ifBlank { "Sign in again to keep using AI features." },
            )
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

    /** The provider's own wait for a rate limit, when the envelope carried one. */
    private fun ApiErrorDetailDto.retryAfterSeconds(): Int? =
        (details?.get("retry_after_seconds") as? JsonPrimitive)
            ?.contentOrNull
            ?.toDoubleOrNull()
            ?.toInt()
            ?.takeIf { it > 0 }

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
    formattedAddress = formattedAddress.take(400),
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

// ------------------------------------------------------------- Vision mapping
internal fun mapVision(dto: VisionAnalysisResponseDto): VisionAnalysis = VisionAnalysis(
    detected = DetectedObject(
        type = dto.result.detected.type,
        name = dto.result.detected.name,
        confidence = AnalysisConfidence.from(dto.result.detected.confidence),
        alternatives = dto.result.detected.alternatives,
    ),
    description = dto.result.description,
    observations = dto.result.observations,
    extractedText = dto.result.extractedText,
    uncertainty = AnalysisConfidence.from(dto.result.uncertainty),
    limitations = dto.result.limitations,
    // Server-computed facts only; the model never authored these.
    imageFacts = dto.image.mapValues { (_, value) -> value.toString().trim('"') },
    warnings = dto.warnings,
    requestId = dto.requestId,
    resolvedMode = ResolvedMode.from(dto.result.resolvedMode),
    landmark = dto.result.landmark?.let { section ->
        LandmarkSection(
            name = section.name,
            alternatives = section.alternatives,
            historicalContext = section.historicalContext,
            architecturalCharacteristics = section.architecturalCharacteristics,
            whyInteresting = section.whyInteresting,
            visitingInformation = section.visitingInformation,
            uncertainty = AnalysisConfidence.from(section.uncertainty),
            limitations = section.limitations,
        )
    },
    food = dto.result.food?.let { section ->
        FoodSection(
            dishName = section.dishName,
            alternatives = section.alternatives,
            origin = section.origin,
            description = section.description,
            flavourProfile = section.flavourProfile,
            visibleIngredients = section.visibleIngredients,
            likelyIngredients = section.likelyIngredients,
            culturalContext = section.culturalContext,
            uncertainty = AnalysisConfidence.from(section.uncertainty),
            limitations = section.limitations,
        )
    },
    translation = dto.result.translation?.let { section ->
        TranslationSection(
            sourceLanguage = section.sourceLanguage,
            targetLanguage = section.targetLanguage,
            originalText = section.originalText,
            translatedText = section.translatedText,
            explanations = section.explanations,
            unreadable = section.unreadable,
            uncertainty = AnalysisConfidence.from(section.uncertainty),
            limitations = section.limitations,
        )
    },
)

internal fun mapFollowUp(dto: VisionFollowUpResponseDto): FollowUpAnswer = FollowUpAnswer(
    answer = dto.answer.answer,
    basedOn = dto.answer.basedOn,
    uncertainty = AnalysisConfidence.from(dto.answer.uncertainty),
    limitations = dto.answer.limitations,
)

internal fun mapLandmarkMatch(dto: LandmarkMatchResponseDto): LandmarkMatch = LandmarkMatch(
    query = dto.query,
    candidates = dto.candidates.map { candidate ->
        LandmarkCandidate(
            placeId = candidate.placeId,
            name = candidate.name,
            formattedAddress = candidate.formattedAddress,
            point = GeoPoint(candidate.point.latitude, candidate.point.longitude),
            categories = candidate.categories,
            distanceMeters = candidate.distanceMeters,
            openingHours = candidate.openingHours,
        )
    },
    coordinateSource = CoordinateSource.from(dto.coordinateSource),
    locationShared = dto.locationShared,
    warnings = dto.warnings,
)

internal fun mapRestaurants(dto: NearbyRestaurantResponseDto): RestaurantSuggestions =
    RestaurantSuggestions(
        items = dto.items.map { item ->
            NearbyRestaurant(
                placeId = item.placeId,
                name = item.name,
                formattedAddress = item.formattedAddress,
                point = GeoPoint(item.point.latitude, item.point.longitude),
                categories = item.categories,
                distanceMeters = item.distanceMeters,
            )
        },
        warnings = dto.warnings,
        limitations = dto.limitations,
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
    formattedAddress = formattedAddress.take(400),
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

// -------------------------------------------------------------- Guide mapping
/** The destination block is provider data; the guide block is model explanation. */
internal fun mapGuide(dto: GuideResponseDto): TourGuide = TourGuide(
    destination = dto.destination.toDomain(),
    body = GuideBody(
        introduction = dto.guide.introduction,
        historyAndCulture = dto.guide.historyAndCulture,
        characteristics = dto.guide.characteristics,
        thingsToObserve = dto.guide.thingsToObserve,
        practicalTips = dto.guide.practicalTips,
        narration = dto.guide.narration
            .filter { it.text.isNotBlank() }
            .map { GuideNarrationSection(title = it.title, text = it.text) },
        uncertainty = AnalysisConfidence.from(dto.guide.uncertainty),
    ),
    assumptions = dto.assumptions,
    warnings = dto.warnings,
    limitations = dto.limitations,
    provider = AiProvider.fromWire(dto.provider),
    model = dto.model,
    fallbackUsed = dto.fallbackUsed,
    requestId = dto.requestId,
)

internal fun GuideDestinationDto.toDomain(): GuideDestination = GuideDestination(
    placeId = placeId,
    name = name,
    formattedAddress = formattedAddress.take(400),
    point = GeoPoint(
        latitude = point.latitude.coerceIn(-90.0, 90.0),
        longitude = point.longitude.coerceIn(-180.0, 180.0),
    ),
    categories = categories,
    // Only ever what the provider returned; no synthesis on the client either.
    openingHours = openingHours,
    origin = GuidePlaceOrigin.fromWire(origin),
    attribution = attribution.takeIf { it.isNotBlank() },
)

internal fun GuideDestination.toPlaceDto(): GuidePlaceDto = GuidePlaceDto(
    placeId = placeId,
    name = name,
    point = GeoPointDto(point.latitude, point.longitude),
    // A claimed destination is sent as claimed, so the backend does not re-stamp it.
    origin = if (isProviderVerified) "provider" else "claimed",
    formattedAddress = formattedAddress.take(400),
    openingHours = openingHours,
    categories = categories,
)

internal fun mapGuideAnswer(dto: GuideFollowUpResponseDto): GuideAnswer = GuideAnswer(
    answer = dto.answer.answer,
    basedOn = dto.answer.basedOn,
    uncertainty = AnalysisConfidence.from(dto.answer.uncertainty),
    limitations = dto.answer.limitations,
)

// --------------------------------------------------------------- Quest mapping
/** Generated quests plus their disclosures. Coordinates only from a provider block. */
internal fun mapQuestGeneration(dto: QuestGenerationResponseDto): QuestGeneration =
    QuestGeneration(
        quests = dto.quests.map(::mapQuest),
        assumptions = dto.assumptions,
        warnings = dto.warnings,
        limitations = dto.limitations,
    )

internal fun mapQuest(dto: QuestDto): Quest = Quest(
    id = dto.id,
    title = dto.title,
    description = dto.description,
    category = QuestCategory.fromString(dto.category),
    difficulty = QuestDifficulty.fromString(dto.difficulty),
    objectives = dto.objectives.map { objective ->
        QuestObjective(
            id = objective.id,
            description = objective.description,
            validationType = QuestValidationType.fromString(objective.validationType),
            targetPlaceName = objective.targetPlaceName,
            targetPoint = objective.targetPoint?.let {
                GeoPoint(it.latitude, it.longitude)
            },
        )
    },
    estimatedMinutes = dto.estimatedMinutes,
    providerDestination = dto.providerDestination?.let { place ->
        place.point?.let { pt ->
            Place(
                id = place.placeId,
                name = place.name,
                formattedAddress = place.formattedAddress,
                point = GeoPoint(pt.latitude, pt.longitude),
                category = PlaceCategory.fromGeoapifyString(place.categories.firstOrNull()),
            )
        }
    },
)

/** Photo verdict. An unrecognised result is UNCERTAIN, never MATCH. */
internal fun mapPhotoValidation(dto: PhotoValidationResponseDto): PhotoValidation =
    PhotoValidation(
        verdict = PhotoValidationResult.fromString(dto.result),
        observations = dto.observations,
        explanation = dto.explanation,
        limitations = dto.limitations,
    )

