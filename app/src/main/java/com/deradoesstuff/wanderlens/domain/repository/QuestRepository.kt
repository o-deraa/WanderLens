package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.AdventureProfile
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import kotlinx.coroutines.flow.Flow

/**
 * Repository interface for Quest and Adventure Profile management (P8.0).
 *
 * State machine rules:
 * - Valid transitions: AVAILABLE -> ACTIVE -> COMPLETED / ABANDONED.
 * - Maximum 5 active quests concurrently.
 * - XP awarded exactly once when all objectives of a quest are completed.
 * - GPS Check-in requires distance <= 100m, accuracy <= 50m, fix age <= 60s.
 */
interface QuestRepository {
    /** Reactive adventure profile and statistics. */
    fun getProfile(): Flow<AdventureProfile>

    /** Reactive list of all known quests (available, active, completed, abandoned). */
    fun getQuests(): Flow<List<Quest>>

    /** Add newly generated quests without overwriting active or completed ones. */
    suspend fun addQuests(quests: List<Quest>)

    /** Accept an AVAILABLE quest. Rejects if 5 active quests ceiling reached. */
    suspend fun acceptQuest(questId: String): Result<Quest>

    /** Abandon an ACTIVE quest. Earns no XP. */
    suspend fun abandonQuest(questId: String): Result<Quest>

    /** Complete a GPS check-in objective using explicit foreground location fix. */
    suspend fun completeGpsObjective(
        questId: String,
        objectiveId: String,
        userLocation: UserLocation,
    ): Result<Quest>

    /** Complete a photo evidence objective following an AI MATCH result. */
    suspend fun completePhotoObjective(
        questId: String,
        objectiveId: String,
        photoUri: String,
        observations: List<String>,
        explanation: String?,
    ): Result<Quest>

    /** Complete a self-reported objective. Explicitly marked as self-reported evidence. */
    suspend fun completeSelfReportedObjective(
        questId: String,
        objectiveId: String,
    ): Result<Quest>
}
