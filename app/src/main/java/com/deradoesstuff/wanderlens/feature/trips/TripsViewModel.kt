package com.deradoesstuff.wanderlens.feature.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.DiscoveryKind
import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import com.deradoesstuff.wanderlens.domain.repository.DiscoveryRepository
import com.deradoesstuff.wanderlens.domain.repository.JournalRepository
import com.deradoesstuff.wanderlens.domain.repository.LocalDataReset
import com.deradoesstuff.wanderlens.domain.repository.QuestRepository
import com.deradoesstuff.wanderlens.domain.repository.SavedPlaceRepository
import com.deradoesstuff.wanderlens.domain.repository.SavedTripRepository
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which collection the dashboard is showing. */
enum class CollectionTab(val label: String) {
    ALL("All"),
    TRIPS("Trips"),
    PLACES("Places"),
    DISCOVERIES("Discoveries"),
    JOURNAL("Journal"),
    ADVENTURE("Adventure"),
    ;
}

/**
 * One row of the unified "All" feed (P9.9).
 *
 * It only points at an existing record; nothing is copied into a second table. [timestamp] is
 * the record's own most recent relevant time, which is what the feed sorts by.
 */
data class CollectionItem(
    val id: String,
    val kind: CollectionItemKind,
    val title: String,
    val subtitle: String,
    val timestamp: Long,
    /** The record this row opens, so the caller can route to the existing detail screen. */
    val trip: SavedTrip? = null,
    val place: SavedPlace? = null,
    val discovery: SavedDiscovery? = null,
    val journal: JournalEntry? = null,
    val quest: Quest? = null,
)

enum class CollectionItemKind(val label: String) {
    TRIP("Trip"),
    PLACE("Place"),
    DISCOVERY("Discovery"),
    GUIDE("Guide"),
    JOURNAL("Journal"),
    QUEST("Adventure"),
    ;
}

