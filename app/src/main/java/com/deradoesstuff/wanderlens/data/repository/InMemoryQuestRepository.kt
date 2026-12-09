package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.domain.model.Achievement
import com.deradoesstuff.wanderlens.domain.model.Achievements
import com.deradoesstuff.wanderlens.domain.model.AdventureProfile
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestEvidence
import com.deradoesstuff.wanderlens.domain.model.QuestObjective
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.model.QuestValidationType
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import com.deradoesstuff.wanderlens.domain.repository.QuestRepository
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory implementation of [QuestRepository] for Adventure Mode (P8.0).
 *
 * Designed for clean migration to Room/DataStore in P9.
 *
 * Rules enforced:
 * - Max 5 active quests concurrently.
 * - Haversine distance <= 100m, accuracy <= 50m, fix age <= 60s for GPS check-in.
 * - Atomic reward and achievement calculation.
 */
class InMemoryQuestRepository(
    initialQuests: List<Quest> = defaultStarterQuests(),
    initialProfile: AdventureProfile = AdventureProfile(unlockedAchievements = Achievements.ALL),
) : QuestRepository {

    private val mutex = Mutex()
    private val _quests = MutableStateFlow(initialQuests)
    private val _profile = MutableStateFlow(initialProfile)

    override fun getProfile(): Flow<AdventureProfile> = _profile.asStateFlow()

    override fun getQuests(): Flow<List<Quest>> = _quests.asStateFlow()

    override suspend fun addQuests(quests: List<Quest>): Unit = mutex.withLock {
        val existingIds = _quests.value.map { it.id }.toSet()
        val uniqueNew = quests.filterNot { it.id in existingIds }
        if (uniqueNew.isNotEmpty()) {
            _quests.value = uniqueNew + _quests.value
        }
    }

    override suspend fun acceptQuest(questId: String): Result<Quest> = mutex.withLock {
        val currentList = _quests.value
        val quest = currentList.find { it.id == questId }
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))

        if (quest.status != QuestStatus.AVAILABLE) {
            return Result.failure(IllegalStateException("Quest is not available: ${quest.status}"))
        }

        val activeCount = currentList.count { it.status == QuestStatus.ACTIVE }
        if (activeCount >= MAX_ACTIVE_QUESTS) {
            return Result.failure(IllegalStateException("Maximum of $MAX_ACTIVE_QUESTS active quests reached. Abandon or complete an active quest first."))
        }

        val updated = quest.copy(status = QuestStatus.ACTIVE)
        _quests.value = currentList.map { if (it.id == questId) updated else it }
        Result.success(updated)
    }

    override suspend fun abandonQuest(questId: String): Result<Quest> = mutex.withLock {
        val currentList = _quests.value
        val quest = currentList.find { it.id == questId }
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))

        if (quest.status != QuestStatus.ACTIVE) {
            return Result.failure(IllegalStateException("Quest is not active: ${quest.status}"))
        }

        val updated = quest.copy(status = QuestStatus.ABANDONED)
        _quests.value = currentList.map { if (it.id == questId) updated else it }
        Result.success(updated)
    }

    override suspend fun completeGpsObjective(
        questId: String,
        objectiveId: String,
        userLocation: UserLocation,
    ): Result<Quest> = mutex.withLock {
        val currentList = _quests.value
        val quest = currentList.find { it.id == questId }
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))

        if (quest.status != QuestStatus.ACTIVE) {
            return Result.failure(IllegalStateException("Quest must be active to complete objectives"))
        }

        val objective = quest.objectives.find { it.id == objectiveId }
            ?: return Result.failure(IllegalArgumentException("Objective not found: $objectiveId"))

        if (objective.isCompleted) {
            return Result.failure(IllegalStateException("Objective is already completed"))
        }

        if (objective.validationType != QuestValidationType.GPS_CHECK_IN) {
            return Result.failure(IllegalArgumentException("Objective validation type is ${objective.validationType}, not GPS_CHECK_IN"))
        }

        val targetPoint = objective.targetPoint
            ?: quest.providerDestination?.point
            ?: return Result.failure(IllegalStateException("Objective has no target coordinate for GPS check-in"))

        // Accuracy check: max 50m
        if (userLocation.accuracyMeters > MAX_GPS_ACCURACY_METERS) {
            return Result.failure(
                IllegalArgumentException("Location accuracy (±${userLocation.accuracyMeters.toInt()}m) is insufficient. Required: ±${MAX_GPS_ACCURACY_METERS.toInt()}m or better."),
            )
        }

        // Age check: max 60s
        val ageSeconds = (System.currentTimeMillis() - userLocation.timestampMillis) / 1000L
        if (ageSeconds > MAX_GPS_AGE_SECONDS) {
            return Result.failure(
                IllegalArgumentException("Location fix is stale (${ageSeconds}s old). Required: within ${MAX_GPS_AGE_SECONDS}s."),
            )
        }

        // Distance check: max 100m
        val distanceMeters = userLocation.point.distanceMetersTo(targetPoint)
        if (distanceMeters > MAX_GPS_RADIUS_METERS) {
            val placeName = objective.targetPlaceName ?: quest.providerDestination?.name ?: "target location"
            return Result.failure(
                IllegalArgumentException("You are ${distanceMeters.toInt()}m away from $placeName. Must be within ${MAX_GPS_RADIUS_METERS.toInt()}m to check in."),
            )
        }

        val evidence = QuestEvidence(
            validationType = QuestValidationType.GPS_CHECK_IN,
            timestamp = Instant.now(),
            distanceMeters = distanceMeters,
            accuracyMeters = userLocation.accuracyMeters,
        )

        val updatedObjective = objective.copy(isCompleted = true, evidence = evidence)
        val updatedObjectives = quest.objectives.map { if (it.id == objectiveId) updatedObjective else it }
        val updatedQuest = quest.copy(objectives = updatedObjectives)

        return processObjectiveCompletion(updatedQuest)
    }

    override suspend fun completePhotoObjective(
        questId: String,
        objectiveId: String,
        photoUri: String,
        observations: List<String>,
        explanation: String?,
    ): Result<Quest> = mutex.withLock {
        val currentList = _quests.value
        val quest = currentList.find { it.id == questId }
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))

        if (quest.status != QuestStatus.ACTIVE) {
            return Result.failure(IllegalStateException("Quest must be active to complete objectives"))
        }

        val objective = quest.objectives.find { it.id == objectiveId }
            ?: return Result.failure(IllegalArgumentException("Objective not found: $objectiveId"))

        if (objective.isCompleted) {
            return Result.failure(IllegalStateException("Objective is already completed"))
        }

        val evidence = QuestEvidence(
            validationType = QuestValidationType.PHOTO_EVIDENCE,
            timestamp = Instant.now(),
            photoUri = photoUri,
            photoObservations = observations,
            explanation = explanation,
        )

        val updatedObjective = objective.copy(isCompleted = true, evidence = evidence)
        val updatedObjectives = quest.objectives.map { if (it.id == objectiveId) updatedObjective else it }
        val updatedQuest = quest.copy(objectives = updatedObjectives)

        return processObjectiveCompletion(updatedQuest)
    }

    override suspend fun completeSelfReportedObjective(
        questId: String,
        objectiveId: String,
    ): Result<Quest> = mutex.withLock {
        val currentList = _quests.value
        val quest = currentList.find { it.id == questId }
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))

        if (quest.status != QuestStatus.ACTIVE) {
            return Result.failure(IllegalStateException("Quest must be active to complete objectives"))
        }

        val objective = quest.objectives.find { it.id == objectiveId }
            ?: return Result.failure(IllegalArgumentException("Objective not found: $objectiveId"))

        if (objective.isCompleted) {
            return Result.failure(IllegalStateException("Objective is already completed"))
        }

        val evidence = QuestEvidence(
            validationType = QuestValidationType.SELF_REPORTED,
            timestamp = Instant.now(),
            explanation = "Self-reported by user",
        )

        val updatedObjective = objective.copy(isCompleted = true, evidence = evidence)
        val updatedObjectives = quest.objectives.map { if (it.id == objectiveId) updatedObjective else it }
        val updatedQuest = quest.copy(objectives = updatedObjectives)

        return processObjectiveCompletion(updatedQuest)
    }

    private fun processObjectiveCompletion(quest: Quest): Result<Quest> {
        val isCompletedNow = quest.isAllObjectivesCompleted
        val finalQuest = if (isCompletedNow) quest.copy(status = QuestStatus.COMPLETED) else quest

        _quests.value = _quests.value.map { if (it.id == finalQuest.id) finalQuest else it }

        if (isCompletedNow) {
            awardXpAndCheckAchievements(finalQuest)
        }

        return Result.success(finalQuest)
    }

    private fun awardXpAndCheckAchievements(completedQuest: Quest) {
        val currentProfile = _profile.value
        val newXp = currentProfile.totalXp + completedQuest.xpReward
        val newCompletedCount = currentProfile.questsCompletedCount + 1

        val allCompletedQuests = _quests.value.filter { it.status == QuestStatus.COMPLETED }

        val categoryCounts = allCompletedQuests.groupingBy { it.category }.eachCount()

        val updatedAchievements = currentProfile.unlockedAchievements.map { achievement ->
            if (achievement.isUnlocked) return@map achievement

            val shouldUnlock = when (achievement.id) {
                Achievements.FIRST_STEPS.id -> newCompletedCount >= 1
                Achievements.EXPLORER.id -> newCompletedCount >= 5
                Achievements.MASTER_WANDERER.id -> newCompletedCount >= 20
                Achievements.HISTORY_HUNTER.id -> (categoryCounts[QuestCategory.HISTORY] ?: 0) + (categoryCounts[QuestCategory.CULTURE] ?: 0) >= 3
                Achievements.FOOD_ADVENTURER.id -> (categoryCounts[QuestCategory.CULINARY] ?: 0) >= 3
                Achievements.SHUTTERBUG.id -> (categoryCounts[QuestCategory.PHOTOGRAPHY] ?: 0) >= 5
                else -> false
            }

            if (shouldUnlock) {
                achievement.copy(isUnlocked = true, unlockedAt = Instant.now())
            } else {
                achievement
            }
        }

        _profile.value = currentProfile.copy(
            totalXp = newXp,
            questsCompletedCount = newCompletedCount,
            unlockedAchievements = updatedAchievements,
        )
    }

    companion object {
        const val MAX_ACTIVE_QUESTS = 5
        const val MAX_GPS_RADIUS_METERS = 100.0
        const val MAX_GPS_ACCURACY_METERS = 50.0f
        const val MAX_GPS_AGE_SECONDS = 60L

        fun defaultStarterQuests(): List<Quest> = listOf(
            Quest(
                id = "quest_borobudur_discovery",
                title = "Borobudur Temple Explorer",
                description = "Discover the ancient stone carvings and panoramic views at Borobudur Temple.",
                category = QuestCategory.HISTORY,
                difficulty = QuestDifficulty.NORMAL,
                status = QuestStatus.AVAILABLE,
                estimatedMinutes = 45,
                providerDestination = Place(
                    id = "geoapify:borobudur",
                    name = "Borobudur Temple",
                    formattedAddress = "Magelang, Central Java",
                    point = GeoPoint(-7.6079, 110.2038),
                    category = PlaceCategory.TOURISM,
                ),
                objectives = listOf(
                    QuestObjective(
                        id = "obj_borobudur_gps",
                        description = "Check in at Borobudur Temple Grounds using GPS",
                        validationType = QuestValidationType.GPS_CHECK_IN,
                        targetPlaceName = "Borobudur Temple",
                        targetPoint = GeoPoint(-7.6079, 110.2038),
                    ),
                    QuestObjective(
                        id = "obj_borobudur_photo",
                        description = "Take a photo of a stupa or stone relief",
                        validationType = QuestValidationType.PHOTO_EVIDENCE,
                    ),
                ),
            ),
            Quest(
                id = "quest_culinary_snack",
                title = "Local Culinary Adventure",
                description = "Try a traditional street snack or local coffee at a nearby café.",
                category = QuestCategory.CULINARY,
                difficulty = QuestDifficulty.EASY,
                status = QuestStatus.AVAILABLE,
                estimatedMinutes = 20,
                objectives = listOf(
                    QuestObjective(
                        id = "obj_culinary_photo",
                        description = "Photograph a local dish or drink",
                        validationType = QuestValidationType.PHOTO_EVIDENCE,
                    ),
                    QuestObjective(
                        id = "obj_culinary_self",
                        description = "Rate your food experience",
                        validationType = QuestValidationType.SELF_REPORTED,
                    ),
                ),
            ),
            Quest(
                id = "quest_architecture_photo",
                title = "Architectural Wonders",
                description = "Capture the geometry and craftsmanship of local landmark architecture.",
                category = QuestCategory.PHOTOGRAPHY,
                difficulty = QuestDifficulty.HARD,
                status = QuestStatus.AVAILABLE,
                estimatedMinutes = 60,
                objectives = listOf(
                    QuestObjective(
                        id = "obj_arch_photo_1",
                        description = "Capture an archway, doorway or façade",
                        validationType = QuestValidationType.PHOTO_EVIDENCE,
                    ),
                    QuestObjective(
                        id = "obj_arch_self",
                        description = "Reflect on the design history",
                        validationType = QuestValidationType.SELF_REPORTED,
                    ),
                ),
            ),
        )
    }
}
