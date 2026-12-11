package com.deradoesstuff.wanderlens.feature.quest

import com.deradoesstuff.wanderlens.data.repository.InMemoryQuestRepository
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.PhotoValidation
import com.deradoesstuff.wanderlens.domain.model.PhotoValidationResult
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestGeneration
import com.deradoesstuff.wanderlens.domain.model.QuestObjective
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.model.QuestValidationType
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.model.TourGuide
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import com.deradoesstuff.wanderlens.feature.planner.MainDispatcherRule
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Adventure Mode state holder (P8.1–P8.6).
 *
 * The behaviours pinned here protect the honesty rules:
 *
 * * nothing is generated without an explicit action,
 * * a check-in needs a real fix and reports the repository's reason when refused,
 * * only a photo MATCH completes an objective; UNCERTAIN awards nothing and allows a retry,
 * * an empty generation is disclosed, never padded with invented quests.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QuestViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val photoQuest = Quest(
        id = "q_photo",
        title = "Photo Quest",
        description = "Take a photo",
        category = QuestCategory.PHOTOGRAPHY,
        difficulty = QuestDifficulty.EASY,
        status = QuestStatus.AVAILABLE,
        objectives = listOf(
            QuestObjective(
                id = "o1",
                description = "Photograph a stupa",
                validationType = QuestValidationType.PHOTO_EVIDENCE,
            ),
        ),
    )

    private class FakeAi(
        private val generation: AiResult<QuestGeneration> =
            AiResult.Success(QuestGeneration()),
        private val validation: AiResult<PhotoValidation> =
            AiResult.Success(PhotoValidation()),
    ) : AiRepository {
        var generateCalls = 0
        var validateCalls = 0
        var lastInterests: List<String> = emptyList()
        var lastLocation: GeoPoint? = null
        var lastStops: List<String> = emptyList()

        override suspend fun resolveBackend(): String? = "http://127.0.0.1:8000/"

        override suspend fun isReachable(): Boolean = true

        override suspend fun generateQuests(
            interests: List<String>,
            difficulty: String?,
            durationMinutes: Int?,
            location: GeoPoint?,
            locationLabel: String?,
            stops: List<String>,
            language: String,
        ): AiResult<QuestGeneration> {
            generateCalls++
            lastInterests = interests
            lastLocation = location
            lastStops = stops
            return generation
        }

        override suspend fun validateQuestPhoto(
            image: File,
            objectiveDescription: String,
        ): AiResult<PhotoValidation> {
            validateCalls++
            return validation
        }

        // Everything else is unused by the quest screen; a typed failure keeps it honest.
        private fun unused(): AiResult<Nothing> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun status(): AiResult<AiStatus> = unused()

        override suspend fun groundedChat(
            prompt: String,
            history: List<AiMessage>,
            location: GeoPoint?,
            locationLabel: String?,
            knownPlaces: List<VerifiedPlace>,
        ): AiResult<GroundedAnswer> = unused()

        override suspend fun chat(prompt: String, history: List<AiMessage>): AiResult<String> = unused()

        override suspend fun recommendations(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            transport: String?,
            maxResults: Int,
        ): AiResult<RecommendationResult> = unused()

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
        ): AiResult<Itinerary> = unused()

        override suspend fun analyzeImage(
            image: File,
            question: String?,
            mode: String,
            targetLanguage: String?,
        ): AiResult<VisionAnalysis> = unused()

        override suspend fun visionFollowUp(
            image: File,
            question: String,
            mode: String,
            history: List<AiMessage>,
        ): AiResult<FollowUpAnswer> = unused()

        override suspend fun matchLandmark(
            name: String,
            alternatives: List<String>,
            location: GeoPoint?,
            locationLabel: String?,
        ): AiResult<LandmarkMatch> = unused()

        override suspend fun nearbyRestaurants(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            maxResults: Int,
        ): AiResult<RestaurantSuggestions> = unused()

        override suspend fun generateGuide(
            destination: GuideDestination,
            language: String,
            depth: GuideDepth,
            interests: List<GuideInterest>,
            location: GeoPoint?,
            locationLabel: String?,
            stops: List<String>,
        ): AiResult<TourGuide> = unused()

        override suspend fun guideFollowUp(
            destination: GuideDestination,
            question: String,
            language: String,
            depth: GuideDepth,
            interests: List<GuideInterest>,
            history: List<AiMessage>,
        ): AiResult<GuideAnswer> = unused()
    }

    private fun viewModel(
        repo: InMemoryQuestRepository = InMemoryQuestRepository(initialQuests = listOf(photoQuest)),
        ai: AiRepository = FakeAi(),
        fix: suspend () -> LocatedFix? = { null },
        stops: () -> List<String> = { emptyList() },
    ) = QuestViewModel(
        repository = repo,
        aiRepository = ai,
        locationSource = fix,
        itineraryStops = stops,
    )

    @Test
    fun `quests and profile are observed from the repository`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(1, vm.state.value.quests.size)
        assertEquals(1, vm.state.value.available.size)
        assertEquals(1, vm.state.value.profile.level)
        assertEquals(0, vm.state.value.profile.totalXp)
    }

    @Test
    fun `generation is never automatic`() = runTest {
        val ai = FakeAi()
        viewModel(ai = ai)
        advanceUntilIdle()

        // Opening the dashboard spends no provider request.
        assertEquals(0, ai.generateCalls)
    }

    @Test
    fun `discover generates quests and discloses an empty result`() = runTest {
        val ai = FakeAi(generation = AiResult.Success(QuestGeneration(quests = emptyList())))
        val vm = viewModel(ai = ai)

        vm.generateQuests()
        advanceUntilIdle()

        assertEquals(1, ai.generateCalls)
        assertTrue(vm.state.value.notice!!.contains("Nothing was invented"))
    }

    @Test
    fun `generated quests are added without overwriting accepted ones`() = runTest {
        val repo = InMemoryQuestRepository(initialQuests = listOf(photoQuest))
        val vm = viewModel(repo = repo)
        advanceUntilIdle()

        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        val newQuest = photoQuest.copy(id = "q_new", title = "New", status = QuestStatus.AVAILABLE)
        val ai = FakeAi(generation = AiResult.Success(QuestGeneration(quests = listOf(newQuest))))
        val vm2 = viewModel(repo = repo, ai = ai)
        advanceUntilIdle()

        vm2.generateQuests()
        advanceUntilIdle()

        val quests = vm2.state.value.quests
        assertEquals(2, quests.size)
        assertEquals(QuestStatus.ACTIVE, quests.first { it.id == photoQuest.id }.status)
    }

    @Test
    fun `generation failure surfaces a typed message and clears the spinner`() = runTest {
        val ai = FakeAi(generation = AiResult.Failure(AiError.QuotaExhausted("quota", retryAfterSeconds = 60)))
        val vm = viewModel(ai = ai)

        vm.generateQuests()
        advanceUntilIdle()

        assertFalse(vm.state.value.isGenerating)
        assertTrue(vm.state.value.error!!.contains("quota"))
    }

    @Test
    fun `check-in without a fix is refused before touching the repository`() = runTest {
        val vm = viewModel(fix = { null })
        advanceUntilIdle()
        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        vm.checkIn(photoQuest.id, "o1")
        advanceUntilIdle()

        assertTrue(vm.state.value.checkInMessage!!.contains("No location fix"))
        assertEquals(QuestStatus.ACTIVE, vm.state.value.quests.first().status)
    }

    @Test
    fun `photo MATCH completes the quest and awards XP exactly once`() = runTest {
        val ai = FakeAi(
            validation = AiResult.Success(
                PhotoValidation(
                    verdict = PhotoValidationResult.MATCH,
                    observations = listOf("a stupa"),
                    explanation = "Visible stupa",
                ),
            ),
        )
        val vm = viewModel(ai = ai)
        advanceUntilIdle()
        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        vm.submitPhoto(File("evidence.jpg"), photoQuest.id, "o1", "Photograph a stupa")
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(1, ai.validateCalls)
        assertEquals(QuestStatus.COMPLETED, state.quests.first().status)
        assertEquals(QuestDifficulty.EASY.xpReward, state.profile.totalXp)
        assertTrue(state.rewardMessage!!.contains("XP"))
        assertNotNull(state.profile.unlockedAchievements.first { it.id == "first_steps" }.unlockedAt)
    }

    @Test
    fun `photo UNCERTAIN awards nothing and permits a retry`() = runTest {
        val ai = FakeAi(
            validation = AiResult.Success(
                PhotoValidation(verdict = PhotoValidationResult.UNCERTAIN, explanation = "Blurry"),
            ),
        )
        val vm = viewModel(ai = ai)
        advanceUntilIdle()
        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        vm.submitPhoto(File("evidence.jpg"), photoQuest.id, "o1", "Photograph a stupa")
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(QuestStatus.ACTIVE, state.quests.first().status)
        assertEquals(0, state.profile.totalXp)
        assertEquals("Blurry", state.checkInMessage)
    }

    @Test
    fun `photo NO_MATCH keeps the quest active`() = runTest {
        val ai = FakeAi(
            validation = AiResult.Success(PhotoValidation(verdict = PhotoValidationResult.NO_MATCH)),
        )
        val vm = viewModel(ai = ai)
        advanceUntilIdle()
        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        vm.submitPhoto(File("evidence.jpg"), photoQuest.id, "o1", "Photograph a stupa")
        advanceUntilIdle()

        assertEquals(QuestStatus.ACTIVE, vm.state.value.quests.first().status)
        assertEquals(0, vm.state.value.profile.totalXp)
    }

    @Test
    fun `abandoning awards no XP`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        vm.abandonQuest(photoQuest.id)
        advanceUntilIdle()

        assertEquals(QuestStatus.ABANDONED, vm.state.value.quests.first().status)
        assertEquals(0, vm.state.value.profile.totalXp)
    }

    @Test
    fun `interest selection is bounded and sent lowercase`() = runTest {
        val ai = FakeAi()
        val vm = viewModel(ai = ai)

        QuestCategory.entries.forEach { vm.toggleInterest(it) }
        assertEquals(QuestViewModel.MAX_INTERESTS, vm.state.value.interests.size)

        vm.generateQuests()
        advanceUntilIdle()
        assertEquals(listOf("exploration", "photography", "culinary"), ai.lastInterests)
    }

    @Test
    fun `generation sends no coordinates until the user shares location`() = runTest {
        val ai = FakeAi()
        val fix = LocatedFix(GeoPoint(-7.6079, 110.2038), accuracyMeters = 8f, timestampMillis = 0)
        val vm = viewModel(ai = ai, fix = { fix })

        vm.generateQuests()
        advanceUntilIdle()
        assertEquals(null, ai.lastLocation)

        vm.setShareLocation(true)
        vm.generateQuests()
        advanceUntilIdle()
        assertEquals(fix.point, ai.lastLocation)
    }

    @Test
    fun `the active trip is sent as bounded context only`() = runTest {
        val ai = FakeAi()
        val vm = viewModel(ai = ai, stops = { (1..20).map { "Stop $it" } })

        vm.generateQuests()
        advanceUntilIdle()

        assertEquals(QuestViewModel.MAX_ITINERARY_STOPS, ai.lastStops.size)
    }

    @Test
    fun `distance preview reports metres and accuracy without completing anything`() = runTest {
        val fix = LocatedFix(GeoPoint(-7.6079, 110.2038), accuracyMeters = 12f, timestampMillis = 0)
        val vm = viewModel(
            repo = InMemoryQuestRepository(
                initialQuests = listOf(
                    photoQuest.copy(
                        objectives = listOf(
                            QuestObjective(
                                id = "o1",
                                description = "Stand at the stupa",
                                validationType = QuestValidationType.GPS_CHECK_IN,
                                targetPoint = GeoPoint(-7.6079, 110.2038),
                            ),
                        ),
                    ),
                ),
            ),
            fix = { fix },
        )
        advanceUntilIdle()
        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        vm.previewCheckIn(photoQuest.id, "o1")
        advanceUntilIdle()

        val message = vm.state.value.checkInMessage!!
        assertTrue(message.contains("0 m away"))
        assertTrue(message.contains("±12 m"))
        assertEquals(QuestStatus.ACTIVE, vm.state.value.quests.first().status)
    }

    @Test
    fun `filters narrow the visible list and explain an empty result`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        vm.setCategoryFilter(QuestCategory.CULINARY)
        assertTrue(vm.state.value.available.isEmpty())
        assertTrue(vm.state.value.emptyMessage!!.contains("filters"))
    }

    @Test
    fun `initial and updated interests are bounded and used by generation`() = runTest {
        val ai = FakeAi()
        val vm = QuestViewModel(
            repository = InMemoryQuestRepository(initialQuests = listOf(photoQuest)),
            aiRepository = ai,
            initialInterests = QuestCategory.entries,
        )
        assertEquals(
            listOf(QuestCategory.EXPLORATION, QuestCategory.PHOTOGRAPHY, QuestCategory.CULINARY),
            vm.state.value.interests,
        )

        vm.setInterests(listOf(QuestCategory.HISTORY, QuestCategory.CULTURE, QuestCategory.NATURE, QuestCategory.CULINARY))
        assertEquals(
            listOf(QuestCategory.HISTORY, QuestCategory.CULTURE, QuestCategory.NATURE),
            vm.state.value.interests,
        )

        vm.generateQuests()
        advanceUntilIdle()
        assertEquals(listOf("history", "culture", "nature"), ai.lastInterests)
    }

    @Test
    fun `cancelled photo validation resets isSubmittingPhoto`() = runTest {
        val ai = FakeAi(validation = AiResult.Failure(AiError.Cancelled))
        val vm = viewModel(ai = ai)
        advanceUntilIdle()

        vm.submitPhoto(File("evidence.jpg"), photoQuest.id, "o1", "Photograph a stupa")
        advanceUntilIdle()

        assertFalse(vm.state.value.isSubmittingPhoto)
    }

    @Test
    fun `concurrent rapid checkIn calls share active job without duplicate check-in`() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<LocatedFix?>()
        var fixCalls = 0
        val vm = viewModel(
            fix = {
                fixCalls++
                gate.await()
            },
        )
        advanceUntilIdle()
        vm.acceptQuest(photoQuest.id)
        advanceUntilIdle()

        vm.checkIn(photoQuest.id, "o1")
        vm.checkIn(photoQuest.id, "o1")
        gate.complete(null)
        advanceUntilIdle()

        assertEquals(1, fixCalls)
    }
}