data class TripsUiState(
    val tab: CollectionTab = CollectionTab.ALL,
    val query: String = "",
    val trips: List<SavedTrip> = emptyList(),
    val places: List<SavedPlace> = emptyList(),
    val discoveries: List<SavedDiscovery> = emptyList(),
    val journal: List<JournalEntry> = emptyList(),
    val quests: List<Quest> = emptyList(),
    val error: String? = null,
    /** Set while a destructive action waits for confirmation. */
    val pendingDelete: PendingDelete? = null,
    val isClearing: Boolean = false,
    /** True while an AI summary is being written. */
    val isSummarising: Boolean = false,
    /** Set while the consent dialog is open for a specific entry. */
    val summariseTarget: JournalEntry? = null,
) {
    val isEmpty: Boolean
        get() = when (tab) {
            CollectionTab.ALL -> feed.isEmpty()
            CollectionTab.TRIPS -> trips.isEmpty()
            CollectionTab.PLACES -> places.isEmpty()
            CollectionTab.DISCOVERIES -> discoveries.isEmpty()
            CollectionTab.JOURNAL -> journal.isEmpty()
            CollectionTab.ADVENTURE -> quests.isEmpty()
        }

    /**
     * The unified feed: every record the repositories hold, newest first.
     *
     * Built from the already-observed lists, so it needs no extra query, no extra table and no
     * second copy of the data. A record appears exactly once because each source contributes one
     * row per record.
     */
    val feed: List<CollectionItem>
        get() {
            val rows = buildList {
                trips.forEach { trip ->
                    add(
                        CollectionItem(
                            id = "trip:${trip.tripId}",
                            kind = CollectionItemKind.TRIP,
                            title = trip.title.ifBlank { "Untitled trip" },
                            subtitle = "${trip.stopCount} stops",
                            timestamp = trip.updatedAtMillis,
                            trip = trip,
                        ),
                    )
                }
                places.forEach { place ->
                    add(
                        CollectionItem(
                            id = "place:${place.placeId}",
                            kind = CollectionItemKind.PLACE,
                            title = place.displayTitle,
                            subtitle = place.address,
                            timestamp = place.savedAtMillis,
                            place = place,
                        ),
                    )
                }
                discoveries.forEach { discovery ->
                    add(
                        CollectionItem(
                            id = "discovery:${discovery.discoveryId}",
                            kind = if (discovery.kind == DiscoveryKind.GUIDE) {
                                CollectionItemKind.GUIDE
                            } else {
                                CollectionItemKind.DISCOVERY
                            },
                            title = discovery.title.ifBlank { discovery.kind.label },
                            subtitle = discovery.provenance.label,
                            timestamp = discovery.createdAtMillis,
                            discovery = discovery,
                        ),
                    )
                }
                journal.forEach { entry ->
                    add(
                        CollectionItem(
                            id = "journal:${entry.entryId}",
                            kind = CollectionItemKind.JOURNAL,
                            title = entry.title.ifBlank { "Untitled entry" },
                            subtitle = entry.body.take(60),
                            timestamp = entry.updatedAtMillis,
                            journal = entry,
                        ),
                    )
                }
                quests.forEach { quest ->
                    add(
                        CollectionItem(
                            id = "quest:${quest.id}",
                            kind = CollectionItemKind.QUEST,
                            title = quest.title,
                            subtitle = "${quest.status.name.lowercase()} · ${quest.xpReward} XP",
                            timestamp = 0L,
                            quest = quest,
                        ),
                    )
                }
            }
            val searched = if (query.isBlank()) {
                rows
            } else {
                rows.filter {
                    it.title.contains(query, ignoreCase = true) ||
                        it.subtitle.contains(query, ignoreCase = true)
                }
            }
            // Newest first; the id breaks ties so the order is stable between emissions.
            return searched.sortedWith(
                compareByDescending<CollectionItem> { it.timestamp }.thenBy { it.id },
            )
        }

    /** Honest empty text per tab; never a placeholder row. */
    val emptyMessage: String
        get() = when {
            query.isNotBlank() -> "Nothing matches \"$query\"."
            tab == CollectionTab.ALL -> "Nothing saved yet. Save a place, plan a trip or write a journal entry."
            tab == CollectionTab.TRIPS -> "No saved trips yet. Plan one, then save it from Trip."
            tab == CollectionTab.PLACES -> "No saved places yet. Save one from Explore."
            tab == CollectionTab.DISCOVERIES -> "No saved discoveries yet. Save one from Lens or Guide."
            tab == CollectionTab.JOURNAL -> "No journal entries yet. Write your first one."
            else -> "No adventure history yet. Complete a quest."
        }
}

/** A deletion the user has to confirm before it happens. */
sealed interface PendingDelete {
    data class Trip(val tripId: String, val title: String) : PendingDelete
    data class Place(val placeId: String, val title: String) : PendingDelete
    data class Discovery(val discoveryId: String, val title: String) : PendingDelete
    data class Journal(val entryId: String, val title: String) : PendingDelete
    data object Everything : PendingDelete
}

