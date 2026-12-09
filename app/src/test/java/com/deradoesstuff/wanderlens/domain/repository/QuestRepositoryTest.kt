package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.data.repository.InMemoryQuestRepository
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestObjective
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.model.QuestValidationType
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QuestRepositoryTest {

    private lateinit var repo: InMemoryQuestRepository

    private val borobudurPoint = GeoPoint(-7.6079, 110.2038)

    @Before
    fun setUp() {
        repo = InMemoryQuestRepository()
    }

    @Test
    fun `accepting quest changes status to ACTIVE`() = runTest {
        val quests = repo.getQuests().first()
        val quest = quests.first()

        val result = repo.acceptQuest(quest.id)
        assertTrue(result.isSuccess)
        assertEquals(QuestStatus.ACTIVE, result.getOrNull()?.status)

        val updatedList = repo.getQuests().first()
        assertEquals(QuestStatus.ACTIVE, updatedList.find { it.id == quest.id }?.status)
    }

    @Test
    fun `accepting quest fails when 5 active quests ceiling is reached`() = runTest {
        // Create 6 available quests
        val testQuests = (1..6).map { i ->
            Quest(
                id = "q_$i",
                title = "Quest $i",
                description = "Desc",
                category = QuestCategory.EXPLORATION,
                difficulty = QuestDifficulty.EASY,
                status = QuestStatus.AVAILABLE,
            )
        }
        repo.addQuests(testQuests)

        // Accept 5 quests
        (1..5).forEach { i ->
            val res = repo.acceptQuest("q_$i")
            assertTrue("Quest $i should be accepted", res.isSuccess)
        }

        // 6th quest accept must fail
        val sixthRes = repo.acceptQuest("q_6")
        assertTrue(sixthRes.isFailure)
        assertTrue(sixthRes.exceptionOrNull()?.message?.contains("Maximum of 5 active quests") == true)
    }

    @Test
    fun `abandoning quest changes status to ABANDONED and awards no XP`() = runTest {
        val quest = repo.getQuests().first().first()
        repo.acceptQuest(quest.id)

        val abandonRes = repo.abandonQuest(quest.id)
        assertTrue(abandonRes.isSuccess)
        assertEquals(QuestStatus.ABANDONED, abandonRes.getOrNull()?.status)

        val profile = repo.getProfile().first()
        assertEquals(0, profile.totalXp)
        assertEquals(1, profile.level)
    }

    @Test
    fun `gps checkin succeeds within 100m, 50m accuracy and 60s freshness`() = runTest {
        val quest = repo.getQuests().first().first()
        repo.acceptQuest(quest.id)

        val gpsObjective = quest.objectives.first { it.validationType == QuestValidationType.GPS_CHECK_IN }

        // Exact location, ±10m accuracy, brand new fix
        val validFix = UserLocation(
            point = borobudurPoint,
            accuracyMeters = 10f,
            timestampMillis = System.currentTimeMillis(),
        )

        val res = repo.completeGpsObjective(quest.id, gpsObjective.id, validFix)
        assertTrue(res.isSuccess)

        val updatedQuest = res.getOrThrow()
        val updatedObj = updatedQuest.objectives.find { it.id == gpsObjective.id }
        assertTrue(updatedObj?.isCompleted == true)
        assertEquals(QuestValidationType.GPS_CHECK_IN, updatedObj?.evidence?.validationType)
    }

    @Test
    fun `gps checkin fails when distance exceeds 100m`() = runTest {
        val quest = repo.getQuests().first().first()
        repo.acceptQuest(quest.id)

        val gpsObjective = quest.objectives.first { it.validationType == QuestValidationType.GPS_CHECK_IN }

        // Far away point (~1.5 km away)
        val farPoint = GeoPoint(-7.6200, 110.2100)
        val farFix = UserLocation(
            point = farPoint,
            accuracyMeters = 10f,
            timestampMillis = System.currentTimeMillis(),
        )

        val res = repo.completeGpsObjective(quest.id, gpsObjective.id, farFix)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("away from") == true)
    }

    @Test
    fun `gps checkin fails when accuracy is worse than 50m`() = runTest {
        val quest = repo.getQuests().first().first()
        repo.acceptQuest(quest.id)

        val gpsObjective = quest.objectives.first { it.validationType == QuestValidationType.GPS_CHECK_IN }

        // Accurate point but bad accuracy (±80m)
        val inaccurateFix = UserLocation(
            point = borobudurPoint,
            accuracyMeters = 80f,
            timestampMillis = System.currentTimeMillis(),
        )

        val res = repo.completeGpsObjective(quest.id, gpsObjective.id, inaccurateFix)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("accuracy") == true)
    }

    @Test
    fun `gps checkin fails when location fix is older than 60s`() = runTest {
        val quest = repo.getQuests().first().first()
        repo.acceptQuest(quest.id)

        val gpsObjective = quest.objectives.first { it.validationType == QuestValidationType.GPS_CHECK_IN }

        // Accurate point but 120s old fix
        val staleFix = UserLocation(
            point = borobudurPoint,
            accuracyMeters = 10f,
            timestampMillis = System.currentTimeMillis() - 120_000L,
        )

        val res = repo.completeGpsObjective(quest.id, gpsObjective.id, staleFix)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("stale") == true)
    }

    @Test
    fun `completing all objectives completes quest, awards XP and unlocks First Steps achievement`() = runTest {
        val quest = repo.getQuests().first().first { it.id == "quest_culinary_snack" }
        repo.acceptQuest(quest.id)

        val photoObj = quest.objectives.first { it.validationType == QuestValidationType.PHOTO_EVIDENCE }
        val selfObj = quest.objectives.first { it.validationType == QuestValidationType.SELF_REPORTED }

        // Complete 1st objective
        val photoRes = repo.completePhotoObjective(
            questId = quest.id,
            objectiveId = photoObj.id,
            photoUri = "file:///tmp/food.jpg",
            observations = listOf("plate of food"),
            explanation = "Delicious local dish",
        )
        assertTrue(photoRes.isSuccess)
        assertEquals(QuestStatus.ACTIVE, photoRes.getOrThrow().status)

        // Complete 2nd objective (quest now fully completed)
        val selfRes = repo.completeSelfReportedObjective(quest.id, selfObj.id)
        assertTrue(selfRes.isSuccess)
        val finalQuest = selfRes.getOrThrow()
        assertEquals(QuestStatus.COMPLETED, finalQuest.status)

        // Verify profile and XP
        val profile = repo.getProfile().first()
        assertEquals(quest.xpReward, profile.totalXp) // Easy = 50 XP
        assertEquals(1, profile.questsCompletedCount)
        assertEquals(1, profile.level)

        // Verify "First Steps" achievement unlocked
        val firstSteps = profile.unlockedAchievements.find { it.id == "first_steps" }
        assertTrue(firstSteps?.isUnlocked == true)
    }

    @Test
    fun `level calculation formula level = 1 + floor(XP over 250)`() = runTest {
        // Complete 3 Hard quests (150 XP each = 450 XP)
        val hardQuests = (1..3).map { i ->
            Quest(
                id = "hard_$i",
                title = "Hard $i",
                description = "Desc",
                category = QuestCategory.EXPLORATION,
                difficulty = QuestDifficulty.HARD,
                status = QuestStatus.AVAILABLE,
                objectives = listOf(
                    QuestObjective("obj_$i", "Do it", QuestValidationType.SELF_REPORTED),
                ),
            )
        }
        repo.addQuests(hardQuests)

        hardQuests.forEach { q ->
            repo.acceptQuest(q.id)
            repo.completeSelfReportedObjective(q.id, q.objectives.first().id)
        }

        val profile = repo.getProfile().first()
        assertEquals(450, profile.totalXp)
        // 1 + floor(450 / 250) = 1 + 1 = Level 2
        assertEquals(2, profile.level)
        assertEquals(200, profile.xpInCurrentLevel) // 450 % 250
    }
}
