package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.ItineraryLeg
import com.deradoesstuff.wanderlens.domain.model.ItineraryStop
import com.deradoesstuff.wanderlens.domain.model.ItineraryTotals
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.TravelIntent
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Trip surface behaviour: generation, route invalidation, local recomputation, cancellation
 * and the guarantee that a failed regeneration never destroys a valid plan.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TripViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeRepository(
        private val itineraryAnswer: (suspend () -> AiResult<Itinerary>)? = null,
    ) : AiRepository {
        data class Call(
            val prompt: String,
            val origin: GeoPoint?,
            val destinations: List<ItineraryDestination>,
            val departureTime: String?,
            val availableMinutes: Int?,
            val transport: TravelMode?,
            val recalculateOnly: Boolean,
        )

        val calls = mutableListOf<Call>()

        override suspend fun resolveBackend(): String = BASE_URL

        override suspend fun isReachable(): Boolean = true

        override suspend fun status(): AiResult<AiStatus> =
            AiResult.Success(AiStatus(available = true))

        override suspend fun groundedChat(
            prompt: String,
            history: List<AiMessage>,
            location: GeoPoint?,
            locationLabel: String?,
            knownPlaces: List<VerifiedPlace>,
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
        ): AiResult<RecommendationResult> =
            AiResult.Success(RecommendationResult(intent = TravelIntent()))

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
        ): AiResult<Itinerary> {
            calls += Call(
                prompt = prompt,
                origin = origin,
                destinations = destinations,
                departureTime = departureTime,
                availableMinutes = availableMinutes,
                transport = transport,
                recalculateOnly = recalculateOnly,
            )
            return itineraryAnswer?.invoke() ?: AiResult.Success(samplePlan())
        }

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
        location: suspend () -> GeoPoint? = { GeoPoint(-7.25, 112.75) },
    ) = PlannerViewModel(repository = repository, locationSource = location)

    private fun PlannerViewModel.withStops(vararg ids: String) {
        ids.forEach { addToTrip(place(it)) }
    }

    // ------------------------------------------------------------- generation
    @Test
    fun `generation stores the plan and clears staleness`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a", "b")
        vm.onTripPromptChange("coffee then a museum")

        vm.generateTrip()
        advanceUntilIdle()

        val trip = vm.trip.value
        assertEquals("A day out", trip.itinerary?.title)
        assertFalse(trip.isStale)
        assertNull(trip.error)
        assertEquals("coffee then a museum", repository.calls.single().prompt)
        assertEquals(
            listOf("a", "b"),
            repository.calls.single().destinations.map { it.place.placeId },
        )
        // On the first generation nothing is known about visit lengths, so the model is asked.
        assertNull(repository.calls.single().destinations[0].visitMinutes)
    }

    @Test
    fun `regeneration reuses the visit lengths already shown`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()

        vm.generateTrip()
        advanceUntilIdle()

        // The plan's own durations are sent back, so the model does not re-decide them.
        assertEquals(30, repository.calls.last().destinations[0].visitMinutes)
    }

    @Test
    fun `a blank prompt is replaced by a neutral instruction`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a")

        vm.generateTrip()
        advanceUntilIdle()

        assertEquals(TripActions.DEFAULT_PROMPT, repository.calls.single().prompt)
    }

    @Test
    fun `a described trip alone is enough to generate`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.onTripPromptChange("quiet coffee and a park")

        vm.generateTrip()
        advanceUntilIdle()

        assertTrue(repository.calls.single().destinations.isEmpty())
        assertNotNull(vm.trip.value.itinerary)
    }

    @Test
    fun `nothing to plan is refused without a request`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.generateTrip()
        advanceUntilIdle()

        assertTrue(repository.calls.isEmpty())
        assertTrue(vm.trip.value.notice!!.contains("Describe your trip"))
    }

    // -------------------------------------------------------- failure handling
    @Test
    fun `a failed regeneration keeps the previous plan`() = runTest {
        var fail = false
        val repository = FakeRepository(
            itineraryAnswer = {
                if (fail) {
                    AiResult.Failure(AiError.Unavailable("backend down"))
                } else {
                    AiResult.Success(samplePlan("First plan"))
                }
            },
        )
        val vm = viewModel(repository)
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()
        val first = vm.trip.value.itinerary

        fail = true
        vm.generateTrip()
        advanceUntilIdle()

        assertSame(first, vm.trip.value.itinerary)
        assertNotNull(vm.trip.value.error)
        assertNotNull(vm.trip.value.retry)
    }

    @Test
    fun `retry repeats exactly the failed request`() = runTest {
        var fail = true
        val repository = FakeRepository(
            itineraryAnswer = {
                if (fail) {
                    AiResult.Failure(AiError.Unavailable("down"))
                } else {
                    AiResult.Success(samplePlan())
                }
            },
        )
        val vm = viewModel(repository)
        vm.withStops("a")
        vm.onTripPromptChange("a walk")
        vm.generateTrip()
        advanceUntilIdle()

        fail = false
        vm.retryTrip()
        advanceUntilIdle()

        assertEquals(2, repository.calls.size)
        assertEquals("a walk", repository.calls.last().prompt)
        assertNotNull(vm.trip.value.itinerary)
        assertNull(vm.trip.value.retry)
    }

    @Test
    fun `cancelling generation keeps the plan and says so`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeRepository(
            itineraryAnswer = {
                gate.await()
                AiResult.Success(samplePlan())
            },
        )
        val vm = viewModel(repository)
        vm.withStops("a")
        vm.generateTrip()
        advanceUntilIdle()
        assertTrue(vm.trip.value.isGenerating)

        vm.cancelTripGeneration()
        advanceUntilIdle()

        assertFalse(vm.trip.value.isGenerating)
        assertEquals("Generation cancelled.", vm.trip.value.notice)
        assertNull(vm.trip.value.itinerary)
    }

    // ---------------------------------------------------------- invalidation
    @Test
    fun `adding a stop invalidates the route`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()
        assertFalse(vm.trip.value.isStale)

        vm.addToTrip(place("c"))

        assertTrue(vm.trip.value.isStale)
        assertNotNull(vm.trip.value.staleBanner)
        assertFalse(vm.trip.value.canViewRoute)
    }

    @Test
    fun `reordering a stop invalidates the route`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()

        vm.moveInTrip("a", 1)

        assertTrue(vm.trip.value.isStale)
    }

    @Test
    fun `changing transport invalidates the route`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()

        vm.setTripTransport(TravelMode.BICYCLE)

        assertTrue(vm.trip.value.isStale)
    }

    @Test
    fun `editing a visit length only recomputes the schedule`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()
        val callsAfterGeneration = repository.calls.size

        vm.setVisitMinutes("a", 15)

        assertFalse(vm.trip.value.isStale)
        assertTrue(vm.trip.value.canViewRoute)
        // No provider call: the schedule is recomputed locally.
        assertEquals(callsAfterGeneration, repository.calls.size)
        assertEquals(15, vm.trip.value.localPreview?.entries?.first()?.visitMinutes)
    }

    @Test
    fun `editing the departure time only recomputes the schedule`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()
        val callsAfterGeneration = repository.calls.size

        vm.setDepartureTime("10:00")

        assertFalse(vm.trip.value.isStale)
        assertEquals(callsAfterGeneration, repository.calls.size)
        assertEquals("10:00", vm.trip.value.localPreview?.entries?.first()?.arrivalTime)
    }

    @Test
    fun `changing the time budget only recomputes the schedule`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()

        vm.setAvailableMinutes(120)

        assertFalse(vm.trip.value.isStale)
        assertEquals(120, vm.trip.value.localPreview?.availableMinutes)
        assertEquals(1, repository.calls.size)
    }

    // -------------------------------------------------------- route refresh
    @Test
    fun `recalculate asks for a route-only refresh`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a", "b")
        vm.generateTrip()
        advanceUntilIdle()

        vm.recalculateTripRoute()
        advanceUntilIdle()

        val refresh = repository.calls.last()
        assertTrue(refresh.recalculateOnly)
        // The draft order and the known visit lengths are sent back unchanged.
        assertEquals(listOf("a", "b"), refresh.destinations.map { it.place.placeId })
        assertEquals(30, refresh.destinations[0].visitMinutes)
        assertFalse(vm.trip.value.isStale)
    }

    @Test
    fun `recalculating before generating is refused`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.recalculateTripRoute()
        advanceUntilIdle()

        assertTrue(repository.calls.isEmpty())
        assertTrue(vm.trip.value.notice!!.contains("Generate an itinerary"))
    }

    // -------------------------------------------------------------- consent
    @Test
    fun `no origin is sent when sharing is off and nothing was chosen`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a")

        vm.generateTrip()
        advanceUntilIdle()

        assertNull(repository.calls.single().origin)
    }

    @Test
    fun `an explicitly chosen origin is sent`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.withStops("a")
        vm.useMyLocationAsTripOrigin()
        advanceUntilIdle()

        vm.generateTrip()
        advanceUntilIdle()

        assertNotNull(repository.calls.single().origin)
    }

    // ------------------------------------------------------------ tab state
    @Test
    fun `switching modes keeps the trip state`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.withStops("a", "b")
        vm.onTripPromptChange("a museum day")
        vm.generateTrip()
        advanceUntilIdle()

        vm.setMode(PlannerMode.EXPLORE)
        vm.setMode(PlannerMode.TRIP)

        assertEquals("a museum day", vm.trip.value.prompt)
        assertEquals(2, vm.trip.value.draft.size)
        assertNotNull(vm.trip.value.itinerary)
    }

    // ------------------------------------------------------------- draft rules
    @Test
    fun `duplicate stops are refused`() {
        val vm = viewModel(FakeRepository())
        vm.addToTrip(place("a"))
        vm.addToTrip(place("a"))

        assertEquals(1, vm.trip.value.draft.size)
        assertTrue(vm.explore.value.notice!!.contains("already in your trip"))
    }

    @Test
    fun `the waypoint limit is enforced`() {
        val vm = viewModel(FakeRepository())
        repeat(ItineraryDraft.MAX_WAYPOINTS) { vm.addToTrip(place("p$it")) }
        vm.addToTrip(place("overflow"))

        assertEquals(ItineraryDraft.MAX_WAYPOINTS, vm.trip.value.draft.size)
        assertTrue(vm.explore.value.notice!!.contains("maximum"))
    }
}

