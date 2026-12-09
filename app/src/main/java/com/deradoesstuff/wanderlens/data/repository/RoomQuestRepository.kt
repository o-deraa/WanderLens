package com.deradoesstuff.wanderlens.data.repository

import androidx.room.withTransaction
import com.deradoesstuff.wanderlens.data.local.AchievementEntity
import com.deradoesstuff.wanderlens.data.local.QuestCompletionEntity
import com.deradoesstuff.wanderlens.data.local.QuestDao
import com.deradoesstuff.wanderlens.data.local.QuestEntity
import com.deradoesstuff.wanderlens.data.local.QuestObjectiveEntity
import com.deradoesstuff.wanderlens.data.local.QuestWithObjectives
import com.deradoesstuff.wanderlens.data.local.WanderLensDatabase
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Room-backed Adventure Mode (P9.3).
 *
 * The state machine, the five-active-quest ceiling, the GPS rules and the evidence
 * distinctions are unchanged from P8 — this class only changes *where* they are stored.
 *
 * Reward safety comes from the schema, not from careful code:
 *
 * * `quest_completions.quest_id` is the primary key, so a second award for the same quest is an
 *   `INSERT OR IGNORE` no-op even if two requests race, or the process restarts mid-award.
 * * Objective completion is a conditional `UPDATE ... WHERE is_completed = 0`, so the second
 *   caller sees zero rows changed and cannot re-award.
 *
 * Every completion and its reward insert happen inside one transaction.
 */
