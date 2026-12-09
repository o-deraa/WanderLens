package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiProvider
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.AiUsage
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.ProviderState
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.isRetryable
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * ViewModel behaviour: conversation state, cancellation, retry, location consent and provenance.
 *
 * A fake [AiRepository] keeps every test deterministic; no coroutine dispatcher is overridden
 * because the ViewModel only uses `viewModelScope`, which `runTest` drives.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlannerViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeRepository(
        private val statusResult: AiResult<AiStatus> = AiResult.Success(
            AiStatus(
                available = true,
                primary = AiProvider.GEMINI,
                modelIdentifier = "gemini-3.8-flash",
            ),
        ),
        private val reachable: Boolean = true,
        private val answer: (suspend (String) -> AiResult<GroundedAnswer>)? = null,
        private val throwOnGrounded: Exception? = null,
    ) : AiRepository {
        val groundedRequests = mutableListOf<Triple<String, GeoPoint?, List<AiMessage>>>()
        var chatCalls = 0

        override suspend fun resolveBackend(): String? = if (reachable) BASE_URL else null

        override suspend fun isReachable(): Boolean = reachable

        override suspend fun status(): AiResult<AiStatus> = statusResult

        override suspend fun groundedChat(
            prompt: String,
            history: List<AiMessage>,
            location: GeoPoint?,
            locationLabel: String?,
            knownPlaces: List<VerifiedPlace>,
        ): AiResult<GroundedAnswer> {
            throwOnGrounded?.let { throw it }
            groundedRequests += Triple(prompt, location, history)
            return answer?.invoke(prompt) ?: AiResult.Success(defaultAnswer(prompt))
        }

        override suspend fun chat(prompt: String, history: List<AiMessage>): AiResult<String> {
            chatCalls++
            return AiResult.Success("chat")
        }

        override suspend fun recommendations(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            transport: String?,
            maxResults: Int,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.RecommendationResult> =
            AiResult.Success(
                com.deradoesstuff.wanderlens.domain.model.RecommendationResult(
                    intent = com.deradoesstuff.wanderlens.domain.model.TravelIntent(),
                ),
            )

        override suspend fun itinerary(
            prompt: String,
            origin: GeoPoint?,
            originLabel: String?,
            destinations: List<com.deradoesstuff.wanderlens.domain.model.ItineraryDestination>,
            departureTime: String?,
            availableMinutes: Int?,
            transport: TravelMode?,
            allowReplacement: Boolean,
            recalculateOnly: Boolean,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.Itinerary> =
            AiResult.Success(com.deradoesstuff.wanderlens.domain.model.Itinerary(title = "trip"))

        override suspend fun analyzeImage(
            image: java.io.File,
            question: String?,
            mode: String,
            targetLanguage: String?,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.VisionAnalysis> =
            AiResult.Failure(AiError.Unavailable("not used in this test"))

        // P6.4-P6.7 surfaces, unused by these Planner tests.
        override suspend fun visionFollowUp(
            image: java.io.File,
            question: String,
            mode: String,
            history: List<com.deradoesstuff.wanderlens.domain.model.AiMessage>,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer> =
            AiResult.Failure(AiError.Unavailable("not used in this test"))

        override suspend fun matchLandmark(
            name: String,
            alternatives: List<String>,
            location: GeoPoint?,
            locationLabel: String?,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.LandmarkMatch> =
            AiResult.Failure(AiError.Unavailable("not used in this test"))

        override suspend fun nearbyRestaurants(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            maxResults: Int,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions> =
            AiResult.Failure(AiError.Unavailable("not used in this test"))

        override suspend fun generateGuide(
            destination: com.deradoesstuff.wanderlens.domain.model.GuideDestination,
            language: String,
            depth: com.deradoesstuff.wanderlens.domain.model.GuideDepth,
            interests: List<com.deradoesstuff.wanderlens.domain.model.GuideInterest>,
            location: GeoPoint?,
            locationLabel: String?,
            stops: List<String>,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.TourGuide> =
            AiResult.Failure(AiError.Unavailable("not used in this test"))

        override suspend fun guideFollowUp(
            destination: com.deradoesstuff.wanderlens.domain.model.GuideDestination,
            question: String,
            language: String,
            depth: com.deradoesstuff.wanderlens.domain.model.GuideDepth,
            interests: List<com.deradoesstuff.wanderlens.domain.model.GuideInterest>,
            history: List<AiMessage>,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.GuideAnswer> =
            AiResult.Failure(AiError.Unavailable("not used in this test"))

        companion object {
            const val BASE_URL = "http://127.0.0.1:8000/"
        }
    }

    private fun viewModel(
        repository: FakeRepository,
        location: suspend () -> GeoPoint? = { GeoPoint(1.0, 2.0) },
    ) = PlannerViewModel(repository = repository, locationSource = location)

    // ------------------------------------------------------------------- boot
    @Test
    fun `starts online and exposes provider label when the backend answers`() = runTest {
        val vm = viewModel(FakeRepository())
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(BackendConnection.ONLINE, state.connection)
        assertEquals(FakeRepository.BASE_URL, state.resolvedBackend)
        assertEquals(true, state.status?.available)
        assertEquals(AiProvider.GEMINI.label, state.activeProviderLabel)
        assertEquals("gemini-3.8-flash", state.activeModel)
        assertTrue(state.isEmpty)
        assertFalse(state.canSend)
    }

    @Test
    fun `starts offline when no backend answers`() = runTest {
        val vm = viewModel(FakeRepository(reachable = false))
        advanceUntilIdle()

        assertEquals(BackendConnection.OFFLINE, vm.state.value.connection)
        assertNull(vm.state.value.resolvedBackend)
        assertNull(vm.state.value.status)
    }

    @Test
    fun `status failure keeps the backend but records a retryable error`() = runTest {
        val vm = viewModel(
            FakeRepository(statusResult = AiResult.Failure(AiError.Unavailable("down"))),
        )
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(BackendConnection.ONLINE, state.connection)
        assertNotNull(state.error)
    }

    // ------------------------------------------------------------------- send
    @Test
    fun `send appends the user turn and the grounded answer`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onInputChange("Find cafes")
        vm.send()
        advanceUntilIdle()

        val messages = vm.state.value.messages
        assertEquals(2, messages.size)
        assertEquals(AiRole.USER, messages[0].role)
        assertEquals("Find cafes", messages[0].text)
        assertEquals(AiRole.ASSISTANT, messages[1].role)
        assertEquals(AiGrounding.VERIFIED, messages[1].grounding)
        assertEquals(AiProvider.GEMINI, messages[1].provider)
        assertEquals("gemini-3.8-flash", messages[1].model)
        assertFalse(vm.state.value.isSending)
        // Input is cleared after sending.
        assertEquals("", vm.state.value.input)
    }

    @Test
    fun `blank input is never sent`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onInputChange("   ")
        vm.send()
        advanceUntilIdle()

        assertTrue(repository.groundedRequests.isEmpty())
        assertTrue(vm.state.value.messages.isEmpty())
    }

    @Test
    fun `input is bounded to the backend prompt limit`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.onInputChange("x".repeat(PlannerViewModel.MAX_PROMPT_CHARS + 500))
        assertEquals(PlannerViewModel.MAX_PROMPT_CHARS, vm.state.value.input.length)
    }

    @Test
    fun `transcript is bounded in memory`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        repeat(PlannerViewModel.MAX_UI_MESSAGES) {
            vm.onInputChange("prompt $it")
            vm.send()
            advanceUntilIdle()
        }

        assertTrue(vm.state.value.messages.size <= PlannerViewModel.MAX_UI_MESSAGES)
    }

    @Test
    fun `fallback provider is surfaced transparently`() = runTest {
        val repository = FakeRepository(
            statusResult = AiResult.Success(
                AiStatus(
                    available = true,
                    primary = AiProvider.GEMINI,
                    fallback = AiProvider.GROQ,
                    fallbackEnabled = true,
                    providers = listOf(
                        ProviderState(AiProvider.GEMINI, available = false, model = "gemini-3.8-flash"),
                        ProviderState(AiProvider.GROQ, available = true, model = "openai/gpt-oss-120b"),
                    ),
                ),
            ),
            answer = {
                AiResult.Success(
                    GroundedAnswer(
                        answer = "Served by Groq",
                        grounding = AiGrounding.VERIFIED,
                        provider = AiProvider.GROQ,
                        model = "openai/gpt-oss-120b",
                        fallbackUsed = true,
                    ),
                )
            },
        )
        val vm = viewModel(repository)

        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(AiProvider.GROQ.label, state.activeProviderLabel)
        assertTrue(state.lastAnswerUsedFallback)
        assertTrue(state.messages.last().fallbackUsed)
        assertEquals(AiProvider.GROQ, state.messages.last().provider)
    }

    // ------------------------------------------------------- location consent
    @Test
    fun `location is not collected or sent while sharing is off`() = runTest {
        var collected = false
        val repository = FakeRepository()
        val vm = viewModel(
            repository,
            location = {
                collected = true
                GeoPoint(1.0, 2.0)
            },
        )

        vm.onInputChange("Find cafes")
        vm.send()
        advanceUntilIdle()

        assertFalse("Location must not be read without consent", collected)
        assertNull(repository.groundedRequests.single().second)
    }

    @Test
    fun `location is sent after the user enables sharing`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onShareLocationChange(true)
        vm.onInputChange("Find cafes near me")
        vm.send()
        advanceUntilIdle()

        val location = repository.groundedRequests.single().second
        assertNotNull(location)
        assertEquals(1.0, requireNotNull(location).latitude, 0.0)
    }

    @Test
    fun `missing fix while sharing still sends the request`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository, location = { null })

        vm.onShareLocationChange(true)
        vm.onInputChange("Find cafes")
        vm.send()
        advanceUntilIdle()

        assertNull(repository.groundedRequests.single().second)
        assertNotNull("A notice should explain the missing fix", vm.state.value.notice)
        assertEquals(2, vm.state.value.messages.size)
    }

    // ------------------------------------------------------------- failure/retry
    @Test
    fun `failure keeps the user turn and offers retry`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Failure(AiError.ProviderError("boom", retryable = true)) },
        )
        val vm = viewModel(repository)

        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(1, state.messages.size)
        assertEquals(AiRole.USER, state.messages.single().role)
        assertNotNull(state.error)
        assertTrue(state.canRetry)
        assertEquals("hi", state.failedPrompt)
    }

    @Test
    fun `retry resends the failed prompt`() = runTest {
        var attempt = 0
        val repository = FakeRepository(
            answer = {
                attempt++
                if (attempt == 1) {
                    AiResult.Failure(AiError.Timeout("slow"))
                } else {
                    AiResult.Success(defaultAnswer("recovered"))
                }
            },
        )
        val vm = viewModel(repository)

        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        vm.retry()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertEquals(2, repository.groundedRequests.size)
        assertEquals("Answer to: recovered", vm.state.value.messages.last().text)
    }

    @Test
    fun `quota exhaustion is not offered as retryable`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Failure(AiError.QuotaExhausted("spent")) },
        )
        val vm = viewModel(repository)

        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()

        val error = requireNotNull(vm.state.value.error)
        assertFalse(error.isRetryable)
        // Status is invalidated so the UI cannot claim the AI is available.
        assertNull(vm.state.value.status)
    }

    @Test
    fun `network failure marks the backend offline`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Failure(AiError.NetworkUnavailable("down")) },
        )
        val vm = viewModel(repository)

        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()

        assertEquals(BackendConnection.OFFLINE, vm.state.value.connection)
    }

    // ------------------------------------------------------------ cancellation
    @Test
    fun `cancel stops the in-flight request and keeps the user turn`() = runTest {
        val gate = CompletableDeferred<AiResult<GroundedAnswer>>()
        val repository = FakeRepository(answer = { gate.await() })
        val vm = viewModel(repository)

        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()
        assertTrue(vm.state.value.isSending)

        vm.cancel()
        advanceUntilIdle()

        assertFalse(vm.state.value.isSending)
        assertEquals(1, vm.state.value.messages.size)
        assertEquals("Request cancelled.", vm.state.value.notice)
    }

    // ---------------------------------------------------------- new conversation
    @Test
    fun `new conversation clears the transcript and the input`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()
        assertFalse(vm.state.value.isEmpty)

        vm.newConversation()

        assertTrue(vm.state.value.isEmpty)
        assertEquals("", vm.state.value.input)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `dismissError clears the banner without dropping messages`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Failure(AiError.ProviderError("boom", retryable = true)) },
        )
        val vm = viewModel(repository)
        vm.onInputChange("hi")
        vm.send()
        advanceUntilIdle()

        vm.dismissError()

        assertNull(vm.state.value.error)
        assertNull(vm.state.value.failedPrompt)
        assertEquals(1, vm.state.value.messages.size)
    }

    @Test
    fun `answer mapping preserves route and place attribution`() = runTest {
        val place = VerifiedPlace(
            placeId = "p1",
            name = "Cafe One",
            formattedAddress = "Jl. Test 1",
            point = GeoPoint(-7.25, 112.75),
            attribution = "© OpenStreetMap contributors",
        )
        val message = GroundedAnswer(
            answer = "here",
            grounding = AiGrounding.VERIFIED,
            places = listOf(place),
        ).toMessage(id = 7)

        assertEquals(7L, message.id)
        assertEquals("p1", message.places.single().placeId)
        assertEquals("© OpenStreetMap contributors", message.places.single().attribution)
        assertEquals(AiGrounding.VERIFIED, message.grounding)
    }
}

/** Default grounded answer used by [PlannerViewModelTest.FakeRepository]. */
private fun defaultAnswer(prompt: String) = GroundedAnswer(
    answer = "Answer to: $prompt",
    grounding = AiGrounding.VERIFIED,
    provider = AiProvider.GEMINI,
    model = "gemini-3.8-flash",
    usage = AiUsage(totalTokens = 10),
)
