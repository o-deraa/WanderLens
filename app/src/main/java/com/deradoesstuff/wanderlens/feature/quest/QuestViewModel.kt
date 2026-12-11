package com.deradoesstuff.wanderlens.feature.quest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.PhotoValidationResult
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import com.deradoesstuff.wanderlens.domain.repository.QuestRepository
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Adventure Mode state holder (P8.1–P8.6).
 *
 * Invariants:
 *
 * 1. **Nothing is generated automatically.** Quests, check-ins and photo validation all sit
 *    behind an explicit user action; opening a tab never spends a provider request.
 * 2. **Evidence is user-triggered and honest.** A GPS check-in needs a real, fresh, accurate
 *    fix; a photo only passes on an explicit MATCH. Failures are shown, never swallowed.
 * 3. **Rewards are local.** XP comes from [QuestRepository]; the model never assigns it.
 */
class QuestViewModel(
    private val repository: QuestRepository,
    private val aiRepository: AiRepository,
    /** Returns the current fix only when the user enabled sharing. */
    private val locationSource: suspend () -> LocatedFix? = { null },
    /** The active trip's stop names, sent as optional context. Never a coordinate source. */
    private val itineraryStops: () -> List<String> = { emptyList() },
    initialInterests: Collection<QuestCategory> = emptyList(),
    /** The traveler's preferred language. A default only. */
    private val preferredLanguage: () -> String? = { null },
    /** Profile interests, used only to seed an empty selection. */
    private val preferredInterests: () -> List<QuestCategory> = { emptyList() },
) : ViewModel() {

    private val _state = MutableStateFlow(
        QuestUiState(interests = initialInterests.distinct().take(MAX_INTERESTS)),
    )
    val state: StateFlow<QuestUiState> = _state.asStateFlow()

    private var generateJob: Job? = null
    private var photoJob: Job? = null
    private var checkInJob: Job? = null

    init {
        viewModelScope.launch {
            repository.getQuests().collect { quests ->
                _state.update { it.copy(quests = quests) }
            }
        }
        viewModelScope.launch {
            repository.getProfile().collect { profile ->
                _state.update { it.copy(profile = profile) }
            }
        }
    }

    // ------------------------------------------------------------------ selectors
    fun selectTab(tab: QuestTab) = _state.update { it.copy(tab = tab, error = null) }

    fun setCategoryFilter(category: QuestCategory?) =
        _state.update { it.copy(categoryFilter = category) }

    fun setDifficultyFilter(difficulty: QuestDifficulty?) =
        _state.update { it.copy(difficultyFilter = difficulty) }

    fun toggleInterest(category: QuestCategory) = _state.update { state ->
        val next = if (category in state.interests) {
            state.interests - category
        } else {
            (state.interests + category).take(MAX_INTERESTS)
        }
        state.copy(interests = next)
    }

    fun setInterests(categories: Collection<QuestCategory>) = _state.update { state ->
        state.copy(interests = categories.distinct().take(MAX_INTERESTS))
    }

    fun setDifficulty(difficulty: QuestDifficulty) = _state.update { it.copy(difficulty = difficulty) }

    fun setShareLocation(enabled: Boolean) = _state.update { it.copy(shareLocation = enabled) }

    fun dismissFeedback() =
        _state.update { it.copy(error = null, notice = null, rewardMessage = null, checkInMessage = null, completedQuest = null) }

    // --------------------------------------------------------------- generation
    /** Explicit "Discover New Quests". Never called on a location update. */
    fun generateQuests() {
        val current = _state.value
        if (current.isGenerating) return
        generateJob?.cancel()
        _state.update { it.copy(isGenerating = true, error = null, notice = null) }

        generateJob = viewModelScope.launch {
            // Coordinates are read only when the user turned sharing on, and only now.
            val location = if (current.shareLocation) locationSource()?.point else null
            val result = aiRepository.generateQuests(
                // Preferences seed the defaults only when the user has picked nothing.
                interests = current.interests
                    .ifEmpty {
                        preferredInterests().take(MAX_INTERESTS)
                    }
                    .map { it.name.lowercase() },
                difficulty = current.difficulty.name.lowercase(),
                location = location,
                locationLabel = location?.let { "Your location" },
                stops = itineraryStops().take(MAX_ITINERARY_STOPS),
                language = preferredLanguage()
                    ?.takeIf { it.isNotBlank() }
                    ?: "English",
            )
            when (result) {
                is AiResult.Success -> {
                    repository.addQuests(result.data.quests)
                    _state.update {
                        it.copy(
                            isGenerating = false,
                            disclosures = (result.data.assumptions + result.data.warnings +
                                result.data.limitations).distinct().take(MAX_DISCLOSURES),
                            // Accepted quests are preserved: addQuests never overwrites them.
                            notice = if (result.data.quests.isEmpty()) {
                                "No quests were generated. Nothing was invented to fill the gap."
                            } else {
                                "${result.data.quests.size} new quests added."
                            },
                        )
                    }
                }
                is AiResult.Failure -> {
                    if (result.error is AiError.Cancelled) {
                        _state.update { it.copy(isSubmittingPhoto = false) }
                        return@launch
                    }
                    _state.update {
                        it.copy(isGenerating = false, error = result.error.toMessage("Quests"))
                    }
                }
            }
        }
    }

    fun cancelGeneration() {
        generateJob?.cancel()
        _state.update { it.copy(isGenerating = false) }
    }

    // ------------------------------------------------------------------ actions
    fun acceptQuest(questId: String) = viewModelScope.launch {
        repository.acceptQuest(questId)
            .onSuccess { _state.update { it.copy(tab = QuestTab.ACTIVE, notice = "Quest accepted.") } }
            .onFailure { error ->
                _state.update { it.copy(error = error.message ?: "The quest could not be accepted.") }
            }
    }

    fun abandonQuest(questId: String) = viewModelScope.launch {
        repository.abandonQuest(questId)
            .onSuccess { _state.update { it.copy(notice = "Quest abandoned. No XP was awarded.") } }
            .onFailure { error ->
                _state.update { it.copy(error = error.message ?: "The quest could not be abandoned.") }
            }
    }

    /**
     * Report the distance and accuracy of the current fix without claiming a check-in.
     *
     * The repository still owns the pass/fail rules; this only tells the user what the device
     * currently measures, so a refused check-in is never a surprise.
     */
    fun previewCheckIn(questId: String, objectiveId: String) = viewModelScope.launch {
        val fix = locationSource()
        if (fix == null) {
            _state.update { it.copy(checkInMessage = "No location fix. Enable location and try again.") }
            return@launch
        }
        val target = _state.value.quests.find { it.id == questId }
            ?.objectives?.find { it.id == objectiveId }
            ?.targetPoint
        val accuracy = "±${fix.accuracyMeters.toInt()} m"
        _state.update {
            it.copy(
                checkInMessage = if (target == null) {
                    "Accuracy $accuracy. This objective has no GPS target."
                } else {
                    "You are ${fix.point.distanceMetersTo(target).toInt()} m away, accuracy $accuracy."
                },
            )
        }
    }

    /**
     * GPS check-in for one objective. Requires a real fix; the repository decides whether it
     * is close, accurate and fresh enough, and reports the reason when it is not.
     */
    fun checkIn(questId: String, objectiveId: String): Job {
        checkInJob?.takeIf { it.isActive }?.let { return it }
        return viewModelScope.launch {
            val fix = locationSource()
            if (fix == null) {
                _state.update {
                    it.copy(checkInMessage = "No location fix. Enable location and try again.")
                }
                return@launch
            }
            repository.completeGpsObjective(questId, objectiveId, fix.toUserLocation())
                .onSuccess { quest -> announceCompletion(quest, "Checked in.") }
                .onFailure { error ->
                    _state.update {
                        it.copy(checkInMessage = error.message ?: "Check-in failed.")
                    }
                }
        }.also { checkInJob = it }
    }

    /** Submit one photo against one objective. Only MATCH completes it. */
    fun submitPhoto(image: File, questId: String, objectiveId: String, description: String) {
        val current = _state.value
        if (current.isSubmittingPhoto) return
        photoJob?.cancel()
        _state.update { it.copy(isSubmittingPhoto = true, error = null, checkInMessage = null) }

        photoJob = viewModelScope.launch {
            val result = aiRepository.validateQuestPhoto(image, description)
            when (result) {
                is AiResult.Success -> when (result.data.verdict) {
                    PhotoValidationResult.MATCH -> {
                        _state.update { it.copy(isSubmittingPhoto = false) }
                        repository.completePhotoObjective(
                            questId = questId,
                            objectiveId = objectiveId,
                            photoUri = image.name,
                            observations = result.data.observations,
                            explanation = result.data.explanation,
                        ).onSuccess { quest ->
                            // Only a stored verdict ends the image's life; NO_MATCH,
                            // UNCERTAIN and transport failures keep it for a retry.
                            image.delete()
                            announceCompletion(quest, "Photo matched.")
                        }.onFailure { error ->
                            _state.update {
                                it.copy(error = error.message ?: "Could not update the objective.")
                            }
                        }
                    }
                    PhotoValidationResult.NO_MATCH -> _state.update {
                        it.copy(
                            isSubmittingPhoto = false,
                            checkInMessage = result.data.explanation
                                ?: "The photo does not match this objective.",
                        )
                    }
                    // UNCERTAIN permits a retry and awards nothing.
                    PhotoValidationResult.UNCERTAIN -> _state.update {
                        it.copy(
                            isSubmittingPhoto = false,
                            checkInMessage = result.data.explanation
                                ?: "The photo could not be verified. Try again.",
                        )
                    }
                }
                is AiResult.Failure -> {
                    if (result.error is AiError.Cancelled) {
                        _state.update { it.copy(isSubmittingPhoto = false) }
                        return@launch
                    }
                    _state.update {
                        it.copy(
                            isSubmittingPhoto = false,
                            error = result.error.toMessage("Photo validation"),
                        )
                    }
                }
            }
        }
    }

    fun completeSelfReported(questId: String, objectiveId: String) = viewModelScope.launch {
        repository.completeSelfReportedObjective(questId, objectiveId)
            .onSuccess { quest -> announceCompletion(quest, "Objective marked done.") }
            .onFailure { error ->
                _state.update { it.copy(error = error.message ?: "Could not update the objective.") }
            }
    }

    /**
     * Announce the outcome of the quest the repository just returned.
     *
     * The quest is passed in rather than re-read from state: the repository flow may not have
     * emitted yet, so reading state here would report the pre-completion status and no XP.
     */
    private fun announceCompletion(quest: Quest, prefix: String) {
        val finished = quest.status == QuestStatus.COMPLETED
        _state.update {
            it.copy(
                checkInMessage = null,
                notice = if (finished) null else prefix,
                // Level is deliberately not read from state here: the profile flow has not
                // emitted the new total yet, so it would show the pre-reward level.
                rewardMessage = if (finished) "Quest complete! +${quest.xpReward} XP" else null,
                completedQuest = if (finished) quest else null,
            )
        }
    }

    private fun AiError.toMessage(subject: String): String = when (this) {
        is AiError.QuotaExhausted -> "$subject is unavailable: the daily quota is exhausted."
        is AiError.Timeout -> "$subject timed out. Try again."
        is AiError.Unavailable -> "$subject is unavailable right now."
        is AiError.MalformedResponse -> "$subject returned an unexpected response."
        is AiError.Cancelled -> "$subject was cancelled."
        else -> "$subject could not be completed."
    }

    companion object {
        const val MAX_INTERESTS = 3
        const val MAX_ITINERARY_STOPS = 10
        const val MAX_DISCLOSURES = 6

        /** Factory used by the app; keeps construction out of the composable. */
        fun factory(
            repository: QuestRepository,
            aiRepository: AiRepository,
            locationFix: suspend () -> LocatedFix?,
            itineraryStops: () -> List<String> = { emptyList() },
            initialInterests: Collection<QuestCategory> = emptyList(),
            preferredLanguage: () -> String? = { null },
            preferredInterests: () -> List<QuestCategory> = { emptyList() },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                QuestViewModel(
                    repository = repository,
                    aiRepository = aiRepository,
                    locationSource = locationFix,
                    itineraryStops = itineraryStops,
                    initialInterests = initialInterests,
                    preferredLanguage = preferredLanguage,
                    preferredInterests = preferredInterests,
                )
            }
        }
    }
}

/** A fix plus the fields the check-in rules actually need. */
data class LocatedFix(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val timestampMillis: Long,
)

/** Turn a located fix into the domain type the repository validates. */
fun LocatedFix.toUserLocation() =
    com.deradoesstuff.wanderlens.domain.model.UserLocation(
        point = point,
        accuracyMeters = accuracyMeters,
        timestampMillis = timestampMillis,
    )