class RoomQuestRepository(
    private val db: WanderLensDatabase,
    private val dao: QuestDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : QuestRepository {

    override fun getProfile(): Flow<AdventureProfile> =
        combine(dao.observeCompletions(), dao.observeAchievements()) { completions, achievements ->
            val unlocked = achievements.associateBy { it.achievement_id }
            AdventureProfile(
                totalXp = completions.sumOf { it.xp },
                questsCompletedCount = completions.size,
                // A missing achievement is a locked one, so every definition is always present.
                unlockedAchievements = Achievements.ALL.map { definition ->
                    unlocked[definition.id]?.let { row ->
                        definition.copy(isUnlocked = true, unlockedAt = Instant.ofEpochMilli(row.unlocked_at))
                    } ?: definition
                },
            )
        }

    override fun getQuests(): Flow<List<Quest>> =
        dao.observeQuests().map { rows -> rows.map { it.toDomain() } }

    override suspend fun addQuests(quests: List<Quest>) {
        if (quests.isEmpty()) return
        // IGNORE on the primary key: a regenerated quest never overwrites an accepted or
        // completed quest or wipes its objectives.
        db.withTransaction {
            val rowIds = dao.insertQuests(quests.map { it.toEntity(clock()) })
            val newObjectives = quests.zip(rowIds)
                .filter { (_, rowId) -> rowId != -1L }
                .flatMap { (quest, _) ->
                    quest.objectives.mapIndexed { i, o -> o.toEntity(quest.id, i) }
                }
            if (newObjectives.isNotEmpty()) {
                dao.insertObjectives(newObjectives)
            }
        }
    }

    override suspend fun acceptQuest(questId: String): Result<Quest> = db.withTransaction {
        val row = dao.questById(questId)
            ?: return@withTransaction Result.failure(
                IllegalArgumentException("Quest not found: $questId"),
            )
        val quest = row.toDomain()
        if (quest.status != QuestStatus.AVAILABLE) {
            return@withTransaction Result.failure(
                IllegalStateException("Quest is not available: ${quest.status}"),
            )
        }
        if (dao.activeCount() >= MAX_ACTIVE_QUESTS) {
            return@withTransaction Result.failure(
                IllegalStateException(
                    "Maximum of $MAX_ACTIVE_QUESTS active quests reached. " +
                        "Abandon or complete an active quest first.",
                ),
            )
        }
        dao.setStatus(questId, QuestStatus.ACTIVE.name, clock())
        Result.success(quest.copy(status = QuestStatus.ACTIVE))
    }

    override suspend fun abandonQuest(questId: String): Result<Quest> = db.withTransaction {
        val row = dao.questById(questId)
            ?: return@withTransaction Result.failure(
                IllegalArgumentException("Quest not found: $questId"),
            )
        val quest = row.toDomain()
        if (quest.status != QuestStatus.ACTIVE) {
            return@withTransaction Result.failure(
                IllegalStateException("Quest is not active: ${quest.status}"),
            )
        }
        // An abandoned quest earns nothing, so no completion row is ever written for it.
        dao.setStatus(questId, QuestStatus.ABANDONED.name, clock())
        Result.success(quest.copy(status = QuestStatus.ABANDONED))
    }

    override suspend fun completeGpsObjective(
        questId: String,
        objectiveId: String,
        userLocation: UserLocation,
    ): Result<Quest> {
        val row = dao.questById(questId)
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))
        val quest = row.toDomain()
        if (quest.status != QuestStatus.ACTIVE) {
            return Result.failure(IllegalStateException("Quest must be active to complete objectives"))
        }
        val objective = quest.objectives.find { it.id == objectiveId }
            ?: return Result.failure(IllegalArgumentException("Objective not found: $objectiveId"))
        if (objective.isCompleted) {
            return Result.failure(IllegalStateException("Objective is already completed"))
        }
        if (objective.validationType != QuestValidationType.GPS_CHECK_IN) {
            return Result.failure(
                IllegalArgumentException(
                    "Objective validation type is ${objective.validationType}, not GPS_CHECK_IN",
                ),
            )
        }
        val target = objective.targetPoint ?: quest.providerDestination?.point
            ?: return Result.failure(
                IllegalStateException("Objective has no target coordinate for GPS check-in"),
            )

        if (userLocation.accuracyMeters > MAX_GPS_ACCURACY_METERS) {
            return Result.failure(
                IllegalArgumentException(
                    "Location accuracy (±${userLocation.accuracyMeters.toInt()}m) is " +
                        "insufficient. Required: ±${MAX_GPS_ACCURACY_METERS.toInt()}m or better.",
                ),
            )
        }
        val ageSeconds = (clock() - userLocation.timestampMillis) / 1000L
        if (ageSeconds > MAX_GPS_AGE_SECONDS) {
            return Result.failure(
                IllegalArgumentException(
                    "Location fix is stale (${ageSeconds}s old). " +
                        "Required: within $MAX_GPS_AGE_SECONDS s.",
                ),
            )
        }
        val distance = userLocation.point.distanceMetersTo(target)
        if (distance > MAX_GPS_RADIUS_METERS) {
            val name = objective.targetPlaceName ?: quest.providerDestination?.name ?: "target location"
            return Result.failure(
                IllegalArgumentException(
                    "You are ${distance.toInt()}m away from $name. " +
                        "Must be within ${MAX_GPS_RADIUS_METERS.toInt()}m to check in.",
                ),
            )
        }
        return completeObjective(
            questId = questId,
            objectiveId = objectiveId,
            validationType = QuestValidationType.GPS_CHECK_IN,
            // Only the distance and accuracy are kept: a precise coordinate trace is not.
            distance = distance,
            accuracy = userLocation.accuracyMeters,
            explanation = null,
        )
    }

    override suspend fun completePhotoObjective(
        questId: String,
        objectiveId: String,
        photoUri: String,
        observations: List<String>,
        explanation: String?,
    ): Result<Quest> {
        val row = dao.questById(questId)
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))
        if (row.quest.status != QuestStatus.ACTIVE.name) {
            return Result.failure(IllegalStateException("Quest must be active to complete objectives"))
        }
        if (row.objectives.none { it.objective_id == objectiveId }) {
            return Result.failure(IllegalArgumentException("Objective not found: $objectiveId"))
        }
        return completeObjective(
            questId = questId,
            objectiveId = objectiveId,
            validationType = QuestValidationType.PHOTO_EVIDENCE,
            distance = null,
            accuracy = null,
            // The photo is deleted after upload; only the summary survives.
            explanation = (observations.take(3).joinToString("; ") + ".").takeIf {
                observations.isNotEmpty()
            } ?: explanation?.take(500),
        )
    }

    override suspend fun completeSelfReportedObjective(
        questId: String,
        objectiveId: String,
    ): Result<Quest> {
        val row = dao.questById(questId)
            ?: return Result.failure(IllegalArgumentException("Quest not found: $questId"))
        if (row.quest.status != QuestStatus.ACTIVE.name) {
            return Result.failure(IllegalStateException("Quest must be active to complete objectives"))
        }
        if (row.objectives.none { it.objective_id == objectiveId }) {
            return Result.failure(IllegalArgumentException("Objective not found: $objectiveId"))
        }
        return completeObjective(
            questId = questId,
            objectiveId = objectiveId,
            validationType = QuestValidationType.SELF_REPORTED,
            distance = null,
            accuracy = null,
            explanation = "Self-reported by user",
        )
    }

    /** Complete one objective and, when it was the last, award exactly once — atomically. */
    private suspend fun completeObjective(
        questId: String,
        objectiveId: String,
        validationType: QuestValidationType,
        distance: Double?,
        accuracy: Float?,
        explanation: String?,
    ): Result<Quest> = db.withTransaction {
        val now = clock()
        val changed = dao.completeObjective(
            questId = questId,
            objectiveId = objectiveId,
            now = now,
            evidenceType = validationType.name,
            explanation = explanation,
            distance = distance,
            accuracy = accuracy,
        )
        if (changed == 0) {
            return@withTransaction Result.failure(
                IllegalStateException("Objective is already completed"),
            )
        }

        val row = dao.questById(questId)
            ?: return@withTransaction Result.failure(
                IllegalArgumentException("Quest not found: $questId"),
            )
        val remaining = dao.remainingObjectives(questId)
        if (remaining > 0) {
            return@withTransaction Result.success(row.toDomain())
        }

        dao.setStatus(questId, QuestStatus.COMPLETED.name, now)

        // The completion row is the reward: its primary key makes a second award impossible.
        val quest = row.toDomain()
        val awarded = dao.insertCompletion(
            QuestCompletionEntity(
                quest_id = questId,
                category = quest.category.name,
                difficulty = quest.difficulty.name,
                xp = quest.xpReward,
                completed_at = now,
            ),
        ) != -1L

        if (awarded) {
            unlockAchievements(now)
        }

        Result.success(quest.copy(status = QuestStatus.COMPLETED))
    }

    /**
     * Derive achievements from the completion records in the database, not from a counter held
     * in memory. Re-running it is therefore harmless, and it survives a restart.
     */
    private suspend fun unlockAchievements(now: Long) {
        val snapshot = completionsOf()
        val byCategory = snapshot.groupingBy { it.category }.eachCount()
        val historyCulture = (byCategory[QuestCategory.HISTORY.name] ?: 0) +
            (byCategory[QuestCategory.CULTURE.name] ?: 0)

        val rules = mapOf(
            Achievements.FIRST_STEPS.id to { snapshot.size >= 1 },
            Achievements.EXPLORER.id to { snapshot.size >= 5 },
            Achievements.MASTER_WANDERER.id to { snapshot.size >= 20 },
            Achievements.HISTORY_HUNTER.id to { historyCulture >= 3 },
            Achievements.FOOD_ADVENTURER.id to { (byCategory[QuestCategory.CULINARY.name] ?: 0) >= 3 },
            Achievements.SHUTTERBUG.id to { (byCategory[QuestCategory.PHOTOGRAPHY.name] ?: 0) >= 5 },
        )
        for ((id, unlocked) in rules) {
            if (unlocked()) {
                // IGNORE keeps the original unlock time; an achievement never re-unlocks.
                dao.insertAchievement(AchievementEntity(id, now))
            }
        }
    }

    /** One-shot read of the completion rows, used inside a transaction only. */
    private suspend fun completionsOf(): List<QuestCompletionEntity> =
        dao.completionsSnapshot()

    companion object {
        const val MAX_ACTIVE_QUESTS = 5
        const val MAX_GPS_RADIUS_METERS = 100.0
        const val MAX_GPS_ACCURACY_METERS = 50.0f
        const val MAX_GPS_AGE_SECONDS = 60L
    }
}

