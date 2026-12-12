package com.deradoesstuff.wanderlens.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deradoesstuff.wanderlens.domain.model.AdventureProfile
import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import com.deradoesstuff.wanderlens.domain.model.TravelerStats
import com.deradoesstuff.wanderlens.domain.repository.DiscoveryRepository
import com.deradoesstuff.wanderlens.domain.repository.JournalRepository
import com.deradoesstuff.wanderlens.domain.repository.LocalDataReset
import com.deradoesstuff.wanderlens.domain.repository.QuestRepository
import com.deradoesstuff.wanderlens.domain.repository.SavedPlaceRepository
import com.deradoesstuff.wanderlens.domain.repository.SavedTripRepository
import com.deradoesstuff.wanderlens.domain.repository.TravelerProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TravelerProfileUiState(
    val profile: TravelerProfile = TravelerProfile(),
    val stats: TravelerStats = TravelerStats(),
    /** The unsaved draft the user is editing. */
    val draft: TravelerProfile = TravelerProfile(),
    val isEditing: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    /** Set while a destructive action waits for confirmation. */
    val confirming: Confirmation? = null,
) {
    val isDirty: Boolean get() = draft != profile

    sealed interface Confirmation {
        data object ResetProfile : Confirmation
        data object ClearCollection : Confirmation
    }
}

/**
 * Traveler profile (P9.9).
 *
 * Statistics are derived from the persisted records through the repositories' own flows, so
 * they cannot be fabricated and they empty themselves when data is cleared. The profile itself
 * is DataStore-backed; the collection is Room-backed; the two are separate on purpose.
 */
class TravelerProfileViewModel(
    private val profiles: TravelerProfileRepository,
    places: SavedPlaceRepository,
    trips: SavedTripRepository,
    discoveries: DiscoveryRepository,
    journal: JournalRepository,
    quests: QuestRepository,
    private val reset: LocalDataReset,
    private val onProfileReset: () -> Unit = {},
) : ViewModel() {

    private val _state = MutableStateFlow(TravelerProfileUiState())
    val state: StateFlow<TravelerProfileUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            profiles.observeProfile().collect { profile ->
                _state.update { current ->
                    current.copy(
                        profile = profile,
                        // Never clobber an in-progress edit with a fresh emission.
                        draft = if (current.isEditing) current.draft else profile,
                    )
                }
            }
        }
        viewModelScope.launch {
            // 5-collection combine, then the adventure profile: the typed `combine` overloads
            // stop at five flows, and a heterogeneous vararg combine is not type-safe.
            val collections = combine(
                trips.observeTrips(),
                places.observeSaved(),
                discoveries.observeAll(),
                journal.observeAll(),
                quests.getQuests(),
            ) { tripRows, placeRows, discoveryRows, journalRows, questRows ->
                listOf(
                    tripRows.size,
                    placeRows.size,
                    discoveryRows.size,
                    journalRows.size,
                    questRows.count { it.status == QuestStatus.ACTIVE },
                    questRows.count { it.status == QuestStatus.COMPLETED },
                )
            }
            combine(collections, quests.getProfile()) { counts, adventure ->
                TravelerStats(
                    savedTrips = counts[0],
                    savedPlaces = counts[1],
                    discoveries = counts[2],
                    journalEntries = counts[3],
                    activeQuests = counts[4],
                    completedQuests = counts[5],
                    totalXp = adventure.totalXp,
                    level = adventure.level,
                    unlockedAchievements = adventure.unlockedAchievements.count { it.isUnlocked },
                )
            }.collect { stats -> _state.update { it.copy(stats = stats) } }
        }
    }

    // ---------------------------------------------------------------- editing
    fun startEditing() = _state.update { it.copy(isEditing = true, draft = it.profile, error = null) }

    fun cancelEditing() =
        _state.update { it.copy(isEditing = false, draft = it.profile, error = null) }

    fun setDisplayName(value: String) = _state.update {
        it.copy(draft = it.draft.copy(displayName = value.take(TravelerProfile.MAX_NAME_CHARS)))
    }

    fun setBio(value: String) = _state.update {
        it.copy(draft = it.draft.copy(bio = value.take(TravelerProfile.MAX_BIO_CHARS)))
    }

    fun setLanguage(value: String) = _state.update {
        it.copy(draft = it.draft.copy(language = value))
    }

    fun setTransport(mode: TravelMode) = _state.update {
        it.copy(draft = it.draft.copy(transport = mode))
    }

    fun toggleInterest(category: QuestCategory) = _state.update { current ->
        val next = if (category in current.draft.interests) {
            current.draft.interests - category
        } else {
            (current.draft.interests + category).take(TravelerProfile.MAX_INTERESTS)
        }
        current.copy(draft = current.draft.copy(interests = next))
    }

    /**
     * Persist the avatar immediately: the photo is picked outside the edit form, so a value left
     * in the draft would be discarded by the next profile emission (and lost on process death).
     */
    fun setAvatar(fileName: String?) {
        _state.update { it.copy(draft = it.draft.copy(avatarFileName = fileName)) }
        val base = _state.value.profile
        viewModelScope.launch {
            profiles.save(base.copy(avatarFileName = fileName))
        }
    }

    fun save() {
        val draft = _state.value.draft
        viewModelScope.launch {
            profiles.save(draft)
            _state.update {
                it.copy(isEditing = false, notice = "Profile saved.", error = null)
            }
        }
    }

    fun dismissFeedback() = _state.update { it.copy(error = null, notice = null) }

    // ------------------------------------------------------------- destructive
    fun requestConfirm(target: TravelerProfileUiState.Confirmation) =
        _state.update { it.copy(confirming = target) }

    fun cancelConfirm() = _state.update { it.copy(confirming = null) }

    fun confirm() {
        val target = _state.value.confirming ?: return
        _state.update { it.copy(confirming = null) }
        viewModelScope.launch {
            when (target) {
                // Profile only: the collection is untouched.
                TravelerProfileUiState.Confirmation.ResetProfile -> {
                    profiles.reset()
                    onProfileReset()
                    _state.update {
                        it.copy(
                            isEditing = false,
                            draft = TravelerProfile(),
                            notice = "Profile reset. Your trips and places were kept.",
                        )
                    }
                }
                // Collection only: the profile and its avatar are untouched.
                TravelerProfileUiState.Confirmation.ClearCollection -> {
                    reset.clearAll()
                    _state.update {
                        it.copy(notice = "Local travel data cleared. Your profile was kept.")
                    }
                }
            }
        }
    }

    companion object {
        fun factory(
            profiles: TravelerProfileRepository,
            places: SavedPlaceRepository,
            trips: SavedTripRepository,
            discoveries: DiscoveryRepository,
            journal: JournalRepository,
            quests: QuestRepository,
            reset: LocalDataReset,
            onProfileReset: () -> Unit = {},
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                TravelerProfileViewModel(
                    profiles,
                    places,
                    trips,
                    discoveries,
                    journal,
                    quests,
                    reset,
                    onProfileReset,
                )
            }
        }
    }
}
