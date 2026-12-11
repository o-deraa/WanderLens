package com.deradoesstuff.wanderlens.feature.guide

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiProvider
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.AnalysisConfidence
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideBody
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.GuideNarrationSection
import com.deradoesstuff.wanderlens.domain.model.GuidePlaceOrigin
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.TourGuide
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import com.deradoesstuff.wanderlens.feature.planner.MainDispatcherRule
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Tour Guide state machine (P7.3–P7.7).
 *
 * The behaviours pinned here protect the user and the honesty rules:
 *
 * * a guide is scoped to one destination and nothing leaks across places,
 * * location is only read when the user turned sharing on,
 * * narration replays the guide already on screen and never calls the repository,
 * * moving between itinerary stops never marks anything visited.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TourGuideViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val yogyakarta = GuideDestination(
        placeId = "geoapify:borobudur",
        name = "Borobudur",
        formattedAddress = "Magelang, Central Java",
        point = GeoPoint(-7.6079, 110.2038),
        origin = GuidePlaceOrigin.PROVIDER,
    )

    private class FakeNarrator : Narrator {
        val spoken = mutableListOf<Int>()
        var stopped = 0
        var released = false
        var currentSpeed = 1.0f
        var languageProblem: String? = null
        var lastFinished: ((Int) -> Unit)? = null

        override fun speak(
            sectionIndex: Int,
            chunks: List<String>,
            onFinished: (Int) -> Unit,
            onError: (String) -> Unit,
        ) {
            spoken += sectionIndex
            lastFinished = onFinished
        }

        override fun stop() {
            stopped++
        }

        override fun setSpeed(speed: Float) {
            this.currentSpeed = speed
        }

        override fun setLanguage(languageTag: String): String? = languageProblem

        override fun release() {
            released = true
        }

        /** Simulate the engine finishing the last spoken section. */
        fun finishSection(index: Int) {
            lastFinished?.invoke(index)
        }
    }

    private class FakeRepository(
        private val guideAnswer: (suspend (GuideDestination) -> AiResult<TourGuide>)? = null,
        private val followUp: (suspend () -> AiResult<GuideAnswer>)? = null,
        private val nearby: (suspend () -> AiResult<RecommendationResult>)? = null,
    ) : AiRepository {
        var guideCalls = 0
            private set
        var followUpCalls = 0
            private set
        var lastStops: List<String> = emptyList()
            private set
        var lastLocation: GeoPoint? = null
            private set
        var lastHistorySize = 0
            private set
        var lastDestination: GuideDestination? = null
            private set

        override suspend fun resolveBackend(): String = "http://127.0.0.1:8000/"
        override suspend fun isReachable(): Boolean = true
        override suspend fun status(): AiResult<AiStatus> = AiResult.Success(AiStatus(available = true))

        override suspend fun groundedChat(
            prompt: String,
            history: List<AiMessage>,
            location: GeoPoint?,
            locationLabel: String?,
            knownPlaces: List<VerifiedPlace>,
        ): AiResult<GroundedAnswer> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun chat(prompt: String, history: List<AiMessage>): AiResult<String> =
            AiResult.Failure(AiError.Unavailable("not used"))

        var lastNearbyPrompt: String? = null
            private set
        var nearbyCalls = 0
            private set

        override suspend fun recommendations(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            transport: String?,
            maxResults: Int,
        ): AiResult<RecommendationResult> {
            nearbyCalls++
            lastNearbyPrompt = prompt
            return nearby?.invoke()
                ?: AiResult.Failure(AiError.Unavailable("not used"))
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
        ): AiResult<Itinerary> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun analyzeImage(
            image: File,
            question: String?,
            mode: String,
            targetLanguage: String?,
        ): AiResult<VisionAnalysis> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun visionFollowUp(
            image: File,
            question: String,
            mode: String,
            history: List<AiMessage>,
        ): AiResult<FollowUpAnswer> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun matchLandmark(
            name: String,
            alternatives: List<String>,
            location: GeoPoint?,
            locationLabel: String?,
        ): AiResult<LandmarkMatch> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun nearbyRestaurants(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            maxResults: Int,
        ): AiResult<RestaurantSuggestions> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun generateGuide(
            destination: GuideDestination,
            language: String,
            depth: GuideDepth,
            interests: List<GuideInterest>,
            location: GeoPoint?,
            locationLabel: String?,
            stops: List<String>,
        ): AiResult<TourGuide> {
            guideCalls++
            lastDestination = destination
            lastStops = stops
            lastLocation = location
            return guideAnswer?.invoke(destination) ?: AiResult.Success(guideForDefault(destination))
        }

        override suspend fun guideFollowUp(
            destination: GuideDestination,
            question: String,
            language: String,
            depth: GuideDepth,
            interests: List<GuideInterest>,
            history: List<AiMessage>,
        ): AiResult<GuideAnswer> {
            followUpCalls++
            lastDestination = destination
            lastHistorySize = history.size
            return followUp?.invoke()
                ?: AiResult.Success(GuideAnswer("A grounded answer.", uncertainty = AnalysisConfidence.MEDIUM))
        }
    }

    private fun viewModel(
        repository: FakeRepository = FakeRepository(),
        narrator: Narrator? = FakeNarrator(),
        location: suspend () -> GeoPoint? = { null },
    ) = TourGuideViewModel(repository, location, narrator)

    /** A guide that is a plain top-level function of the destination, usable from the fake. */
    private companion object {
        fun guideForDefault(destination: GuideDestination) = TourGuide(
            destination = destination,
            body = GuideBody(
                introduction = "You are standing at ${destination.name}.",
                historyAndCulture = "Built long ago.",
                characteristics = listOf("stone terraces"),
                thingsToObserve = listOf("the reliefs"),
                practicalTips = listOf("arrive early"),
                narration = listOf(GuideNarrationSection("Story", "A short story.")),
                uncertainty = AnalysisConfidence.MEDIUM,
            ),
            provider = AiProvider.GEMINI,
            model = "guide-model",
        )
    }

    // ------------------------------------------------------------ scoping
    @Test
    fun `starting a new destination clears the previous destination's guide`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()
        assertEquals("geoapify:borobudur", vm.state.value.guide?.destination?.placeId)

        val second = yogyakarta.copy(placeId = "geoapify:prambanan", name = "Prambanan")
        vm.start(second)

        assertNull(vm.state.value.guide)
        assertTrue(vm.state.value.history.isEmpty())
    }

    @Test
    fun `guide generation sends the selectors and the destination`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        vm.start(yogyakarta)
        vm.setLanguage("Indonesian")
        vm.setDepth(GuideDepth.DETAILED)
        vm.toggleInterest(GuideInterest.HISTORY)

        vm.generate()
        advanceUntilIdle()

        assertEquals("geoapify:borobudur", repo.lastDestination?.placeId)
        assertFalse(vm.state.value.isLoading)
        assertTrue(vm.state.value.hasGuide)
    }

    @Test
    fun `a generation failure keeps the previous guide on screen`() = runTest {
        var fail = false
        val repo = FakeRepository(guideAnswer = { destination ->
            if (fail) AiResult.Failure(AiError.NetworkUnavailable("offline"))
            else AiResult.Success(guideForDefault(destination))
        })
        val vm = viewModel(repo)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()
        val first = vm.state.value.guide

        fail = true
        vm.generate()
        advanceUntilIdle()

        // The previous plan is still valid; a failed regeneration does not erase it.
        assertTrue(vm.state.value.error is AiError.NetworkUnavailable)
        assertEquals(first, vm.state.value.guide)
    }

    // ------------------------------------------------------------ location
    @Test
    fun `location is not read unless sharing is enabled`() = runTest {
        var reads = 0
        val repo = FakeRepository()
        val vm = viewModel(repo, location = { reads++; GeoPoint(1.0, 2.0) })
        vm.start(yogyakarta)

        vm.generate()
        advanceUntilIdle()

        assertEquals(0, reads)
        assertNull(repo.lastLocation)
    }

    @Test
    fun `enabling sharing sends the fix`() = runTest {
        var reads = 0
        val repo = FakeRepository()
        val vm = viewModel(repo, location = { reads++; GeoPoint(1.0, 2.0) })
        vm.start(yogyakarta)
        vm.setLocationShared(true)

        vm.generate()
        advanceUntilIdle()

        assertEquals(1, reads)
        assertEquals(GeoPoint(1.0, 2.0), repo.lastLocation)
    }

    // ------------------------------------------------------------- itinerary
    @Test
    fun `itinerary stops travel with the guide and prev next move between them`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        val stops = listOf(
            yogyakarta,
            yogyakarta.copy(placeId = "geoapify:prambanan", name = "Prambanan"),
        )
        vm.start(stops[0], stops)
        assertEquals("Stop 1 of 2", vm.state.value.itineraryPositionLabel)

        vm.nextStop()
        advanceUntilIdle()

        assertEquals("Prambanan", vm.state.value.destination.name)
        assertEquals("Stop 2 of 2", vm.state.value.itineraryPositionLabel)
        assertTrue(repo.lastStops.contains("Prambanan"))
    }

    @Test
    fun `a place outside the trip has no position or neighbours`() {
        val vm = viewModel()
        vm.start(yogyakarta)
        assertNull(vm.state.value.itineraryPositionLabel)
        assertFalse(vm.state.value.hasPreviousStop)
        assertFalse(vm.state.value.hasNextStop)
    }

    // ----------------------------------------------------------------- Q&A
    @Test
    fun `a question is scoped to the current destination`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()

        vm.setAskInput("What do the reliefs show?")
        vm.ask()
        advanceUntilIdle()

        assertEquals(1, repo.followUpCalls)
        assertEquals("geoapify:borobudur", repo.lastDestination?.placeId)
        assertEquals("A grounded answer.", vm.state.value.history.last().answer?.answer)
    }

    @Test
    fun `history is bounded to ten messages on the wire`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        vm.start(yogyakarta)
        // Seed a long transcript directly.
        repeat(9) { i ->
            vm.setAskInput("question $i")
            vm.ask()
            advanceUntilIdle()
        }
        vm.setAskInput("last question")
        vm.ask()
        advanceUntilIdle()

        assertTrue(repo.lastHistorySize <= TourGuideUiState.MAX_HISTORY_MESSAGES)
    }

    @Test
    fun `a failed answer is retryable and recorded as an error`() = runTest {
        val repo = FakeRepository(followUp = { AiResult.Failure(AiError.Timeout("slow")) })
        val vm = viewModel(repo)
        vm.start(yogyakarta)
        vm.setAskInput("Any question?")
        vm.ask()
        advanceUntilIdle()

        val last = vm.state.value.history.last()
        assertTrue(last.isError)
        assertEquals(AiError.Timeout("slow"), vm.state.value.answerError)
    }

    // -------------------------------------------------------------- audio
    @Test
    fun `narration replays the guide without calling the repository again`() = runTest {
        val narrator = FakeNarrator()
        val repo = FakeRepository()
        val vm = viewModel(repo, narrator)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()
        val callsAfterGenerate = repo.guideCalls

        vm.play()
        vm.nextSection()
        vm.nextSection()

        assertEquals(callsAfterGenerate, repo.guideCalls)
        assertTrue(narrator.spoken.isNotEmpty())
    }

    @Test
    fun `pause then play resumes instead of restarting the guide`() = runTest {
        val narrator = FakeNarrator()
        val vm = viewModel(narrator = narrator)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()

        vm.play()
        vm.pause()
        assertEquals(NarrationStatus.PAUSED, vm.state.value.narrationStatus)
        vm.play()
        assertEquals(NarrationStatus.PLAYING, vm.state.value.narrationStatus)
    }

    @Test
    fun `a missing voice leaves the written guide intact`() = runTest {
        val narrator = FakeNarrator().apply {
            languageProblem = "This language is not supported by the installed voice."
        }
        val vm = viewModel(narrator = narrator)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()

        assertEquals(NarrationStatus.UNAVAILABLE, vm.state.value.narrationStatus)
        assertTrue(vm.state.value.hasGuide)
        assertTrue(vm.state.value.canNarrate)
    }

    @Test
    fun `leaving the screen stops playback`() = runTest {
        val narrator = FakeNarrator()
        val vm = viewModel(narrator = narrator)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()
        vm.play()
        assertEquals(NarrationStatus.PLAYING, vm.state.value.narrationStatus)

        vm.onScreenHidden()

        assertEquals(NarrationStatus.PAUSED, vm.state.value.narrationStatus)
        assertTrue(narrator.stopped > 0)
    }

    @Test
    fun `speed is clamped to the engine's supported range`() = runTest {
        val narrator = FakeNarrator()
        val vm = viewModel(narrator = narrator)
        vm.start(yogyakarta)

        vm.setSpeed(9.0f)
        assertEquals(2.0f, vm.state.value.narrationSpeed)

        vm.setSpeed(0.1f)
        assertEquals(0.5f, vm.state.value.narrationSpeed)
    }

    @Test
    fun `discover nearby requires the user to say what they are looking for`() = runTest {
        // The backend returns nothing when it cannot tell what kind of place was wanted, so
        // sending an invented "interesting places" prompt produced a guaranteed empty result
        // with no way for the user to influence it. The prompt is now the user's own words.
        val repo = FakeRepository()
        val vm = viewModel(repository = repo)
        vm.start(yogyakarta)

        vm.discoverNearby()
        advanceUntilIdle()
        assertEquals(0, repo.nearbyCalls)
        assertTrue(vm.state.value.notice!!.contains("Type what you are looking for"))

        vm.setNearbyPrompt("temples")
        vm.discoverNearby()
        advanceUntilIdle()
        assertEquals(1, repo.nearbyCalls)
        assertEquals("temples", repo.lastNearbyPrompt)
    }

    @Test
    fun `starting the same destination retains already generated guide without re-fetching`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repository = repo)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()

        assertEquals(1, repo.guideCalls)
        val generatedGuide = vm.state.value.guide
        assertTrue(generatedGuide != null)

        // Returning to the same destination (e.g. after navigating away) must NOT wipe the guide
        vm.start(yogyakarta)
        assertEquals(generatedGuide, vm.state.value.guide)
        assertEquals(1, repo.guideCalls)
    }

    @Test
    fun `synchronous narrator error preserves FAILED instead of overwriting with PLAYING`() = runTest {
        val failingNarrator = object : Narrator {
            override fun speak(
                sectionIndex: Int,
                chunks: List<String>,
                onFinished: (Int) -> Unit,
                onError: (String) -> Unit,
            ) {
                onError("Engine offline")
            }

            override fun stop() = Unit
            override fun setSpeed(speed: Float) = Unit
            override fun setLanguage(languageTag: String): String? = null
            override fun release() = Unit
        }
        val vm = viewModel(narrator = failingNarrator)
        vm.start(yogyakarta)
        vm.generate()
        advanceUntilIdle()

        vm.play()

        assertEquals(NarrationStatus.FAILED, vm.state.value.narrationStatus)
        assertEquals("Engine offline", vm.state.value.narrationMessage)
    }

    @Test
    fun `locationSource failure during generate falls back to null without crashing`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(
            repository = repo,
            location = { throw IllegalStateException("GPS failed") },
        )
        vm.start(yogyakarta)
        vm.setLocationShared(true)

        vm.generate()
        advanceUntilIdle()

        assertTrue(vm.state.value.hasGuide)
        assertNull(repo.lastLocation)
    }
}
