package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.AiBackendApi
import com.deradoesstuff.wanderlens.data.api.dto.AiStatusDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.HealthDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.VerifiedPlaceDto
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.isRetryable
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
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

    // --------------------------------------------------------------- transport
    @Test
    fun `connection refused maps to network unavailable`() = runTest {
        val api = FakeApi(throwOn = ConnectException("refused"))
        val error = (repository(api).groundedChat("x") as AiResult.Failure).error
        assertTrue(error is AiError.NetworkUnavailable)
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
}
