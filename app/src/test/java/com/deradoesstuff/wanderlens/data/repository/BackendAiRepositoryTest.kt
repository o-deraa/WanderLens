package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.AiBackendApi
import com.deradoesstuff.wanderlens.data.api.dto.AiStatusDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.FollowUpAnswerDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideDestinationDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideFollowUpRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideFollowUpResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideGenerationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.HealthDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.JournalSummaryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.JournalSummaryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.VisionAnalysisResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.LandmarkCandidateDto
import com.deradoesstuff.wanderlens.data.api.dto.LandmarkMatchRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.LandmarkMatchResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.NearbyRestaurantItemDto
import com.deradoesstuff.wanderlens.data.api.dto.NearbyRestaurantRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.NearbyRestaurantResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.PhotoValidationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestGenerationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestGenerationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestPlaceDto
import com.deradoesstuff.wanderlens.data.api.dto.VisionFollowUpResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.VisionDetectedDto
import com.deradoesstuff.wanderlens.data.api.dto.VisionResultDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import com.deradoesstuff.wanderlens.data.api.dto.VerifiedPlaceDto
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.AnalysisConfidence
import com.deradoesstuff.wanderlens.domain.model.CoordinateSource
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.isRetryable
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

/**
 * Repository behaviour: URL resolution, request construction, DTO mapping and typed error mapping.
 *
 * Every test uses a fake [AiBackendApi]; nothing touches the network.
 */
class BackendAiRepositoryTest {