// ------------------------------------------------------------------------------ mapping

internal fun Quest.toEntity(now: Long): QuestEntity = QuestEntity(
    quest_id = id,
    title = title,
    description = description,
    category = category.name,
    difficulty = difficulty.name,
    status = status.name,
    estimated_minutes = estimatedMinutes,
    destination_place_id = providerDestination?.id,
    destination_name = providerDestination?.name,
    destination_address = providerDestination?.formattedAddress,
    destination_latitude = providerDestination?.point?.latitude,
    destination_longitude = providerDestination?.point?.longitude,
    destination_category = providerDestination?.category?.name,
    warnings = warnings.joinToString("\n"),
    limitations = limitations.joinToString("\n"),
    assumptions = assumptions.joinToString("\n"),
    updated_at = now,
)

internal fun QuestObjective.toEntity(questId: String, position: Int): QuestObjectiveEntity =
    QuestObjectiveEntity(
        quest_id = questId,
        objective_id = id,
        position = position,
        description = description,
        validation_type = validationType.name,
        target_place_name = targetPlaceName,
        target_latitude = targetPoint?.latitude,
        target_longitude = targetPoint?.longitude,
        is_completed = isCompleted,
        completed_at = evidence?.timestamp?.toEpochMilli(),
        evidence_type = evidence?.validationType?.name,
        evidence_explanation = evidence?.explanation,
        evidence_distance_meters = evidence?.distanceMeters,
        evidence_accuracy_meters = evidence?.accuracyMeters,
    )

