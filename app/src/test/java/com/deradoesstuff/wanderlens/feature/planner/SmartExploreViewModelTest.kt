package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.InferredAttributes
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.TravelIntent
import com.deradoesstuff.wanderlens.domain.model.TravelMode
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

/** Smart Explore: search lifecycle, consent, draft operations and error handling. */
@OptIn(ExperimentalCoroutinesApi::class)
class SmartExploreViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeRepository(
        private val recommend: (suspend (String, GeoPoint?, String?) -> AiResult<RecommendationResult>)? =
            null,
        private val reachable: Boolean = true,
    ) : AiRepository {
        val calls = mutableListOf<Triple<String, GeoPoint?, String?>>()

        override suspend fun resolveBackend(): String? = if (reachable) "http://127.0.0.1:8000/" else null
        override suspend fun isReachable(): Boolean = reachable
        override suspend fun status(): AiResult<AiStatus> = AiResult.Success(AiStatus(available = true))

        override suspend fun groundedChat(
            prompt: String,
            history: List<AiMessage>,
            location: GeoPoint?,
            locationLabel: String?,
            knownPlaces: List<com.deradoesstuff.wanderlens.domain.model.VerifiedPlace>,
        ): AiResult<GroundedAnswer> = AiResult.Success(
            GroundedAnswer(answer = "chat", grounding = AiGrounding.VERIFIED),
        )

        override suspend fun chat(prompt: String, history: List<AiMessage>): AiResult<String> =
            AiResult.Success("chat")

        override suspend fun recommendations(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            transport: String?,
            maxResults: Int,
        ): AiResult<RecommendationResult> {
            calls += Triple(prompt, location, transport)
            return recommend?.invoke(prompt, location, transport)
                ?: AiResult.Success(emptyResult(prompt))
        }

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
    }

    private fun viewModel(
        repository: FakeRepository,
        location: suspend () -> GeoPoint? = { GeoPoint(1.0, 2.0) },
    ) = PlannerViewModel(repository = repository, locationSource = location)

    // ------------------------------------------------------------------ search
    @Test
    fun `search sends the trimmed query and stores results`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onExploreQueryChange("  quiet coffee  ")
        vm.search()
        advanceUntilIdle()

        assertEquals("quiet coffee", repository.calls.single().first)
        assertTrue(vm.explore.value.hasResults)
        assertFalse(vm.explore.value.isSearching)
    }

    @Test
    fun `blank query is never sent`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onExploreQueryChange("   ")
        vm.search()
        advanceUntilIdle()

        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `transport filter is forwarded when set`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onTransportFilterChange(TravelMode.BICYCLE)
        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()

        assertEquals("bicycle", repository.calls.single().third)
    }

    @Test
    fun `no filter sends null so the request decides`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()

        assertNull(repository.calls.single().third)
    }

    // ------------------------------------------------------------- consent
    @Test
    fun `location is not sent while sharing is off`() = runTest {
        var collected = false
        val repository = FakeRepository()
        val vm = viewModel(
            repository,
            location = {
                collected = true
                GeoPoint(1.0, 2.0)
            },
        )

        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()

        assertFalse("Location must not be read without consent", collected)
        assertNull(repository.calls.single().second)
    }

    @Test
    fun `location is sent after sharing is enabled`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onShareLocationChange(true)
        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()

        assertNotNull(repository.calls.single().second)
    }

    // -------------------------------------------------------------- errors
    @Test
    fun `failure is retryable and keeps the query`() = runTest {
        val repository = FakeRepository(
            recommend = { _, _, _ ->
                AiResult.Failure(AiError.ProviderError("boom", retryable = true))
            },
        )
        val vm = viewModel(repository)

        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()

        assertNotNull(vm.explore.value.error)
        assertTrue(vm.explore.value.canRetry)
        assertEquals("cafes", vm.explore.value.failedQuery)
        assertFalse(vm.explore.value.hasResults)
    }

    @Test
    fun `retry reruns the failed query`() = runTest {
        var attempt = 0
        val repository = FakeRepository(
            recommend = { prompt, _, _ ->
                attempt++
                if (attempt == 1) {
                    AiResult.Failure(AiError.Timeout("slow"))
                } else {
                    AiResult.Success(emptyResult(prompt))
                }
            },
        )
        val vm = viewModel(repository)

        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()
        assertNotNull(vm.explore.value.error)

        vm.retrySearch()
        advanceUntilIdle()

        assertEquals(2, repository.calls.size)
        assertNull(vm.explore.value.error)
    }

    @Test
    fun `quota exhaustion is surfaced without a fake result`() = runTest {
        val repository = FakeRepository(
            recommend = { _, _, _ -> AiResult.Failure(AiError.QuotaExhausted("spent")) },
        )
        val vm = viewModel(repository)

        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()

        assertTrue(vm.explore.value.error is AiError.QuotaExhausted)
        assertFalse(vm.explore.value.hasResults)
    }

    @Test
    fun `empty result is reported rather than invented`() = runTest {
        val repository = FakeRepository(
            recommend = { _, _, _ ->
                AiResult.Success(
                    RecommendationResult(
                        intent = TravelIntent(categories = listOf("cafe")),
                        recommendations = emptyList(),
                        grounding = AiGrounding.UNVERIFIED,
                    ),
                )
            },
        )
        val vm = viewModel(repository)

        vm.onExploreQueryChange("nothing here")
        vm.search()
        advanceUntilIdle()

        assertTrue(vm.explore.value.isEmptyResult)
        assertTrue(vm.explore.value.recommendations.isEmpty())
    }

    @Test
    fun `cancellation stops the in-flight search`() = runTest {
        val gate = CompletableDeferred<AiResult<RecommendationResult>>()
        val repository = FakeRepository(recommend = { _, _, _ -> gate.await() })
        val vm = viewModel(repository)

        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()
        assertTrue(vm.explore.value.isSearching)

        vm.cancelSearch()
        advanceUntilIdle()

        assertFalse(vm.explore.value.isSearching)
        assertEquals("Search cancelled.", vm.explore.value.notice)
    }

    // --------------------------------------------------------------- draft
    @Test
    fun `add and remove update the draft`() = runTest {
        val vm = viewModel(FakeRepository())
        val place = place("a")
        vm.onShareLocationChange(false)

        vm.addToTrip(place)
        assertTrue(vm.explore.value.isInDraft("a"))

        vm.removeFromTrip("a")
        assertFalse(vm.explore.value.isInDraft("a"))
    }

    @Test
    fun `adding a duplicate is reported not silently ignored`() = runTest {
        val vm = viewModel(FakeRepository())
        val place = place("a")

        vm.addToTrip(place)
        vm.addToTrip(place)

        assertEquals(1, vm.explore.value.draft.size)
        assertTrue(vm.explore.value.notice!!.contains("already in your trip"))
    }

    @Test
    fun `reordering moves the place`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.addToTrip(place("a"))
        vm.addToTrip(place("b"))

        vm.moveInTrip("b", -1)

        assertEquals(listOf("b", "a"), vm.explore.value.draft.placeIds)
    }

    @Test
    fun `draft is capped at the waypoint limit and says so`() = runTest {
        val vm = viewModel(FakeRepository())
        repeat(ItineraryDraft.MAX_WAYPOINTS) { index -> vm.addToTrip(place("p$index")) }

        vm.addToTrip(place("overflow"))

        assertEquals(ItineraryDraft.MAX_WAYPOINTS, vm.explore.value.draft.size)
        assertFalse(vm.explore.value.isInDraft("overflow"))
        assertTrue(vm.explore.value.notice!!.contains("maximum"))
    }

    // ---------------------------------------------------------------- mode
    @Test
    fun `switching mode preserves the other surface`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.onInputChange("hello")
        vm.send()
        advanceUntilIdle()
        vm.onExploreQueryChange("cafes")
        vm.search()
        advanceUntilIdle()

        vm.setMode(PlannerMode.EXPLORE)
        vm.setMode(PlannerMode.CHAT)

        // Chat transcript and explore results both survive.
        assertEquals(2, vm.state.value.messages.size)
        assertTrue(vm.explore.value.hasResults)
    }

    private fun place(id: String) = PlaceRecommendation(
        placeId = id,
        name = "Place $id",
        point = GeoPoint(-7.25, 112.75),
        inferred = InferredAttributes(reason = "fits", confidence = 0.8),
    )

    companion object {
        fun emptyResult(prompt: String) = RecommendationResult(
            intent = TravelIntent(
                activities = listOf(prompt),
                categories = listOf("cafe"),
            ),
            recommendations = listOf(
                PlaceRecommendation(
                    placeId = "id-$prompt",
                    name = "Place $prompt",
                    point = GeoPoint(-7.25, 112.75),
                    inferred = InferredAttributes(reason = "fits", confidence = 0.8),
                ),
            ),
            grounding = AiGrounding.VERIFIED,
        )
    }
}