    private class FakeApi(
        private val healthResponse: Response<HealthDto> = Response.success(HealthDto()),
        private val statusResponse: Response<AiStatusDto> = Response.success(AiStatusDto()),
        private val groundedResponse: Response<GroundedChatResponseDto> =
            Response.success(GroundedChatResponseDto()),
        private val chatResponse: Response<ChatResponseDto> = Response.success(ChatResponseDto()),
        /** Thrown by every call, including the reachability probe. */
        private val throwOn: Exception? = null,
        /** Thrown only by [grounded], so the backend still resolves as reachable. */
        private val throwOnGrounded: Exception? = null,
    ) : AiBackendApi {
        var lastGroundedRequest: GroundedChatRequestDto? = null
        var lastChatRequest: ChatRequestDto? = null
        var groundedCalls = 0

        override suspend fun health(): Response<HealthDto> {
            throwOn?.let { throw it }
            return healthResponse
        }

        override suspend fun status(): Response<AiStatusDto> {
            throwOn?.let { throw it }
            return statusResponse
        }

        override suspend fun chat(body: ChatRequestDto): Response<ChatResponseDto> {
            throwOn?.let { throw it }
            lastChatRequest = body
            return chatResponse
        }

        override suspend fun grounded(
            body: GroundedChatRequestDto,
        ): Response<GroundedChatResponseDto> {
            throwOn?.let { throw it }
            throwOnGrounded?.let { throw it }
            lastGroundedRequest = body
            groundedCalls++
            return groundedResponse
        }

        override suspend fun recommendations(
            body: RecommendationRequestDto,
        ): Response<RecommendationResponseDto> = Response.success(RecommendationResponseDto())

        var lastItineraryRequest: ItineraryRequestDto? = null

        override suspend fun itinerary(
            body: ItineraryRequestDto,
        ): Response<ItineraryResponseDto> {
            throwOn?.let { throw it }
            lastItineraryRequest = body
            return Response.success(ItineraryResponseDto())
        }

        var lastVisionPart: MultipartBody.Part? = null

        override suspend fun analyzeImage(
            image: MultipartBody.Part,
            question: RequestBody?,
            mode: RequestBody,
            targetLanguage: RequestBody?,
        ): Response<VisionAnalysisResponseDto> {
            throwOn?.let { throw it }
            lastVisionPart = image
            return visionResponse
        }

        // P6.4-P6.7 surfaces. Defaults keep the existing tests untouched.
        var followUpResponse: Response<VisionFollowUpResponseDto> =
            Response.success(VisionFollowUpResponseDto())
        var matchResponse: Response<LandmarkMatchResponseDto> =
            Response.success(LandmarkMatchResponseDto())
        var restaurantsResponse: Response<NearbyRestaurantResponseDto> =
            Response.success(NearbyRestaurantResponseDto())
        var lastMatchRequest: LandmarkMatchRequestDto? = null

        var lastFollowUpImage: MultipartBody.Part? = null

        override suspend fun visionFollowUp(
            image: MultipartBody.Part,
            question: RequestBody,
            mode: RequestBody,
            history: RequestBody?,
        ): Response<VisionFollowUpResponseDto> {
            throwOn?.let { throw it }
            lastFollowUpImage = image
            return followUpResponse
        }

        override suspend fun matchLandmark(
            body: LandmarkMatchRequestDto,
        ): Response<LandmarkMatchResponseDto> {
            throwOn?.let { throw it }
            lastMatchRequest = body
            return matchResponse
        }

        override suspend fun nearbyRestaurants(
            body: NearbyRestaurantRequestDto,
        ): Response<NearbyRestaurantResponseDto> {
            throwOn?.let { throw it }
            return restaurantsResponse
        }

        var visionResponse: Response<VisionAnalysisResponseDto> =
            Response.success(VisionAnalysisResponseDto())

        // P7 tour guide. Defaults keep the existing tests untouched.
        var guideResponse: Response<GuideResponseDto> = Response.success(
            GuideResponseDto(
                destination = GuideDestinationDto(
                    name = "Borobudur",
                    point = GeoPointDto(-7.6079, 110.2038),
                ),
            ),
        )
        var guideFollowUpResponse: Response<GuideFollowUpResponseDto> =
            Response.success(GuideFollowUpResponseDto())
        var lastGuideRequest: GuideGenerationRequestDto? = null
        var lastGuideFollowUpRequest: GuideFollowUpRequestDto? = null
        var lastQuestRequest: QuestGenerationRequestDto? = null
        var lastQuestObjective: RequestBody? = null
        var lastJournalRequest: JournalSummaryRequestDto? = null
        var journalResponse: Response<JournalSummaryResponseDto> =
            Response.success(JournalSummaryResponseDto(summary = "A short summary"))
        var questResponse: Response<QuestGenerationResponseDto> =
            Response.success(QuestGenerationResponseDto())
        var questPhotoResponse: Response<PhotoValidationResponseDto> =
            Response.success(PhotoValidationResponseDto())

        override suspend fun guideGenerate(
            body: GuideGenerationRequestDto,
        ): Response<GuideResponseDto> {
            throwOn?.let { throw it }
            lastGuideRequest = body
            return guideResponse
        }

        override suspend fun guideFollowUp(
            body: GuideFollowUpRequestDto,
        ): Response<GuideFollowUpResponseDto> {
            throwOn?.let { throw it }
            lastGuideFollowUpRequest = body
            return guideFollowUpResponse
        }

        override suspend fun questGenerate(
            body: QuestGenerationRequestDto,
        ): Response<QuestGenerationResponseDto> {
            throwOn?.let { throw it }
            lastQuestRequest = body
            return questResponse
        }

        override suspend fun questValidatePhoto(
            image: MultipartBody.Part,
            objective: RequestBody,
        ): Response<PhotoValidationResponseDto> {
            throwOn?.let { throw it }
            lastQuestObjective = objective
            return questPhotoResponse
        }

        override suspend fun journalSummarise(
            body: JournalSummaryRequestDto,
        ): Response<JournalSummaryResponseDto> {
            throwOn?.let { throw it }
            lastJournalRequest = body
            return journalResponse
        }
    }

    private fun repository(api: FakeApi) = BackendAiRepository(
        configuredBaseUrl = "http://127.0.0.1:8000/",
        apiFactory = { api },
    )

    private fun errorBody(code: String, message: String, retryable: Boolean = false) =
        """{"error":{"code":"$code","message":"$message","retryable":$retryable},"request_id":"r"}"""
            .toResponseBody("application/json".toMediaType())

