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
import com.deradoesstuff.wanderlens.domain.model.ScheduleConflict
import com.deradoesstuff.wanderlens.domain.model.TravelIntent
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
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
 * One authoritative destination collection (P5.7).
 *
 * The reported regressions were all the same bug: the plan and the editable draft were two
 * lists. A nine-stop plan showed "0" in the counter, and a recalculation then sent only the
 * two places the user had added by hand, wiping the plan.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TripActiveStateTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeRepository(
        private val answer: (suspend () -> AiResult<Itinerary>)? = null,
    ) : AiRepository {
        val sent = mutableListOf<List<String>>()
        val recalcs = mutableListOf<Boolean>()

        override suspend fun resolveBackend(): String = "http://127.0.0.1:8000/"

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
            sent += destinations.map { it.place.placeId }
            recalcs += recalculateOnly
            return answer?.invoke() ?: AiResult.Success(planOf("a", "b"))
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
    }

    private fun viewModel(repository: FakeRepository) =
        PlannerViewModel(repository = repository, locationSource = { null })

    // ------------------------------------------------- plan becomes active trip
    @Test
    fun `generation synchronises the plan into the draft`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("x", "y", "z")) })
        vm.onTripPromptChange("three places")

        vm.generateTrip()
        advanceUntilIdle()

        val trip = vm.trip.value
        // The counter and the plan describe the same three stops.
        assertEquals(3, trip.draft.size)
        assertEquals(3, trip.itinerary?.stops?.size)
        assertEquals(listOf("x", "y", "z"), trip.draft.placeIds)
    }

    @Test
    fun `the Discover surface sees the same stops as the Trip surface`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("x", "y")) })
        vm.onTripPromptChange("two places")

        vm.generateTrip()
        advanceUntilIdle()

        // Both surfaces read the one draft, so "Add to trip" cannot start a second list.
        assertEquals(vm.trip.value.draft.placeIds, vm.explore.value.draft.placeIds)
    }

    @Test
    fun `adding two places to a generated plan appends instead of replacing`() = runTest {
        val repository = FakeRepository { AiResult.Success(planOf("x", "y", "z")) }
        val vm = viewModel(repository)
        vm.onTripPromptChange("three places")

        vm.generateTrip()
        advanceUntilIdle()

        vm.addToTrip(rec("p"))
        vm.addToTrip(rec("q"))

        assertEquals(listOf("x", "y", "z", "p", "q"), vm.trip.value.draft.placeIds)
        assertTrue("appending invalidates the route", vm.trip.value.isStale)
    }

    @Test
    fun `recalculating after an append sends every active destination`() = runTest {
        val repository = FakeRepository {
            AiResult.Success(planOf("x", "y", "z", "p", "q"))
        }
        val vm = viewModel(repository)
        vm.onTripPromptChange("three places")
        vm.generateTrip()
        advanceUntilIdle()

        vm.addToTrip(rec("p"))
        vm.addToTrip(rec("q"))
        vm.recalculateTripRoute()
        advanceUntilIdle()

        // The whole five-stop trip, in order, and no stop was dropped or reordered.
        assertEquals(listOf("x", "y", "z", "p", "q"), repository.sent.last())
        assertTrue(repository.recalcs.last())
        assertEquals(listOf("x", "y", "z", "p", "q"), vm.trip.value.draft.placeIds)
        assertFalse(vm.trip.value.isStale)
    }

    @Test
    fun `recalculation never reorders or removes stops`() = runTest {
        // The backend answers in a different order; the draft must keep the user's.
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("c", "a", "b")) })
        vm.onTripPromptChange("three places")
        vm.generateTrip()
        advanceUntilIdle()

        vm.recalculateTripRoute()
        advanceUntilIdle()

        assertEquals(listOf("c", "a", "b"), vm.trip.value.itinerary?.stops?.map { it.placeId })
        assertEquals(listOf("c", "a", "b"), vm.trip.value.draft.placeIds)
    }

    @Test
    fun `visit lengths survive a recalculation`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("x", "y")) })
        vm.onTripPromptChange("two places")
        vm.generateTrip()
        advanceUntilIdle()

        vm.setVisitMinutes("x", 90)
        vm.recalculateTripRoute()
        advanceUntilIdle()

        assertEquals(90, vm.trip.value.draft.visitMinutesFor("x"))
    }

    // ------------------------------------------------------------- duplicates
    @Test
    fun `a duplicate stop is refused with a reason`() = runTest {
        val vm = viewModel(FakeRepository())
        vm.addToTrip(rec("a"))

        vm.addToTrip(rec("a"))

        assertEquals(1, vm.trip.value.draft.size)
        assertTrue(vm.trip.value.notice!!.contains("already in your trip"))
    }

    // --------------------------------------------------------------- capacity
    @Test
    fun `ten stops are accepted without an origin`() {
        val draft = (1..10).fold(ItineraryDraft()) { acc, i -> acc.add(rec("p$i")) }

        assertEquals(10, draft.size)
        assertEquals(10, draft.waypointCount)
        assertFalse(draft.canAddMore)
        assertEquals(10, draft.capacityForPlaces)
    }

    @Test
    fun `an origin costs one waypoint`() {
        val draft = (1..10).fold(ItineraryDraft()) { acc, i -> acc.add(rec("p$i")) }
            .withOrigin(GeoPoint(-7.25, 112.75), "Here")

        // 10 stops + an origin would be 11 waypoints, which the backend rejects, so the
        // draft reports no room rather than letting the user build an unsendable trip.
        assertEquals(11, draft.waypointCount)
        assertFalse(draft.canAddMore)
        assertEquals(9, draft.capacityForPlaces)
    }

    @Test
    fun `the eleventh stop is refused with an actionable message`() = runTest {
        val vm = viewModel(FakeRepository())
        (1..10).forEach { vm.addToTrip(rec("p$it")) }

        vm.addToTrip(rec("p11"))

        assertEquals(10, vm.trip.value.draft.size)
        assertTrue(vm.trip.value.notice!!.contains("maximum for one route"))
    }

    @Test
    fun `an origin reports the reduced stop capacity`() = runTest {
        val vm = viewModel(FakeRepository())
        (1..9).forEach { vm.addToTrip(rec("p$it")) }
        vm.setOrigin(GeoPoint(-7.25, 112.75), "Here")

        vm.addToTrip(rec("p10"))

        assertEquals(9, vm.trip.value.draft.size)
        assertTrue(vm.trip.value.notice!!.contains("with a start point"))
    }

    @Test
    fun `a generated plan cannot exceed the draft capacity`() {
        val draft = (1..10).fold(ItineraryDraft()) { acc, i -> acc.add(rec("p$i")) }

        val trimmed = draft.withPlaces((1..12).map { rec("g$it") })

        assertEquals(10, trimmed.size)
        assertEquals("g1", trimmed.placeIds.first())
    }

    @Test
    fun `a generated plan with duplicate ids is de-duplicated`() {
        val draft = ItineraryDraft().withPlaces(listOf(rec("a"), rec("a"), rec("b")))

        assertEquals(listOf("a", "b"), draft.placeIds)
    }

    // -------------------------------------------------------------- new trip
    @Test
    fun `clear stops drops the plan and keeps the settings`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("a", "b")) })
        vm.onTripPromptChange("two places")
        vm.setAvailableMinutes(240)
        vm.generateTrip()
        advanceUntilIdle()

        vm.clearTrip()

        val trip = vm.trip.value
        assertTrue(trip.draft.isEmpty)
        // A plan whose stops are gone would rebuild the counter/plan mismatch.
        assertNull(trip.itinerary)
        assertEquals(240, trip.draft.availableMinutes)
    }

    @Test
    fun `new trip resets the settings too`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("a", "b")) })
        vm.onTripPromptChange("two places")
        vm.setAvailableMinutes(240)
        vm.setDepartureTime("09:00")
        vm.generateTrip()
        advanceUntilIdle()

        vm.newTrip()

        val trip = vm.trip.value
        assertTrue(trip.draft.isEmpty)
        assertNull(trip.draft.availableMinutes)
        assertNull(trip.draft.departureTime)
        assertNull(trip.itinerary)
        assertNull(trip.localPreview)
    }

    // --------------------------------------------------------------- summary
    @Test
    fun `the summary reports the plan's own totals, never zero`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("a", "b")) })
        vm.onTripPromptChange("two places")
        vm.setAvailableMinutes(240)
        vm.generateTrip()
        advanceUntilIdle()

        val summary = vm.trip.value.summary!!

        assertEquals(2, summary.stopCount)
        assertEquals(60, summary.visitMinutes)
        assertTrue(summary.totalMinutes > 0)
        assertNotNull(summary.availableMinutes)
    }

    @Test
    fun `a plan that overruns cannot claim it fits`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("a", "b")) })
        vm.onTripPromptChange("two places")
        vm.setAvailableMinutes(15)
        vm.generateTrip()
        advanceUntilIdle()

        val summary = vm.trip.value.summary!!

        assertFalse(summary.fitsBudget)
        assertNotNull(summary.overBudgetMinutes)
        assertTrue(summary.overBudgetMinutes!! > 0)
    }

    @Test
    fun `a summary with an unrouted leg never claims it fits`() = runTest {
        val unrouted = planOf("a", "b").copy(
            legs = emptyList(),
            totals = ItineraryTotals(
                travelMinutes = 0,
                visitMinutes = 60,
                totalMinutes = 60,
                stopCount = 2,
                unroutableLegs = 1,
            ),
        )
        val vm = viewModel(FakeRepository { AiResult.Success(unrouted) })
        vm.onTripPromptChange("two places")
        vm.setAvailableMinutes(600)
        vm.generateTrip()
        advanceUntilIdle()

        val summary = vm.trip.value.summary!!

        // 60 of 600 would "fit", but a missing leg means the total is only a lower bound.
        assertTrue(summary.isLowerBound)
        assertFalse(summary.fitsBudget)
        assertNull(summary.overBudgetMinutes)
    }

    @Test
    fun `a backend time conflict suppresses the fits message`() = runTest {
        val conflicted = planOf("a", "b").copy(
            conflicts = listOf(
                ScheduleConflict(kind = "time", message = "Needs 690 min but you allowed 240."),
            ),
        )
        val vm = viewModel(FakeRepository { AiResult.Success(conflicted) })
        vm.onTripPromptChange("two places")
        vm.setAvailableMinutes(600)
        vm.generateTrip()
        advanceUntilIdle()

        assertFalse(vm.trip.value.summary!!.fitsBudget)
        assertTrue(vm.trip.value.summary!!.hasTimeConflict)
    }

    // -------------------------------------------------------------- failure
    @Test
    fun `a failed regeneration keeps the active trip intact`() = runTest {
        var fail = false
        val vm = viewModel(
            FakeRepository {
                if (fail) AiResult.Failure(AiError.Unavailable("down"))
                else AiResult.Success(planOf("a", "b"))
            },
        )
        vm.onTripPromptChange("two places")
        vm.generateTrip()
        advanceUntilIdle()

        fail = true
        vm.generateTrip()
        advanceUntilIdle()

        val trip = vm.trip.value
        assertNotNull(trip.itinerary)
        assertEquals(listOf("a", "b"), trip.draft.placeIds)
        assertNotNull(trip.error)
    }

    // ------------------------------------------------------- invalidation
    @Test
    fun `removing a stop invalidates the route but keeps the plan`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("a", "b")) })
        vm.onTripPromptChange("two places")
        vm.generateTrip()
        advanceUntilIdle()

        vm.removeFromTrip("b")

        assertTrue(vm.trip.value.isStale)
        assertNotNull(vm.trip.value.itinerary)
        assertFalse(vm.trip.value.canViewRoute)
    }

    @Test
    fun `a visit-length edit does not invalidate the route`() = runTest {
        val vm = viewModel(FakeRepository { AiResult.Success(planOf("a", "b")) })
        vm.onTripPromptChange("two places")
        vm.generateTrip()
        advanceUntilIdle()

        vm.setVisitMinutes("a", 60)

        // Schedule-only edit: no provider call is needed and the route stays valid.
        assertFalse(vm.trip.value.isStale)
        assertTrue(vm.trip.value.canViewRoute)
    }

    @Test
    fun `setting origin when ten stops already exist is refused with notice`() = runTest {
        val vm = viewModel(FakeRepository())
        (1..ItineraryDraft.MAX_WAYPOINTS).forEach { vm.addToTrip(rec("p$it")) }

        vm.setOrigin(GeoPoint(-7.25, 112.75), "Here")

        assertNull(vm.trip.value.draft.origin)
        assertEquals(ItineraryDraft.MAX_WAYPOINTS, vm.trip.value.draft.waypointCount)
        assertTrue(vm.trip.value.notice!!.contains("waypoints"))
    }

    @Test
    fun `generateTrip skips GPS auto-origin when ten stops already exist`() = runTest {
        var sentOrigin: GeoPoint? = GeoPoint(0.0, 0.0)
        val repo = object : AiRepository by FakeRepository() {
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
                sentOrigin = origin
                return AiResult.Success(planOf("a", "b"))
            }
        }
        val vm = PlannerViewModel(
            repository = repo,
            locationSource = { GeoPoint(-7.25, 112.75) },
        )
        vm.onShareLocationChange(true)
        (1..ItineraryDraft.MAX_WAYPOINTS).forEach { vm.addToTrip(rec("p$it")) }
        vm.onTripPromptChange("full route")

        vm.generateTrip()
        advanceUntilIdle()

        assertNull(sentOrigin)
    }

    @Test
    fun `newTrip rotates trip id without overwriting previously saved trip`() = runTest {
        val savedTrips = mutableMapOf<String, com.deradoesstuff.wanderlens.domain.model.SavedTrip>()
        val tripsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<com.deradoesstuff.wanderlens.domain.model.SavedTrip>>(emptyList())
        val tripRepo = object : com.deradoesstuff.wanderlens.domain.repository.SavedTripRepository {
            override fun observeTrips() = tripsFlow
            override suspend fun trip(tripId: String) = savedTrips[tripId]
            override suspend fun lastActiveTrip() = savedTrips.values.maxByOrNull { it.updatedAtMillis }
            override suspend fun save(trip: com.deradoesstuff.wanderlens.domain.model.SavedTrip) {
                savedTrips[trip.tripId] = trip
                tripsFlow.value = savedTrips.values.toList()
            }
            override suspend fun rename(tripId: String, title: String) = Unit
            override suspend fun delete(tripId: String) {
                savedTrips.remove(tripId)
                tripsFlow.value = savedTrips.values.toList()
            }
            override suspend fun duplicate(tripId: String) = null
            override suspend fun markStale(tripId: String, stale: Boolean) = Unit
        }
        val vm = PlannerViewModel(
            repository = FakeRepository(),
            locationSource = { null },
            tripRepository = tripRepo,
        )
        vm.addToTrip(rec("a"))
        advanceUntilIdle()
        val firstTrip = savedTrips.values.single()

        vm.newTrip()
        vm.addToTrip(rec("b"))
        advanceUntilIdle()

        assertEquals(2, savedTrips.size)
        assertEquals(listOf("a"), savedTrips[firstTrip.tripId]?.draft?.placeIds)
    }
}

// ------------------------------------------------------------------- fixtures
private fun rec(id: String) = PlaceRecommendation(
    placeId = id,
    name = "Place $id",
    point = GeoPoint(-7.25, 112.75),
    verified = VerifiedAttributes(formattedAddress = "Place $id Street"),
)

private fun planOf(vararg ids: String) = Itinerary(
    title = "A day out",
    stops = ids.mapIndexed { index, id ->
        ItineraryStop(
            order = index + 1,
            placeId = id,
            name = "Place $id",
            point = GeoPoint(-7.25, 112.75),
            visitMinutes = 30,
        )
    },
    legs = ids.drop(1).mapIndexed { index, id ->
        ItineraryLeg(
            order = index + 1,
            fromPlaceId = ids[index],
            toPlaceId = id,
            mode = TravelMode.WALK,
            distanceMeters = 800.0,
            durationSeconds = 600.0,
        )
    },
    totals = ItineraryTotals(
        travelMinutes = 10 * (ids.size - 1),
        visitMinutes = 30 * ids.size,
        totalMinutes = 10 * (ids.size - 1) + 30 * ids.size,
        distanceMeters = 800.0 * (ids.size - 1),
        stopCount = ids.size,
        legCount = ids.size - 1,
    ),
)
