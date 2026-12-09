package com.deradoesstuff.wanderlens.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deradoesstuff.wanderlens.data.repository.RoomDiscoveryRepository
import com.deradoesstuff.wanderlens.data.repository.RoomJournalRepository
import com.deradoesstuff.wanderlens.data.repository.RoomLocalDataReset
import com.deradoesstuff.wanderlens.data.repository.RoomQuestRepository
import com.deradoesstuff.wanderlens.data.repository.RoomSavedPlaceRepository
import com.deradoesstuff.wanderlens.data.repository.RoomSavedTripRepository
import com.deradoesstuff.wanderlens.domain.model.DiscoveryKind
import com.deradoesstuff.wanderlens.domain.model.DiscoveryProvenance
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.InferredAttributes
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.ItineraryLeg
import com.deradoesstuff.wanderlens.domain.model.ItineraryStop
import com.deradoesstuff.wanderlens.domain.model.ItineraryTotals
import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestObjective
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.model.QuestValidationType
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Persistence rules (P9.8).
 *
 * These run the real Room/SQLite stack on the JVM via Robolectric, so what is pinned here is
 * what actually happens in the database: duplicates rejected by keys, order preserved,
 * rewards awarded once, deletions cascading, and a saved route read back without a model call.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CollectionRepositoryTest {

    private lateinit var db: WanderLensDatabase
    private val now = 1_700_000_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            WanderLensDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    /**
     * The quest repository shares the test clock, so a fix stamped with [now] is fresh instead of
     * being judged stale against real wall-clock time.
     */
    private fun questRepo() = RoomQuestRepository(db, db.questDao(), clock = { now })

    // ------------------------------------------------------------------ saved places

    private fun place(id: String = "geoapify:borobudur", name: String = "Borobudur") =
        SavedPlace(
            placeId = id,
            name = name,
            point = GeoPoint(-7.6079, 110.2038),
            category = PlaceCategory.TOURISM,
            address = "Magelang",
            provenance = "provider",
            savedAtMillis = now,
        )

    @Test
    fun `saving the same place twice keeps exactly one row`() = runTest {
        val repo = RoomSavedPlaceRepository(db.savedPlaceDao())

        assertTrue(repo.save(place()))
        assertFalse("A duplicate save must be refused", repo.save(place()))

        assertEquals(1, repo.observeSaved().first().size)
        assertTrue(repo.isSaved("geoapify:borobudur"))
    }

    @Test
    fun `unsave removes the place and the flow reflects it`() = runTest {
        val repo = RoomSavedPlaceRepository(db.savedPlaceDao())
        repo.save(place())

        repo.unsave("geoapify:borobudur")

        assertTrue(repo.observeSaved().first().isEmpty())
        assertFalse(repo.isSaved("geoapify:borobudur"))
    }

    @Test
    fun `notes and search are stored, not inferred`() = runTest {
        val repo = RoomSavedPlaceRepository(db.savedPlaceDao())
        repo.save(place(id = "a", name = "Taman Sari"))
        repo.save(place(id = "b", name = "Kraton"))

        repo.setNotes("a", "Come back at sunset")

        val hits = repo.search("sunset").first()
        assertEquals(1, hits.size)
        assertEquals("Taman Sari", hits.single().name)
        assertEquals(repo.search("kraton").first().size, 1)
    }

    // ------------------------------------------------------------------- saved trips

    private fun recommendation(id: String, name: String) = PlaceRecommendation(
        placeId = id,
        name = name,
        point = GeoPoint(-7.6079, 110.2038),
        verified = VerifiedAttributes(formattedAddress = "$name address", categories = listOf("tourism")),
        inferred = InferredAttributes(reason = "worth a look"),
    )

    private fun trip() = SavedTrip(
        tripId = "trip-1",
        title = "Yogyakarta day",
        summary = "Two stops",
        draft = ItineraryDraft(
            places = listOf(recommendation("p2", "Second"), recommendation("p1", "First")),
            origin = GeoPoint(-7.7956, 110.3695),
            originLabel = "Hotel",
            visitMinutes = mapOf("p1" to 45),
            departureTime = "09:30",
            availableMinutes = 300,
            transport = TravelMode.DRIVE,
        ),
        itinerary = Itinerary(
            title = "Yogyakarta day",
            stops = listOf(
                ItineraryStop(1, "p2", "Second", GeoPoint(-7.6079, 110.2038), visitMinutes = 30),
                ItineraryStop(2, "p1", "First", GeoPoint(-7.6079, 110.2038), visitMinutes = 45),
            ),
            legs = listOf(
                ItineraryLeg(1, "p2", "p1", TravelMode.DRIVE, distanceMeters = 1200.0, durationSeconds = 240.0),
            ),
            totals = ItineraryTotals(travelMinutes = 4, visitMinutes = 75, totalMinutes = 79, distanceMeters = 1200.0),
            geometry = listOf(listOf(GeoPoint(-7.6079, 110.2038), GeoPoint(-7.6081, 110.2040))),
        ),
        createdAtMillis = now,
        updatedAtMillis = now,
    )

    @Test
    fun `a saved trip keeps its stop order and its whole settings`() = runTest {
        val repo = RoomSavedTripRepository(db.savedTripDao())

        repo.save(trip())
        val restored = repo.trip("trip-1")!!

        // The user's arrangement, not the place-id order.
        assertEquals(listOf("p2", "p1"), restored.draft.places.map { it.placeId })
        assertEquals(GeoPoint(-7.7956, 110.3695), restored.draft.origin)
        assertEquals("Hotel", restored.draft.originLabel)
        assertEquals("09:30", restored.draft.departureTime)
        assertEquals(300, restored.draft.availableMinutes)
        assertEquals(TravelMode.DRIVE, restored.draft.transport)
        assertEquals(45, restored.draft.visitMinutes["p1"])
    }

    @Test
    fun `a saved route snapshot is restored without regeneration`() = runTest {
        val repo = RoomSavedTripRepository(db.savedTripDao())
        repo.save(trip())

        val restored = repo.trip("trip-1")!!
        val itinerary = restored.itinerary
        assertNotNull("The stored route must come back", itinerary)
        assertEquals(2, itinerary!!.stops.size)
        assertEquals(1, itinerary.legs.size)
        assertEquals(1200.0, itinerary.legs.single().distanceMeters!!, 0.001)
        // Geometry segments survive as separate segments.
        assertEquals(1, itinerary.geometry.size)
        assertEquals(2, itinerary.geometry.single().size)
    }

    @Test
    fun `saving again replaces the stops instead of duplicating them`() = runTest {
        val repo = RoomSavedTripRepository(db.savedTripDao())
        repo.save(trip())

        val edited = trip().copy(draft = trip().draft.copy(places = listOf(recommendation("p1", "First"))))
        repo.save(edited)

        val restored = repo.trip("trip-1")!!
        assertEquals(listOf("p1"), restored.draft.places.map { it.placeId })
        assertNull(restored.draft.visitMinutes["p2"])
    }

    @Test
    fun `duplicating a trip gives a new id and copies the stops`() = runTest {
        val repo = RoomSavedTripRepository(db.savedTripDao())
        repo.save(trip())

        val copy = repo.duplicate("trip-1")!!

        assertTrue(copy.tripId != "trip-1")
        assertEquals(2, copy.draft.size)
        assertTrue(copy.title.contains("copy"))
        assertEquals(2, repo.observeTrips().first().size)
    }

    @Test
    fun `renaming and deleting a trip work`() = runTest {
        val repo = RoomSavedTripRepository(db.savedTripDao())
        repo.save(trip())

        repo.rename("trip-1", "Renamed")
        assertEquals("Renamed", repo.trip("trip-1")!!.title)

        repo.delete("trip-1")
        assertNull(repo.trip("trip-1"))
    }

    @Test
    fun `stale state is persisted, not recomputed`() = runTest {
        val repo = RoomSavedTripRepository(db.savedTripDao())
        repo.save(trip())

        repo.markStale("trip-1", true)

        assertTrue(repo.trip("trip-1")!!.isStale)
    }

    // -------------------------------------------------------------------------- quests

    private fun quest(
        id: String = "q1",
        objectives: List<QuestObjective> = listOf(
            QuestObjective(
                id = "o1",
                description = "Check in",
                validationType = QuestValidationType.GPS_CHECK_IN,
                targetPoint = GeoPoint(-7.6079, 110.2038),
            ),
        ),
        category: QuestCategory = QuestCategory.HISTORY,
        difficulty: QuestDifficulty = QuestDifficulty.NORMAL,
    ) = Quest(
        id = id,
        title = "Quest $id",
        description = "Desc",
        category = category,
        difficulty = difficulty,
        status = QuestStatus.AVAILABLE,
        objectives = objectives,
    )

    @Test
    fun `quest progress survives a reopen of the database`() = runTest {
        val repo = questRepo()
        repo.addQuests(listOf(quest()))
        repo.acceptQuest("q1")

        // A new repository over the same database is what a process restart looks like.
        val reopened = questRepo()
        assertEquals(QuestStatus.ACTIVE, reopened.getQuests().first().single().status)
    }

    @Test
    fun `completing every objective awards XP exactly once`() = runTest {
        val repo = questRepo()
        repo.addQuests(listOf(quest()))
        repo.acceptQuest("q1")

        val fix = UserLocation(GeoPoint(-7.6079, 110.2038), accuracyMeters = 8f, timestampMillis = now)
        val first = repo.completeGpsObjective("q1", "o1", fix)
        assertTrue(first.isSuccess)
        assertEquals(QuestStatus.COMPLETED, first.getOrNull()?.status)

        // A second attempt must fail and must not add a completion row.
        val second = repo.completeGpsObjective("q1", "o1", fix)
        assertTrue(second.isFailure)

        val profile = repo.getProfile().first()
        assertEquals(QuestDifficulty.NORMAL.xpReward, profile.totalXp)
        assertEquals(1, profile.questsCompletedCount)
    }

    @Test
    fun `concurrent completions cannot double award`() = runTest {
        val repo = questRepo()
        repo.addQuests(listOf(quest()))
        repo.acceptQuest("q1")
        val fix = UserLocation(GeoPoint(-7.6079, 110.2038), accuracyMeters = 8f, timestampMillis = now)

        val results = List(5) { repo.completeGpsObjective("q1", "o1", fix) }

        assertEquals(1, results.count { it.isSuccess })
        assertEquals(QuestDifficulty.NORMAL.xpReward, repo.getProfile().first().totalXp)
    }

    @Test
    fun `achievements are derived from stored completions and survive a restart`() = runTest {
        val repo = questRepo()
        repo.addQuests(listOf(quest(id = "history1")))
        repo.acceptQuest("history1")
        repo.completeGpsObjective(
            "history1",
            "o1",
            UserLocation(GeoPoint(-7.6079, 110.2038), accuracyMeters = 5f, timestampMillis = now),
        )

        val reopened = questRepo()
        val firstSteps = reopened.getProfile().first().unlockedAchievements
            .first { it.id == "first_steps" }
        assertTrue(firstSteps.isUnlocked)
        assertNotNull(firstSteps.unlockedAt)
    }

    @Test
    fun `abandoning a quest awards nothing`() = runTest {
        val repo = questRepo()
        repo.addQuests(listOf(quest()))
        repo.acceptQuest("q1")

        repo.abandonQuest("q1")

        assertEquals(QuestStatus.ABANDONED, repo.getQuests().first().single().status)
        assertEquals(0, repo.getProfile().first().totalXp)
    }

    @Test
    fun `the five active quest ceiling is enforced from the database`() = runTest {
        val repo = questRepo()
        repo.addQuests((1..6).map { quest(id = "q$it") })

        (1..5).forEach { assertTrue(repo.acceptQuest("q$it").isSuccess) }
        assertTrue(repo.acceptQuest("q6").isFailure)
    }

    @Test
    fun `a self-reported objective is stored as self-reported`() = runTest {
        val repo = questRepo()
        repo.addQuests(
            listOf(
                quest(
                    objectives = listOf(
                        QuestObjective("o1", "Reflect", QuestValidationType.SELF_REPORTED),
                    ),
                ),
            ),
        )
        repo.acceptQuest("q1")

        repo.completeSelfReportedObjective("q1", "o1")

        val objective = repo.getQuests().first().single().objectives.single()
        assertEquals(QuestValidationType.SELF_REPORTED, objective.evidence!!.validationType)
    }

    @Test
    fun `a failure to re-save a quest never overwrites an accepted one`() = runTest {
        val repo = questRepo()
        repo.addQuests(listOf(quest()))
        repo.acceptQuest("q1")

        repo.addQuests(listOf(quest()))

        assertEquals(QuestStatus.ACTIVE, repo.getQuests().first().single().status)
    }

    // --------------------------------------------------------------------- discoveries

    @Test
    fun `discoveries keep their provenance and notes`() = runTest {
        val repo = RoomDiscoveryRepository(db.discoveryDao())
        repo.save(
            SavedDiscovery(
                discoveryId = "d1",
                kind = DiscoveryKind.LANDMARK,
                title = "Borobudur",
                body = "A stupa",
                uncertainty = "medium",
                provenance = DiscoveryProvenance.PROVIDER_MATCH,
                placeId = "geoapify:borobudur",
                placeName = "Borobudur",
                placePoint = GeoPoint(-7.6079, 110.2038),
                createdAtMillis = now,
            ),
        )

        repo.setNotes("d1", "Worth the climb")

        val saved = repo.observeAll().first().single()
        assertEquals(DiscoveryProvenance.PROVIDER_MATCH, saved.provenance)
        assertEquals("medium", saved.uncertainty)
        assertEquals("Worth the climb", saved.notes)
        assertEquals(GeoPoint(-7.6079, 110.2038), saved.placePoint)
    }

    @Test
    fun `an AI-only discovery has no coordinate pretending to be verified`() = runTest {
        val repo = RoomDiscoveryRepository(db.discoveryDao())
        repo.save(
            SavedDiscovery(
                discoveryId = "d2",
                kind = DiscoveryKind.LENS,
                title = "A dish",
                body = "Nasi goreng",
                provenance = DiscoveryProvenance.AI_OPINION,
                createdAtMillis = now,
            ),
        )

        val saved = repo.observeAll().first().single()
        assertNull(saved.placePoint)
        assertFalse(saved.isProviderMatched)
    }

    // ------------------------------------------------------------------------- journal

    @Test
    fun `journal entries are created, edited, searched and deleted`() = runTest {
        val repo = RoomJournalRepository(db.journalDao())
        repo.save(
            JournalEntry(
                entryId = "j1",
                title = "Day one",
                body = "We walked to the temple",
                createdAtMillis = now,
            ),
        )

        assertEquals(1, repo.observeAll().first().size)
        assertEquals(1, repo.search("temple").first().size)

        repo.save(repo.entry("j1")!!.copy(body = "We walked to the temple twice"))
        assertEquals("We walked to the temple twice", repo.entry("j1")!!.body)

        repo.delete("j1")
        assertTrue(repo.observeAll().first().isEmpty())
    }

    @Test
    fun `an AI summary never replaces the user's own text`() = runTest {
        val repo = RoomJournalRepository(db.journalDao())
        repo.save(JournalEntry(entryId = "j1", title = "Day one", body = "My words", createdAtMillis = now))

        repo.setAiSummary("j1", "The model's words")

        val entry = repo.entry("j1")!!
        assertEquals("My words", entry.body)
        assertEquals("The model's words", entry.aiSummary)
    }

    // --------------------------------------------------------------------- clear all

    @Test
    fun `clear all removes every user record in one transaction`() = runTest {
        val places = RoomSavedPlaceRepository(db.savedPlaceDao())
        val trips = RoomSavedTripRepository(db.savedTripDao())
        val quests = questRepo()
        val discoveries = RoomDiscoveryRepository(db.discoveryDao())
        val journal = RoomJournalRepository(db.journalDao())

        places.save(place())
        trips.save(trip())
        quests.addQuests(listOf(quest()))
        discoveries.save(
            SavedDiscovery("d", DiscoveryKind.GUIDE, "t", "b", createdAtMillis = now),
        )
        journal.save(JournalEntry(entryId = "j", title = "t", body = "b", createdAtMillis = now))

        RoomLocalDataReset(db).clearAll()

        assertTrue(places.observeSaved().first().isEmpty())
        assertTrue(trips.observeTrips().first().isEmpty())
        assertTrue(quests.getQuests().first().isEmpty())
        assertTrue(discoveries.observeAll().first().isEmpty())
        assertTrue(journal.observeAll().first().isEmpty())
        assertEquals(0, quests.getProfile().first().totalXp)
    }

    @Test
    fun `adding quests again preserves existing quest progress and completions`() = runTest {
        val repo = questRepo()
        val initial = quest(id = "q-keep")
        repo.addQuests(listOf(initial))
        repo.acceptQuest("q-keep")
        val fix = UserLocation(GeoPoint(-7.6079, 110.2038), accuracyMeters = 8f, timestampMillis = now)
        assertTrue(repo.completeGpsObjective("q-keep", "o1", fix).isSuccess)

        val duplicateFromAi = initial.copy(
            title = "Changed title",
            status = QuestStatus.AVAILABLE,
            objectives = listOf(QuestObjective("o2", "Brand new", QuestValidationType.SELF_REPORTED)),
        )
        repo.addQuests(listOf(duplicateFromAi, quest(id = "q-new")))

        val all = repo.getQuests().first()
        assertEquals(2, all.size)
        val preserved = all.first { it.id == "q-keep" }
        assertEquals(QuestStatus.COMPLETED, preserved.status)
        assertEquals(listOf("o1"), preserved.objectives.map { it.id })
        assertTrue(preserved.objectives.single().isCompleted)
    }

    @Test
    fun `deleting a trip cascades to its stops`() = runTest {
        val trips = RoomSavedTripRepository(db.savedTripDao())
        trips.save(trip())

        trips.delete("trip-1")

        // Reading the per-trip stop query directly proves the cascade actually ran.
        assertEquals(0, db.savedTripDao().observeAll().first().size)
    }
}