    // ------------------------------------------------------------------ success
    @Test
    fun `grounded success maps places and provenance`() = runTest {
        val api = FakeApi(
            groundedResponse = Response.success(
                GroundedChatResponseDto(
                    answer = "Cafe One is nearby.",
                    grounding = "verified",
                    places = listOf(
                        VerifiedPlaceDto(
                            placeId = "p1",
                            name = "Cafe One",
                            point = GeoPointDto(-7.2575, 112.7521),
                        ),
                    ),
                    provider = "groq",
                    model = "openai/gpt-oss-120b",
                    fallbackUsed = true,
                    requestId = "req-1",
                ),
            ),
        )

        val result = repository(api).groundedChat("Find cafes")

        assertTrue(result is AiResult.Success)
        val answer = (result as AiResult.Success).data
        assertEquals("Cafe One is nearby.", answer.answer)
        assertEquals("p1", answer.places.single().placeId)
        assertEquals("groq", answer.provider.wireName)
        assertTrue(answer.fallbackUsed)
        assertEquals("req-1", answer.requestId)
    }

    @Test
    fun `chat success returns the text`() = runTest {
        val api = FakeApi(chatResponse = Response.success(ChatResponseDto(text = "Hello")))
        val result = repository(api).chat("hi")
        assertEquals("Hello", (result as AiResult.Success).data)
    }

    @Test
    fun `resolveBackend returns the configured url when healthy`() = runTest {
        val repo = repository(FakeApi())
        assertEquals("http://127.0.0.1:8000/", repo.resolveBackend())
        assertTrue(repo.isReachable())
    }

    // ------------------------------------------------------- request construction
    @Test
    fun `grounded request omits location when consent is not given`() = runTest {
        val api = FakeApi()
        repository(api).groundedChat(prompt = "Find cafes", location = null)

        val context = requireNotNull(api.lastGroundedRequest).context
        assertNull("Location must never be sent without explicit consent", context.location)
    }

    @Test
    fun `grounded request includes location only when explicitly supplied`() = runTest {
        val api = FakeApi()
        repository(api).groundedChat(
            prompt = "Where am I?",
            location = GeoPoint(latitude = -7.2575, longitude = 112.7521),
            locationLabel = "Shared location",
        )

        val location = requireNotNull(api.lastGroundedRequest).context.location
        assertNotNull(location)
        assertEquals(-7.2575, requireNotNull(location).latitude, 0.0)
        assertEquals(112.7521, location.longitude, 0.0)
        assertEquals("Shared location", location.label)
    }

    @Test
    fun `history is bounded to ten turns and drops error and blank messages`() = runTest {
        val api = FakeApi()
        val history = buildList {
            add(AiMessage(id = 0, role = AiRole.USER, text = "error", isError = true))
            add(AiMessage(id = 1, role = AiRole.ASSISTANT, text = "   "))
            repeat(20) { index ->
                add(
                    AiMessage(
                        id = index + 2L,
                        role = if (index % 2 == 0) AiRole.USER else AiRole.ASSISTANT,
                        text = "message $index",
                    ),
                )
            }
        }

        repository(api).groundedChat(prompt = "next", history = history)

        val sent = requireNotNull(api.lastGroundedRequest).context.history
        assertEquals(BackendAiRepository.MAX_HISTORY_MESSAGES, sent.size)
        // The newest turns are kept, not the oldest.
        assertEquals("message 19", sent.last().text)
        assertTrue(sent.none { it.text.isBlank() })
    }

    @Test
    fun `roles map to backend wire values`() = runTest {
        val api = FakeApi()
        repository(api).groundedChat(
            prompt = "x",
            history = listOf(
                AiMessage(id = 0, role = AiRole.USER, text = "q"),
                AiMessage(id = 1, role = AiRole.ASSISTANT, text = "a"),
            ),
        )

        val roles = requireNotNull(api.lastGroundedRequest).context.history.map { it.role }
        assertEquals(listOf("user", "model"), roles)
    }

    @Test
    fun `known places are forwarded as stable references`() = runTest {
        val api = FakeApi()
        repository(api).groundedChat(
            prompt = "route to the second place",
            knownPlaces = listOf(
                VerifiedPlace(
                    placeId = "prev-2",
                    name = "Cafe Two",
                    formattedAddress = "",
                    point = GeoPoint(1.5, 2.5),
                ),
            ),
        )

        val refs = requireNotNull(api.lastGroundedRequest).context.knownPlaces
        assertEquals("prev-2", refs.single().placeId)
        assertEquals("Cafe Two", refs.single().name)
        // Coordinates travel with the reference so a follow-up route request can be
        // answered without the backend re-looking-up the place.
        assertEquals(1.5, refs.single().point.latitude, 0.0)
        assertEquals(2.5, refs.single().point.longitude, 0.0)
    }

