package com.deradoesstuff.wanderlens.domain.model

import java.time.Instant

/**
 * Quest categories for Adventure Mode (P8.0).
 */
enum class QuestCategory(val label: String) {
    EXPLORATION("Exploration"),
    PHOTOGRAPHY("Photography"),
    CULINARY("Culinary"),
    HISTORY("History"),
    CULTURE("Culture"),
    NATURE("Nature"),
    ;

    companion object {
        fun fromString(value: String): QuestCategory {
            val normalized = value.trim().uppercase()
            return entries.firstOrNull { it.name == normalized || it.label.uppercase() == normalized }
                ?: EXPLORATION
        }
    }
}

/**
 * Quest difficulty levels and deterministic XP reward rules (P8.0, P8.4).
 *
 * Easy = 50 XP, Normal = 100 XP, Hard = 150 XP.
 */
enum class QuestDifficulty(val label: String, val xpReward: Int) {
    EASY("Easy", 50),
    NORMAL("Normal", 100),
    HARD("Hard", 150),
    ;

    companion object {
        fun fromString(value: String): QuestDifficulty {
            val normalized = value.trim().uppercase()
            return entries.firstOrNull { it.name == normalized || it.label.uppercase() == normalized }
                ?: NORMAL
        }
    }
}

/**
 * Types of evidence required to complete a quest objective (P8.0).
 */
enum class QuestValidationType(val label: String) {
    GPS_CHECK_IN("GPS Check-In"),
    PHOTO_EVIDENCE("Photo Evidence"),
    SELF_REPORTED("Self-Reported"),
    ;

    companion object {
        fun fromString(value: String): QuestValidationType {
            val normalized = value.trim().uppercase()
            return entries.firstOrNull { it.name == normalized || it.label.uppercase() == normalized }
                ?: GPS_CHECK_IN
        }
    }
}

/**
 * Lifecycle states of a quest (P8.0).
 *
 * Valid transitions: AVAILABLE -> ACTIVE -> COMPLETED / ABANDONED.
 */
enum class QuestStatus {
    AVAILABLE,
    ACTIVE,
    COMPLETED,
    ABANDONED,
}

/**
 * Result of an AI photo validation (P8.3).
 */
enum class PhotoValidationResult {
    MATCH,
    NO_MATCH,
    UNCERTAIN,
    ;

    companion object {
        fun fromString(value: String): PhotoValidationResult {
            val normalized = value.trim().uppercase()
            return entries.firstOrNull { it.name == normalized } ?: UNCERTAIN
        }
    }
}

/**
 * Evidence attached to a completed quest objective (P8.0).
 */
data class QuestEvidence(
    val validationType: QuestValidationType,
    val timestamp: Instant = Instant.now(),
    val distanceMeters: Double? = null,
    val accuracyMeters: Float? = null,
    val photoUri: String? = null,
    val photoObservations: List<String> = emptyList(),
    val explanation: String? = null,
)

/**
 * A single objective within a quest (P8.0).
 */
data class QuestObjective(
    val id: String,
    val description: String,
    val validationType: QuestValidationType,
    val targetPlaceId: String? = null,
    val targetPlaceName: String? = null,
    val targetPoint: GeoPoint? = null,
    val isCompleted: Boolean = false,
    val evidence: QuestEvidence? = null,
)

/**
 * An AI-generated or system travel quest (P8.0).
 */
data class Quest(
    val id: String,
    val title: String,
    val description: String,
    val category: QuestCategory,
    val difficulty: QuestDifficulty,
    val status: QuestStatus = QuestStatus.AVAILABLE,
    val objectives: List<QuestObjective> = emptyList(),
    val estimatedMinutes: Int = 30,
    val providerDestination: Place? = null,
    val assumptions: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
) {
    /** Deterministic XP reward assigned strictly by difficulty (P8.4). */
    val xpReward: Int get() = difficulty.xpReward

    /** True if every objective in this quest has been completed. */
    val isAllObjectivesCompleted: Boolean get() = objectives.isNotEmpty() && objectives.all { it.isCompleted }

    /** Completed objectives count / total count. */
    val completedObjectivesCount: Int get() = objectives.count { it.isCompleted }
}

/**
 * A batch of model-generated quests plus the disclosures that came with it.
 *
 * XP is assigned by the app from [QuestDifficulty], never by the model, so it is
 * deliberately absent from the wire contract.
 */
data class QuestGeneration(
    val quests: List<Quest> = emptyList(),
    val assumptions: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = quests.isEmpty()
}

/** One photo verdict plus what the validator actually saw (P8.3). */
data class PhotoValidation(
    val verdict: PhotoValidationResult = PhotoValidationResult.UNCERTAIN,
    val observations: List<String> = emptyList(),
    val explanation: String? = null,
    val limitations: List<String> = emptyList(),
)

/**
 * Achievement definition and progress (P8.5).
 */
data class Achievement(
    val id: String,
    val title: String,
    val description: String,
    val category: QuestCategory?,
    val requiredCount: Int,
    val isUnlocked: Boolean = false,
    val unlockedAt: Instant? = null,
)

/**
 * User's adventure profile and progression stats (P8.4–P8.5).
 */
data class AdventureProfile(
    val totalXp: Int = 0,
    val questsCompletedCount: Int = 0,
    val unlockedAchievements: List<Achievement> = emptyList(),
) {
    /** Level = 1 + floor(totalXP / 250) (P8.4). */
    val level: Int get() = 1 + (totalXp / 250)

    /** XP progress within the current level (0..249). */
    val xpInCurrentLevel: Int get() = totalXp % 250

    /** Target XP for the current level (always 250). */
    val xpForNextLevel: Int get() = 250

    /** Progress fraction (0.0 .. 1.0) towards the next level. */
    val levelProgressFraction: Float get() = xpInCurrentLevel.toFloat() / 250f
}

/**
 * Pre-defined achievements (P8.5).
 */
object Achievements {
    val FIRST_STEPS = Achievement(
        id = "first_steps",
        title = "First Steps",
        description = "Complete your first quest",
        category = null,
        requiredCount = 1,
    )
    val EXPLORER = Achievement(
        id = "explorer",
        title = "Explorer",
        description = "Complete 5 quests",
        category = null,
        requiredCount = 5,
    )
    val HISTORY_HUNTER = Achievement(
        id = "history_hunter",
        title = "History Hunter",
        description = "Complete 3 history or culture quests",
        category = QuestCategory.HISTORY,
        requiredCount = 3,
    )
    val FOOD_ADVENTURER = Achievement(
        id = "food_adventurer",
        title = "Food Adventurer",
        description = "Complete 3 culinary quests",
        category = QuestCategory.CULINARY,
        requiredCount = 3,
    )
    val SHUTTERBUG = Achievement(
        id = "shutterbug",
        title = "Shutterbug",
        description = "Complete 5 photography quests",
        category = QuestCategory.PHOTOGRAPHY,
        requiredCount = 5,
    )
    val MASTER_WANDERER = Achievement(
        id = "master_wanderer",
        title = "Master Wanderer",
        description = "Complete 20 quests",
        category = null,
        requiredCount = 20,
    )

    val ALL = listOf(
        FIRST_STEPS,
        EXPLORER,
        HISTORY_HUNTER,
        FOOD_ADVENTURER,
        SHUTTERBUG,
        MASTER_WANDERER,
    )
}
