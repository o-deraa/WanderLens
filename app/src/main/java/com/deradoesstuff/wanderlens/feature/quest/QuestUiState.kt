package com.deradoesstuff.wanderlens.feature.quest

import com.deradoesstuff.wanderlens.domain.model.AdventureProfile
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestStatus

/** Which slice of the quest list the dashboard is showing. */
enum class QuestTab(val label: String) {
    AVAILABLE("Available"),
    ACTIVE("Active"),
    COMPLETED("Completed"),
    ACHIEVEMENTS("Achievements"),
}

/**
 * Adventure dashboard state (P8.6).
 *
 * Selection is UI state, so it lives here rather than in the repository: the repository only
 * owns quests and progression.
 */
data class QuestUiState(
    val profile: AdventureProfile = AdventureProfile(),
    val quests: List<Quest> = emptyList(),
    val tab: QuestTab = QuestTab.AVAILABLE,
    val categoryFilter: QuestCategory? = null,
    val difficultyFilter: QuestDifficulty? = null,
    val interests: List<QuestCategory> = emptyList(),
    val difficulty: QuestDifficulty = QuestDifficulty.NORMAL,
    /** Off by default: nothing is generated with coordinates until the user opts in. */
    val shareLocation: Boolean = false,
    /** Assumptions, warnings and limitations that came with the last generation. */
    val disclosures: List<String> = emptyList(),
    val isGenerating: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    /** Feedback after a completion, cleared on the next action. */
    val rewardMessage: String? = null,
    /** The quest that just finished, for the full-screen reward moment (Figma frame 10). */
    val completedQuest: Quest? = null,
    /** Last GPS check-in failure, shown next to the objective. */
    val checkInMessage: String? = null,
    val isSubmittingPhoto: Boolean = false,
) {
    private fun filtered(status: QuestStatus): List<Quest> = quests.filter { quest ->
        quest.status == status &&
            (categoryFilter == null || quest.category == categoryFilter) &&
            (difficultyFilter == null || quest.difficulty == difficultyFilter)
    }

    val available: List<Quest> get() = filtered(QuestStatus.AVAILABLE)
    val active: List<Quest> get() = filtered(QuestStatus.ACTIVE)
    val completed: List<Quest> get() = filtered(QuestStatus.COMPLETED)

    val visibleQuests: List<Quest>
        get() = when (tab) {
            QuestTab.AVAILABLE -> available
            QuestTab.ACTIVE -> active
            QuestTab.COMPLETED -> completed
            QuestTab.ACHIEVEMENTS -> emptyList()
        }

    val activeCount: Int get() = quests.count { it.status == QuestStatus.ACTIVE }

    val canAccept: Boolean get() = activeCount < MAX_ACTIVE_QUESTS

    /** True while a blocking, non-cancellable-ish action runs. */
    val isBusy: Boolean get() = isGenerating || isSubmittingPhoto

    /** Honest empty state per tab; never a fabricated placeholder. */
    val emptyMessage: String?
        get() = when {
            isGenerating -> null
            tab == QuestTab.ACHIEVEMENTS -> if (profile.unlockedAchievements.none { it.isUnlocked }) {
                "No achievements yet. Complete a quest to unlock your first."
            } else {
                null
            }
            visibleQuests.isNotEmpty() -> null
            categoryFilter != null || difficultyFilter != null ->
                "No ${tab.label.lowercase()} quests match these filters."
            tab == QuestTab.AVAILABLE -> "No quests available. Tap Discover New Quests."
            tab == QuestTab.ACTIVE -> "No active quests. Accept one from Available."
            else -> "No completed quests yet."
        }

    companion object {
        const val MAX_ACTIVE_QUESTS = 5
    }
}