    // ---------------------------------------------------------------- failures
    @Test
    fun `quota exhausted is typed and not retryable`() = runTest {
        val api = FakeApi(
            groundedResponse = Response.error(429, errorBody("ai_quota_exceeded", "spent")),
        )
        val result = repository(api).groundedChat("x")

        val error = (result as AiResult.Failure).error
        assertTrue(error is AiError.QuotaExhausted)
        // Quota exhaustion is terminal for the day: pressing Retry cannot help.
        assertFalse(error.isRetryable)
    }

    @Test
    fun `providers unavailable maps to unavailable`() = runTest {
        val api = FakeApi(
            groundedResponse = Response.error(503, errorBody("ai_providers_unavailable", "down")),
        )
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.Unavailable)
    }

    @Test
    fun `timeout error code maps to timeout`() = runTest {
        val api = FakeApi(groundedResponse = Response.error(504, errorBody("ai_timeout", "slow")))
        assertTrue((repository(api).groundedChat("x") as AiResult.Failure).error is AiError.Timeout)
    }

    @Test
    fun `provider error keeps retryable flag`() = runTest {
        val api = FakeApi(
            groundedResponse = Response.error(
                502,
                errorBody("ai_provider_error", "boom", retryable = true),
            ),
        )
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.ProviderError)
        assertTrue((error as AiError.ProviderError).retryable)
    }

    @Test
    fun `malformed response is typed`() = runTest {
        val api = FakeApi(
            groundedResponse = Response.error(502, errorBody("ai_invalid_response", "bad json")),
        )
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.MalformedResponse)
    }

    @Test
    fun `invalid request is typed`() = runTest {
        val api = FakeApi(
            groundedResponse = Response.error(422, errorBody("invalid_request", "bad field")),
        )
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.InvalidRequest)
    }

    @Test
    fun `unparsable error body still yields a typed error`() = runTest {
        val api = FakeApi(
            groundedResponse = Response.error(500, "<html>proxy</html>".toResponseBody()),
        )
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.ProviderError)
    }

    @Test
    fun `empty successful body is a malformed response`() = runTest {
        // Retrofit reports success with a null body when the payload is empty.
        val api = object : AiBackendApi by FakeApi() {
            override suspend fun grounded(body: GroundedChatRequestDto) =
                Response.success<GroundedChatResponseDto>(null)
        }
        val result = BackendAiRepository(
            configuredBaseUrl = "http://127.0.0.1:8000/",
            apiFactory = { api },
        ).groundedChat("x")

        assertTrue((result as AiResult.Failure).error is AiError.MalformedResponse)
    }

    // ------------------------------------------------------------------ vision
    @Test
    fun `an absent image file is refused without an upload`() = runTest {
        val api = FakeApi()
        val missing = java.io.File("does-not-exist.jpg")

        val result = repository(api).analyzeImage(missing)

        assertTrue((result as AiResult.Failure).error is AiError.InvalidRequest)
        assertNull("nothing may be sent when the file is missing", api.lastVisionPart)
    }

    @Test
    fun `an image is uploaded and the response maps to the domain model`() = runTest {
        val api = FakeApi().apply {
            visionResponse = Response.success(
                VisionAnalysisResponseDto(
                    result = VisionResultDto(
                        detected = VisionDetectedDto(
                            type = "coffee cup",
                            name = "A latte",
                            confidence = "medium",
                            alternatives = listOf("cappuccino"),
                        ),
                        description = "A cup on a table.",
                        observations = listOf("cup"),
                        extractedText = "OPEN MIC",
                        uncertainty = "low",
                        limitations = listOf("roastery unknown"),
                    ),
                    image = mapOf(
                        "width" to JsonPrimitive(2048),
                        "metadata_removed" to JsonPrimitive(true),
                    ),
                    warnings = listOf("unverified location"),
                    requestId = "req-9",
                ),
            )
        }
        val file = java.io.File.createTempFile("lens", ".jpg").apply { writeBytes(byteArrayOf(1)) }

        val analysis = (repository(api).analyzeImage(file, "what is this?") as AiResult.Success).data

        assertNotNull("the image must be sent as a multipart part", api.lastVisionPart)
        assertEquals("A latte", analysis.detected.title)
        assertEquals(AnalysisConfidence.MEDIUM, analysis.detected.confidence)
        assertTrue(analysis.hasExtractedText)
        assertEquals("2048", analysis.imageFacts["width"])
        assertEquals("req-9", analysis.requestId)
        file.delete()
    }

    @Test
    fun `a rejected image upload maps to invalid request and is not retryable`() = runTest {
        val api = FakeApi().apply {
            visionResponse = Response.error(
                400,
                errorBody("invalid_request", "Only JPEG, PNG or WebP images are accepted."),
            )
        }
        val file = java.io.File.createTempFile("lens", ".jpg").apply { writeBytes(byteArrayOf(1)) }

        val error = (repository(api).analyzeImage(file) as AiResult.Failure).error

        assertTrue(error is AiError.InvalidRequest)
        assertFalse(error.isRetryable)
        file.delete()
    }

    // --------------------------------------------------------------- transport
    @Test
    fun `connection refused maps to network unavailable`() = runTest {
        val api = FakeApi(throwOn = ConnectException("refused"))
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.NetworkUnavailable)
    }

    // ------------------------------------------------- P6.4-P6.7 vision actions
    @Test
    fun `a rate limit keeps its retry interval instead of reading as exhausted`() = runTest {
        // Regression: a 429 from the fallback provider used to surface as "unavailable right
        // now" while the real cause was a per-minute limit with a short wait.
        val body = """{"error":{"code":"ai_quota_exceeded","message":"busy",""" +
            """"retryable":true,"details":{"retry_after_seconds":21}},"request_id":"r"}"""
        val api = FakeApi().apply {
            visionResponse =
                Response.error(429, body.toResponseBody("application/json".toMediaType()))
        }
        val file = java.io.File.createTempFile("lens", ".jpg").apply { writeBytes(byteArrayOf(1)) }

        val error = (repository(api).analyzeImage(file) as AiResult.Failure).error

        assertTrue(error is AiError.QuotaExhausted)
        assertEquals(21, (error as AiError.QuotaExhausted).retryAfterSeconds)
        file.delete()
    }

    @Test
    fun `landmark matching sends no coordinates without consent`() = runTest {
        val api = FakeApi()

        repository(api).matchLandmark("Borobudur")

        // Consent gate: null keeps the device position off the wire entirely.
        assertNull(api.lastMatchRequest?.location)
    }

    @Test
    fun `landmark matching sends shared coordinates only when given`() = runTest {
        val api = FakeApi()

        repository(api).matchLandmark(
            name = "Borobudur",
            location = GeoPoint(-7.6, 110.2),
            locationLabel = "Here",
        )

        assertEquals(-7.6, api.lastMatchRequest?.location?.latitude)
    }

    @Test
    fun `a provider match maps to provider coordinate source`() = runTest {
        val api = FakeApi().apply {
            matchResponse = Response.success(
                LandmarkMatchResponseDto(
                    status = "ok",
                    query = "Borobudur",
                    coordinateSource = "provider",
                    candidates = listOf(
                        LandmarkCandidateDto(
                            placeId = "g:1",
                            name = "Borobudur",
                            formattedAddress = "Magelang",
                            point = GeoPointDto(-7.6, 110.2),
                            distanceMeters = 120.0,
                        ),
                    ),
                ),
            )
        }

        val match = (repository(api).matchLandmark("Borobudur") as AiResult.Success).data

        assertEquals(CoordinateSource.PROVIDER, match.coordinateSource)
        assertEquals("g:1", match.candidates.single().placeId)
        assertEquals(-7.6, match.candidates.single().point.latitude, 1e-6)
    }

    @Test
    fun `an empty match is not presented as a location`() = runTest {
        val api = FakeApi().apply {
            matchResponse = Response.success(
                LandmarkMatchResponseDto(status = "empty", coordinateSource = "none"),
            )
        }

        val match = (repository(api).matchLandmark("Nowhere") as AiResult.Success).data

        assertTrue(match.isEmpty)
        assertEquals(CoordinateSource.NONE, match.coordinateSource)
    }

    @Test
    fun `restaurants never claim to serve the photographed dish`() = runTest {
        val api = FakeApi().apply {
            restaurantsResponse = Response.success(
                NearbyRestaurantResponseDto(
                    status = "ok",
                    items = listOf(
                        NearbyRestaurantItemDto(
                            placeId = "r1",
                            name = "Warung Satu",
                            point = GeoPointDto(-7.25, 112.75),
                            // The wire flag exists, but the domain type has no field for it,
                            // so a claim can never reach the UI.
                            servesDishConfirmed = true,
                        ),
                    ),
                ),
            )
        }

        val suggestions = (repository(api).nearbyRestaurants("nasi goreng") as AiResult.Success).data

        assertEquals("Warung Satu", suggestions.items.single().name)
    }

    @Test
    fun `socket timeout maps to timeout`() = runTest {
        // Only the grounded call times out; the reachability probe still succeeds.
        val api = FakeApi(throwOnGrounded = SocketTimeoutException("slow"))
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.Timeout)
    }

    @Test
    fun `io error maps to network unavailable`() = runTest {
        val api = FakeApi(throwOn = IOException("socket closed"))
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.NetworkUnavailable)
    }

    @Test
    fun `cancellation is never swallowed`() = runTest {
        val api = FakeApi(throwOn = CancellationException("user cancelled"))
        var caught: Throwable? = null
        try {
            repository(api).groundedChat("x")
        } catch (e: Throwable) {
            caught = e
        }
        assertTrue("Cancellation must propagate", caught is CancellationException)
    }

    @Test
    fun `no reachable backend yields network unavailable`() = runTest {
        val api = FakeApi(healthResponse = Response.error(500, "".toResponseBody()))
        val repo = BackendAiRepository(
            configuredBaseUrl = "http://127.0.0.1:8000/",
            apiFactory = { api },
        )

        assertNull(repo.resolveBackend())
        val error = (repo.groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.NetworkUnavailable)
    }

    @Test
    fun `visionFollowUp uploads image as a multipart file part`() = runTest {
        val temp = java.io.File.createTempFile("lens_followup_", ".jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        }
        try {
            val api = FakeApi().apply {
                followUpResponse = Response.success(
                    VisionFollowUpResponseDto(answer = FollowUpAnswerDto(answer = "Built in 1890.")),
                )
            }
            val res = repository(api).visionFollowUp(
                image = temp,
                question = "When was it built?",
                mode = "landmark",
                history = emptyList(),
            )
            assertTrue(res is AiResult.Success)
            val disposition = api.lastFollowUpImage?.headers?.get("Content-Disposition") ?: ""
            assertTrue("Expected multipart image field", disposition.contains("name=\"image\""))
        } finally {
            temp.delete()
        }
    }

    @Test
    fun `generateQuests handles nullable point on QuestPlaceDto safely`() = runTest {
        val api = FakeApi().apply {
            questResponse = Response.success(
                QuestGenerationResponseDto(
                    quests = listOf(
                        QuestDto(
                            id = "q1",
                            title = "City Stroll",
                            providerDestination = QuestPlaceDto(
                                placeId = "p1",
                                name = "Unknown Plaza",
                                point = null,
                            ),
                        ),
                    ),
                ),
            )
        }
        val res = repository(api).generateQuests(
            interests = listOf("exploration"),
            difficulty = "easy",
            durationMinutes = 30,
            location = null,
            locationLabel = null,
            stops = emptyList(),
            language = "English",
        ) as AiResult.Success
        assertNull(res.data.quests.single().providerDestination)
    }

    @Test
    fun `generateGuide caps itinerary stops at 10 and address length at 400`() = runTest {
        val api = FakeApi()
        val destination = com.deradoesstuff.wanderlens.domain.model.GuideDestination(
            placeId = "p1",
            name = "Borobudur",
            formattedAddress = "A".repeat(500),
            point = GeoPoint(-7.6079, 110.2038),
        )
        val stops = (1..15).map { "Stop $it" }
        val res = repository(api).generateGuide(
            destination = destination,
            language = "English",
            depth = com.deradoesstuff.wanderlens.domain.model.GuideDepth.SHORT,
            interests = emptyList(),
            location = null,
            locationLabel = null,
            stops = stops,
        )
        assertTrue(res is AiResult.Success)
        assertEquals(400, api.lastGuideRequest?.place?.formattedAddress?.length)
        assertEquals(10, api.lastGuideRequest?.itinerary?.stops?.size)
    }
}