// Top-level so the nested fake repository can build the same fixtures as the tests.
private fun place(id: String) = PlaceRecommendation(
    placeId = id,
    name = "Place $id",
    point = GeoPoint(-7.25, 112.75),
    verified = VerifiedAttributes(formattedAddress = "Place $id Street"),
)

private fun samplePlan(title: String = "A day out") = Itinerary(
    title = title,
    stops = listOf("a", "b").mapIndexed { index, id ->
        ItineraryStop(
            order = index + 1,
            placeId = id,
            name = "Place $id",
            point = GeoPoint(-7.25, 112.75),
            visitMinutes = 30,
            arrivalTime = "09:05",
            departureTime = "09:35",
        )
    },
    legs = listOf(
        ItineraryLeg(
            order = 1,
            fromPlaceId = "a",
            toPlaceId = "b",
            mode = TravelMode.WALK,
            distanceMeters = 800.0,
            durationSeconds = 600.0,
        ),
    ),
    originLeg = ItineraryLeg(
        order = 1,
        fromPlaceId = "origin",
        toPlaceId = "a",
        mode = TravelMode.WALK,
        distanceMeters = 400.0,
        durationSeconds = 300.0,
    ),
    totals = ItineraryTotals(
        travelMinutes = 15,
        visitMinutes = 60,
        totalMinutes = 75,
        distanceMeters = 1200.0,
        stopCount = 2,
        legCount = 1,
    ),
)