/**
 * Travel Collection dashboard (P9.6).
 *
 * Reads are the repositories' own flows, so a save made in Explore appears here without the
 * dashboard having to poll. Search re-subscribes the relevant repository, which keeps one
 * query implementation instead of two.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TripsViewModel(
    private val places: SavedPlaceRepository,
    private val trips: SavedTripRepository,
    private val discoveries: DiscoveryRepository,
    private val journal: JournalRepository,
    private val quests: QuestRepository,
    private val reset: LocalDataReset,
    /** Null in tests that do not exercise summarisation. */
    private val summarizer: AiRepository? = null,
    /** Reads the profile's preferred language, so a summary matches the rest of the app. */
    private val language: () -> String = { TravelerProfile.DEFAULT_LANGUAGE },
) : ViewModel() {

    private val _state = MutableStateFlow(TripsUiState())
    val state: StateFlow<TripsUiState> = _state.asStateFlow()

    private val query = MutableStateFlow("")

    init {
        viewModelScope.launch {
            trips.observeTrips().collect { rows -> _state.update { it.copy(trips = rows) } }
        }
        viewModelScope.launch {
            quests.getQuests().collect { rows -> _state.update { it.copy(quests = rows) } }
        }
        viewModelScope.launch {
            query.flatMapLatest { q -> places.search(q) }
                .collect { rows -> _state.update { it.copy(places = rows) } }
        }
        viewModelScope.launch {
            query.flatMapLatest { q -> discoveries.search(q) }
                .collect { rows -> _state.update { it.copy(discoveries = rows) } }
        }
        viewModelScope.launch {
            query.flatMapLatest { q -> journal.search(q) }
                .collect { rows -> _state.update { it.copy(journal = rows) } }
        }
    }

    fun selectTab(tab: CollectionTab) = _state.update { it.copy(tab = tab) }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value) }
        query.value = value.trim()
    }

    // -------------------------------------------------------------- confirmation
    fun requestDelete(target: PendingDelete) = _state.update { it.copy(pendingDelete = target) }

    fun cancelDelete() = _state.update { it.copy(pendingDelete = null) }

    /** Only called after the user confirmed. */
    fun confirmDelete() {
        val target = _state.value.pendingDelete ?: return
        _state.update { it.copy(pendingDelete = null) }
        viewModelScope.launch {
            when (target) {
                is PendingDelete.Trip -> trips.delete(target.tripId)
                is PendingDelete.Place -> places.unsave(target.placeId)
                is PendingDelete.Discovery -> discoveries.delete(target.discoveryId)
                is PendingDelete.Journal -> journal.delete(target.entryId)
                is PendingDelete.Everything -> {
                    _state.update { it.copy(isClearing = true) }
                    reset.clearAll()
                    _state.update { it.copy(isClearing = false) }
                }
            }
        }
    }

    // ------------------------------------------------------------------- journal
    /** Create or update one entry. The user's text is the only thing written here. */
    fun saveJournalEntry(
        entryId: String?,
        title: String,
        body: String,
        tripId: String? = null,
    ) {
        val trimmedTitle = title.trim()
        val trimmedBody = body.trim()
        if (trimmedTitle.isEmpty() && trimmedBody.isEmpty()) {
            _state.update { it.copy(error = "An entry needs a title or some text.") }
            return
        }
        viewModelScope.launch {
            val existing = entryId?.let { journal.entry(it) }
            journal.save(
                (existing ?: JournalEntry(
                    entryId = UUID.randomUUID().toString(),
                    title = "",
                    body = "",
                )).copy(
                    title = trimmedTitle.ifBlank { existing?.title.orEmpty() },
                    body = trimmedBody,
                    tripId = tripId ?: existing?.tripId,
                ),
            )
            _state.update { it.copy(error = null) }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    // --------------------------------------------------------------- summarisation
    /** Open the consent dialog. Nothing is sent to a provider until the user confirms. */
    fun requestSummary(entry: JournalEntry) = _state.update {
        it.copy(summariseTarget = entry, error = null)
    }

    fun cancelSummary() = _state.update { it.copy(summariseTarget = null) }

    /**
     * Summarise the user's own entry, after explicit consent.
     *
     * The result is written to the separate `ai_summary` field: the journal body is never
     * touched, so a bad summary can never damage what the traveler actually wrote.
     */
    fun confirmSummary() {
        val entry = _state.value.summariseTarget ?: return
        val ai = summarizer
        if (ai == null) {
            _state.update {
                it.copy(summariseTarget = null, error = "Summarising is unavailable right now.")
            }
            return
        }
        _state.update { it.copy(summariseTarget = null, isSummarising = true) }
        viewModelScope.launch {
            when (val result = ai.summariseJournal(entry.title, entry.body, language())) {
                is AiResult.Success -> {
                    journal.setAiSummary(entry.entryId, result.data.summary)
                    _state.update { it.copy(isSummarising = false) }
                }
                is AiResult.Failure -> _state.update {
                    it.copy(
                        isSummarising = false,
                        error = "The summary could not be generated. Your entry was not changed.",
                    )
                }
            }
        }
    }

    companion object {
        fun factory(
            places: SavedPlaceRepository,
            trips: SavedTripRepository,
            discoveries: DiscoveryRepository,
            journal: JournalRepository,
            quests: QuestRepository,
            reset: LocalDataReset,
            summarizer: AiRepository? = null,
            language: () -> String = { TravelerProfile.DEFAULT_LANGUAGE },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                TripsViewModel(
                    places,
                    trips,
                    discoveries,
                    journal,
                    quests,
                    reset,
                    summarizer,
                    language,
                )
            }
        }
    }
}