internal fun QuestWithObjectives.toDomain(): Quest {
    val destination = if (
        quest.destination_place_id != null &&
        quest.destination_latitude != null &&
        quest.destination_longitude != null
    ) {
        Place(
            id = quest.destination_place_id,
            name = quest.destination_name.orEmpty(),
            formattedAddress = quest.destination_address.orEmpty(),
            point = GeoPoint(quest.destination_latitude, quest.destination_longitude),
            category = PlaceCategory.entries.firstOrNull { it.name == quest.destination_category }
                ?: PlaceCategory.OTHER,
        )
    } else {
        null
    }

    return Quest(
        id = quest.quest_id,
        title = quest.title,
        description = quest.description,
        category = QuestCategory.entries.firstOrNull { it.name == quest.category }
            ?: QuestCategory.EXPLORATION,
        difficulty = QuestDifficulty.entries.firstOrNull { it.name == quest.difficulty }
            ?: QuestDifficulty.NORMAL,
        status = QuestStatus.entries.firstOrNull { it.name == quest.status }
            ?: QuestStatus.AVAILABLE,
        estimatedMinutes = quest.estimated_minutes,
        providerDestination = destination,
        objectives = objectives.sortedBy { it.position }.map { it.toDomain() },
        warnings = quest.warnings.lines().filter { it.isNotBlank() },
        limitations = quest.limitations.lines().filter { it.isNotBlank() },
        assumptions = quest.assumptions.lines().filter { it.isNotBlank() },
    )
}

internal fun QuestObjectiveEntity.toDomain(): QuestObjective = QuestObjective(
    id = objective_id,
    description = description,
    validationType = QuestValidationType.entries.firstOrNull { it.name == validation_type }
        ?: QuestValidationType.SELF_REPORTED,
    targetPlaceName = target_place_name,
    targetPoint = if (target_latitude != null && target_longitude != null) {
        GeoPoint(target_latitude, target_longitude)
    } else {
        null
    },
    isCompleted = is_completed,
    evidence = evidence_type?.let { type ->
        QuestEvidence(
            validationType = QuestValidationType.entries.firstOrNull { it.name == type }
                ?: QuestValidationType.SELF_REPORTED,
            timestamp = Instant.ofEpochMilli(completed_at ?: 0L),
            distanceMeters = evidence_distance_meters,
            accuracyMeters = evidence_accuracy_meters,
            explanation = evidence_explanation,
        )
    },
)
