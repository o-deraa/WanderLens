package com.deradoesstuff.wanderlens.feature.planner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import com.deradoesstuff.wanderlens.domain.repository.SavedTripRepository
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Drives the Planner AI assistant.
 *
 * Deliberately free of Android and networking types: the backend is a detail of [AiRepository] and
 * the position is a detail of [locationSource]. Provider selection stays entirely server-side; this
 * class only reports what the backend says it used.
 */
class PlannerViewModel(
    internal val repository: AiRepository,
    /** Returns the current fix only when the user has enabled location sharing. */
    internal val locationSource: suspend () -> GeoPoint? = { null },
    /** Persists the active trip. Null keeps the Planner purely in-memory (tests, previews). */
    internal val tripRepository: SavedTripRepository? = null,
    /** The traveler's preferred transport, used only when the draft has not been touched. */
    internal val profileTransport: () -> TravelMode? = { null },
) : ViewModel() {

    internal val _state = MutableStateFlow(PlannerUiState())
    val state: StateFlow<PlannerUiState> = _state.asStateFlow()

    internal val _explore = MutableStateFlow(SmartExploreUiState())
    val explore: StateFlow<SmartExploreUiState> = _explore.asStateFlow()

    internal val _trip = MutableStateFlow(TripUiState())
    val trip: StateFlow<TripUiState> = _trip.asStateFlow()

    /** Stable id of the trip currently being edited, so a re-save updates instead of duplicating. */
    internal var activeTripId: String = UUID.randomUUID().toString()
    internal var persistedActiveTrip: Boolean = false
    internal val persistMutex: Mutex = Mutex()

    /**
     * Load the last active trip once, on first construction.
     *
     * The stored plan is restored as-is: restoring never triggers an AI call or a routing call,
     * and a route that was recalculated elsewhere does not silently refresh here.
     */
    init {
        // A profile preference is a *default*: it is applied only to an untouched draft, so a
        // transport mode the user picked later is never overridden by it.
        val preferred = profileTransport()
        if (preferred != null && _trip.value.draft.transport == TravelMode.WALK) {
            _trip.update { it.copy(draft = it.draft.withTransport(preferred)) }
            _explore.update { it.copy(draft = it.draft.withTransport(preferred)) }
        }
        tripRepository?.let { repo: SavedTripRepository ->
            viewModelScope.launch {
                val stored = repo.lastActiveTrip()
                if (stored != null && _trip.value.draft.isEmpty) {
                    activeTripId = stored.tripId
                    persistedActiveTrip = true
                    _explore.update { it.copy(draft = stored.draft) }
                    _trip.update { current ->
                        current.copy(
                            draft = stored.draft,
                            itinerary = stored.itinerary,
                            isStale = stored.isStale,
                            localPreview = stored.itinerary?.let { plan ->
                                TripActions.preview(stored.draft, plan)
                            },
                            notice = "Restored \"${stored.title}\".",
                        )
                    }
                }
                repo.observeTrips().drop(1).collect { trips ->
                    if (persistedActiveTrip && trips.none { it.tripId == activeTripId }) {
                        activeTripId = UUID.randomUUID().toString()
                        persistedActiveTrip = false
                        val reset = ItineraryDraft()
                        _explore.update { it.copy(draft = reset, notice = null) }
                        _trip.update { TripUiState(draft = reset) }
                    }
                }
            }
        }
    }

    private var sendJob: Job? = null
    internal var exploreJob: Job? = null
    internal var tripJob: Job? = null
    private var nextMessageId = 0L

    /** Run an intent-based recommendation search. No-op while one is in flight. */
    fun search() {
        if (_explore.value.isSearching) return
        val query = _explore.value.query.trim()
        if (query.isEmpty()) return
        dispatchExplore(query)
    }

    internal fun dispatchExplore(query: String) {
        _explore.update {
            it.copy(isSearching = true, error = null, failedQuery = null, notice = null)
        }
        exploreJob = viewModelScope.launch {
            try {
                // Consent gate: coordinates are attached only when sharing is on.
                val location = if (_state.value.shareLocation) {
                    try {
                        locationSource()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _explore.update {
                            it.copy(notice = "Location unavailable; searching without it.")
                        }
                        null
                    }
                } else {
                    null
                }
                val filters = _explore.value.filters
                when (
                    val result = repository.recommendations(
                        prompt = query,
                        location = location,
                        locationLabel = if (location != null) "Shared location" else null,
                        transport = filters.transport?.apiValue,
                        maxResults = filters.maxResults,
                    )
                ) {
                    is AiResult.Success -> _explore.update {
                        it.copy(
                            isSearching = false,
                            result = result.data,
                            error = null,
                            failedQuery = null,
                        )
                    }
                    is AiResult.Failure -> {
                        val error = result.error
                        if (error is AiError.Cancelled) {
                            _explore.update {
                                it.copy(isSearching = false, notice = "Search cancelled.")
                            }
                        } else {
                            _explore.update {
                                it.copy(isSearching = false, error = error, failedQuery = query)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _explore.update { it.copy(isSearching = false) }
            }
        }
    }

    init {
        refresh()
    }

    /** Probe the backend and load AI/provider status. Safe to call on resume. */
    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(connection = BackendConnection.CHECKING) }
            val backend = repository.resolveBackend()
            if (backend == null) {
                _state.update {
                    it.copy(
                        connection = BackendConnection.OFFLINE,
                        resolvedBackend = null,
                        status = null,
                    )
                }
                return@launch
            }
            when (val result = repository.status()) {
                is AiResult.Success -> _state.update {
                    it.copy(
                        connection = BackendConnection.ONLINE,
                        resolvedBackend = backend,
                        status = result.data,
                        error = null,
                    )
                }
                is AiResult.Failure -> _state.update {
                    it.copy(
                        connection = BackendConnection.ONLINE,
                        resolvedBackend = backend,
                        status = null,
                        error = result.error,
                    )
                }
            }
        }
    }

    fun onInputChange(value: String) {
        // Bounded input: the backend rejects prompts longer than 4000 characters.
        _state.update { it.copy(input = value.take(MAX_PROMPT_CHARS)) }
    }

    fun onShareLocationChange(enabled: Boolean) {
        _state.update { it.copy(shareLocation = enabled, notice = null) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null, failedPrompt = null, notice = null) }
    }

    fun newConversation() {
        sendJob?.cancel()
        sendJob = null
        _state.update {
            it.copy(
                messages = emptyList(),
                input = "",
                isSending = false,
                error = null,
                failedPrompt = null,
                notice = null,
            )
        }
    }

    /** Send the current input. No-op while a request is in flight or the input is blank. */
    fun send() {
        val current = _state.value
        if (current.isSending) return
        val prompt = current.input.trim()
        if (prompt.isEmpty()) return
        _state.update { it.copy(input = "") }
        dispatch(prompt)
    }

    /** Resend the last failed prompt. */
    fun retry() {
        val prompt = _state.value.failedPrompt ?: return
        _state.update { it.copy(error = null, failedPrompt = null) }
        dispatch(prompt)
    }

    /** Cancel the in-flight request. The user's message is kept so it can be retried. */
    fun cancel() {
        sendJob?.cancel()
        sendJob = null
        _state.update {
            it.copy(isSending = false, notice = "Request cancelled.")
        }
    }

    private fun dispatch(prompt: String) {
        // History is everything already in the conversation; the prompt is sent separately.
        val history = _state.value.messages
        val knownPlaces = history
            .lastOrNull { it.role == AiRole.ASSISTANT && it.places.isNotEmpty() }
            ?.places
            .orEmpty()

        _state.update {
            it.copy(
                messages = it.messages + AiMessage(
                    id = nextMessageId++,
                    role = AiRole.USER,
                    text = prompt,
                ),
                isSending = true,
                error = null,
                failedPrompt = null,
                notice = null,
            )
        }

        sendJob = viewModelScope.launch {
            try {
                val location = if (_state.value.shareLocation) resolveLocation() else null
                when (
                    val result = repository.groundedChat(
                        prompt = prompt,
                        history = history,
                        location = location,
                        locationLabel = if (location != null) "Shared location" else null,
                        knownPlaces = knownPlaces,
                    )
                ) {
                    is AiResult.Success -> onAnswer(result.data)
                    is AiResult.Failure -> onFailure(result.error, prompt)
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    private fun onAnswer(answer: GroundedAnswer) {
        _state.update {
            it.copy(
                messages = (it.messages + answer.toMessage(nextMessageId++)).takeLast(MAX_UI_MESSAGES),
                isSending = false,
                error = null,
                failedPrompt = null,
                connection = BackendConnection.ONLINE,
            )
        }
    }

    private fun onFailure(error: AiError, prompt: String) {
        if (error is AiError.Cancelled) {
            _state.update { it.copy(isSending = false, notice = "Request cancelled.") }
            return
        }
        _state.update {
            it.copy(
                isSending = false,
                error = error,
                failedPrompt = prompt,
                connection = if (error is AiError.NetworkUnavailable) {
                    BackendConnection.OFFLINE
                } else {
                    it.connection
                },
                // A quota/unavailable failure also invalidates the cached status.
                status = if (error is AiError.QuotaExhausted || error is AiError.Unavailable) {
                    null
                } else {
                    it.status
                },
            )
        }
    }

    /** Only consulted when the user explicitly enabled sharing; never blocks the request. */
    private suspend fun resolveLocation(): GeoPoint? = try {
        locationSource().also { point ->
            if (point == null) {
                _state.update {
                    it.copy(notice = "Location sharing is on, but no fix is available yet.")
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        _state.update { it.copy(notice = "Location unavailable; sending without it.") }
        null
    }
    companion object {
        /** Backend limit for a grounded prompt. */
        const val MAX_PROMPT_CHARS = 2000

        /** Bound the in-memory transcript; only the last 10 turns are sent as context. */
        const val MAX_UI_MESSAGES = 100

        fun factory(
            repository: AiRepository,
            locationSource: suspend () -> GeoPoint? = { null },
            tripRepository: SavedTripRepository? = null,
            profileTransport: () -> TravelMode? = { null },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                PlannerViewModel(
                    repository = repository,
                    locationSource = locationSource,
                    tripRepository = tripRepository,
                    profileTransport = profileTransport,
                )
            }
        }
    }
}

/** Map a backend answer onto a renderable message. */
internal fun GroundedAnswer.toMessage(id: Long): AiMessage = AiMessage(
    id = id,
    role = AiRole.ASSISTANT,
    text = answer,
    places = places,
    route = route,
    sources = sources,
    warnings = warnings,
    limitations = limitations,
    grounding = grounding,
    provider = provider,
    model = model,
    fallbackUsed = fallbackUsed,
)

// ============================================================== Smart Explore

fun PlannerViewModel.setMode(mode: PlannerMode) {
    _explore.update { it.copy(mode = mode, notice = null) }
}

fun PlannerViewModel.onExploreQueryChange(value: String) {
    _explore.update { it.copy(query = value.take(PlannerViewModel.MAX_PROMPT_CHARS)) }
}

fun PlannerViewModel.onTransportFilterChange(mode: TravelMode?) {
    _explore.update { it.copy(filters = it.filters.copy(transport = mode)) }
}

fun PlannerViewModel.onMaxResultsChange(count: Int) {
    _explore.update { it.copy(filters = it.filters.copy(maxResults = count.coerceIn(1, 10))) }
}

fun PlannerViewModel.dismissExploreError() {
    _explore.update { it.copy(error = null, failedQuery = null, notice = null) }
}

fun PlannerViewModel.clearExploreResults() {
    _explore.update {
        it.copy(query = "", result = null, error = null, failedQuery = null, isSearching = false)
    }
}

fun PlannerViewModel.retrySearch() {
    val query = _explore.value.failedQuery ?: return
    _explore.update { it.copy(error = null, failedQuery = null) }
    dispatchExplore(query)
}

fun PlannerViewModel.cancelSearch() {
    exploreJob?.cancel()
    exploreJob = null
    _explore.update { it.copy(isSearching = false, notice = "Search cancelled.") }
}

fun PlannerViewModel.addToTrip(place: PlaceRecommendation) {
    // The draft is the active trip: generation keeps it in step with the plan, so an append
    // here adds to what the user is already looking at rather than starting a second list.
    val draft = _trip.value.draft
    val updated = draft.add(place)
    val notice = if (updated === draft) {
        TripActions.capacityMessage(draft, place.placeId, place.displayTitle)
    } else {
        null
    }
    _explore.update { it.copy(draft = updated, notice = notice) }
    _trip.update {
        it.copy(
            draft = updated,
            isStale = it.hasItinerary && updated !== draft,
            notice = notice,
            localPreview = TripActions.preview(updated, it.itinerary),
        )
    }
    persistActiveTrip()
}

fun PlannerViewModel.removeFromTrip(placeId: String) {
    val updated = _trip.value.draft.remove(placeId)
    _explore.update { it.copy(draft = updated, notice = null) }
    _trip.update {
        it.copy(
            draft = updated,
            isStale = it.hasItinerary,
            notice = null,
            localPreview = TripActions.preview(updated, it.itinerary),
        )
    }
    persistActiveTrip()
}

fun PlannerViewModel.moveInTrip(placeId: String, offset: Int) {
    val updated = _trip.value.draft.move(placeId, offset)
    _explore.update { it.copy(draft = updated, notice = null) }
    _trip.update {
        it.copy(
            draft = updated,
            isStale = it.hasItinerary,
            notice = null,
            localPreview = TripActions.preview(updated, it.itinerary),
        )
    }
    persistActiveTrip()
}

/**
 * Clear the stops and the plan, keeping the travel settings.
 *
 * The plan is dropped with the stops on purpose: the draft and the plan are one collection,
 * so keeping a nine-stop timeline after clearing the stops would recreate the exact
 * inconsistency this release fixes. The caller confirms before this runs.
 */
fun PlannerViewModel.clearTrip() {
    val cleared = _trip.value.draft.clear()
    _explore.update { it.copy(draft = cleared, notice = "Trip cleared.") }
    _trip.update {
        it.copy(
            draft = cleared,
            itinerary = null,
            isStale = false,
            error = null,
            notice = "Trip cleared.",
            retry = null,
            localPreview = null,
        )
    }
    persistActiveTrip()
}

/**
 * Start over: stops, plan, start point, departure time and time budget.
 *
 * Separate from [clearTrip] because it also drops the settings, which is what "new trip"
 * means. The caller confirms before this runs.
 */
fun PlannerViewModel.newTrip() {
    activeTripId = UUID.randomUUID().toString()
    persistedActiveTrip = false
    val reset = ItineraryDraft()
    _explore.update { it.copy(draft = reset, notice = "New trip started.") }
    _trip.update {
        TripUiState(draft = reset, notice = "New trip started.")
    }
}

// ================================================================= Trip surface

fun PlannerViewModel.onTripPromptChange(value: String) {
    _trip.update { it.copy(prompt = value.take(PlannerViewModel.MAX_PROMPT_CHARS)) }
}

/** Schedule-only: a stated time budget never changes geography. */
fun PlannerViewModel.setAvailableMinutes(minutes: Int?) {
    val updated = _trip.value.draft.withAvailableMinutes(minutes)
    _explore.update { it.copy(draft = updated) }
    _trip.update {
        it.copy(draft = updated, localPreview = TripActions.preview(updated, it.itinerary))
    }
    persistActiveTrip()
}

fun PlannerViewModel.setOrigin(point: GeoPoint?, label: String? = null) {
    val draft = _trip.value.draft
    val capacityBlocked = point != null && draft.origin == null &&
        draft.places.size >= ItineraryDraft.MAX_WAYPOINTS
    val updated = when {
        point == null -> draft.clearOrigin()
        capacityBlocked -> draft
        else -> draft.withOrigin(point, label)
    }
    val notice = if (capacityBlocked) {
        "Trip already has ${ItineraryDraft.MAX_WAYPOINTS} waypoints. Remove a stop before setting a start point."
    } else {
        null
    }
    _explore.update { it.copy(draft = updated, notice = notice ?: it.notice) }
    // Origin changes geography, so the route is stale.
    _trip.update {
        it.copy(
            draft = updated,
            isStale = it.hasItinerary && !capacityBlocked,
            notice = notice ?: it.notice,
            localPreview = TripActions.preview(updated, it.itinerary),
        )
    }
    if (!capacityBlocked) {
        persistActiveTrip()
    }
}

fun PlannerViewModel.setTripTransport(mode: TravelMode) {
    val draft = _trip.value.draft
    val updated = draft.withTransport(mode)
    _explore.update { it.copy(draft = updated) }
    _trip.update {
        it.copy(
            draft = updated,
            // A different mode means different leg durations, so the route is stale.
            isStale = it.hasItinerary && mode != draft.transport,
        )
    }
    persistActiveTrip()
}

/** Schedule-only: recomputes locally, never invalidates the route. */
fun PlannerViewModel.setVisitMinutes(placeId: String, minutes: Int) {
    val updated = _trip.value.draft.withVisitMinutes(placeId, minutes)
    _explore.update { it.copy(draft = updated) }
    _trip.update {
        it.copy(
            draft = updated,
            // Not stale: visit length does not change geometry or leg durations.
            localPreview = TripActions.preview(updated, it.itinerary),
        )
    }
    persistActiveTrip()
}

/** Schedule-only: recomputes locally, never invalidates the route. */
fun PlannerViewModel.setDepartureTime(value: String?) {
    val updated = _trip.value.draft.withDepartureTime(value)
    _explore.update { it.copy(draft = updated) }
    _trip.update {
        it.copy(draft = updated, localPreview = TripActions.preview(updated, it.itinerary))
    }
    persistActiveTrip()
}

/**
 * Use the device fix as the trip origin.
 *
 * An explicit tap is the consent: the coordinate is stored only because the user asked for
 * it, and it is never collected in the background.
 */
fun PlannerViewModel.useMyLocationAsTripOrigin() {
    viewModelScope.launch {
        val fix = try {
            locationSource()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (fix == null) {
            _trip.update { it.copy(notice = "No location fix is available yet.") }
            return@launch
        }
        setOrigin(fix, "Your location")
    }
}

fun PlannerViewModel.dismissTripNotice() {
    _trip.update { it.copy(error = null, notice = null) }
}

fun PlannerViewModel.cancelTripGeneration() {
    tripJob?.cancel()
    tripJob = null
    _trip.update {
        it.copy(isGenerating = false, isRecalculating = false, notice = "Generation cancelled.")
    }
}

/**
 * Generate, then regenerate: one code path, because a second call that behaved the same
 * would be a second set of guarantees to keep in sync. The stops the user chose are never
 * replaced, and the previous itinerary stays on screen until a new one succeeds.
 */
fun PlannerViewModel.generateTrip() {
    startTripRequest(_trip.value.prompt, recalculateOnly = false)
}

/** Refresh the route and schedule only. Spends no provider request and keeps the order. */
fun PlannerViewModel.recalculateTripRoute() {
    startTripRequest(_trip.value.prompt, recalculateOnly = true)
}

/** Repeat exactly the request that failed. */
fun PlannerViewModel.retryTrip() {
    val retry = _trip.value.retry ?: return
    startTripRequest(retry.prompt, retry.recalculateOnly)
}

/**
 * One request path for generation, regeneration and route refresh.
 *
 * The previous itinerary is never cleared here: it is replaced only after a response
 * arrives, so a failure cannot destroy a valid plan.
 */
private fun PlannerViewModel.startTripRequest(prompt: String, recalculateOnly: Boolean) {
    val current = _trip.value
    if (current.busy) return
    if (recalculateOnly && !current.hasItinerary) {
        _trip.update { it.copy(notice = "Generate an itinerary before recalculating its route.") }
        return
    }
    if (!recalculateOnly && current.draft.isEmpty && prompt.isBlank()) {
        _trip.update {
            it.copy(notice = "Describe your trip or add at least one destination first.")
        }
        return
    }
    if (current.draft.waypointCount > ItineraryDraft.MAX_WAYPOINTS) {
        _trip.update {
            it.copy(
                notice = "A route can have at most ${ItineraryDraft.MAX_WAYPOINTS} waypoints " +
                    "including the start point. Remove a stop or clear the start point.",
            )
        }
        return
    }

    // A half-typed departure time would make the whole request invalid, so an unparseable
    // value is dropped and disclosed instead of being sent.
    val departure = current.draft.departureTime
        ?.takeIf { TripActions.parseClock(it) != null }
    val notice = if (departure == null && current.draft.departureTime != null) {
        "Departure time must be HH:MM, so it was not sent. Durations are still calculated."
    } else {
        null
    }

    _trip.update {
        it.copy(
            isGenerating = !recalculateOnly,
            isRecalculating = recalculateOnly,
            error = null,
            notice = notice,
            retry = null,
        )
    }
    tripJob = viewModelScope.launch {
        try {
            // A stored origin exists only because the user set it ("Start here"), which is
            // explicit consent. A fresh fix is used only when sharing is enabled.
            val draft = _trip.value.draft
            val origin = draft.origin ?: if (
                _state.value.shareLocation && draft.places.size < ItineraryDraft.MAX_WAYPOINTS
            ) {
                try {
                    locationSource()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            val result = repository.itinerary(
                prompt = TripActions.promptFor(prompt),
                origin = origin,
                originLabel = draft.originLabel,
                destinations = TripActions.destinationsFor(draft, _trip.value.itinerary),
                departureTime = departure,
                availableMinutes = draft.availableMinutes,
                transport = draft.transport,
                // Never replace what the user chose.
                allowReplacement = false,
                recalculateOnly = recalculateOnly,
            )
            when (result) {
                is AiResult.Success -> {
                    // The plan becomes the active trip. Without this the counter stayed at 0
                    // while a nine-stop plan was on screen, and a later recalculation sent
                    // only the stops the user had added by hand.
                    val synced = TripActions.draftFrom(result.data, draft)
                    _explore.update { it.copy(draft = synced) }
                    _trip.update {
                        it.copy(
                            draft = synced,
                            isGenerating = false,
                            isRecalculating = false,
                            itinerary = result.data,
                            isStale = false,
                            error = null,
                            retry = null,
                            notice = if (result.data.isEmpty) {
                                "No itinerary could be built from those stops, so nothing was " +
                                    "invented. Try a different request."
                            } else {
                                null
                            },
                            localPreview = TripActions.preview(synced, result.data),
                        )
                    }
                    // The generated plan is the active trip, so it is persisted with it.
                    persistActiveTrip()
                }

                is AiResult.Failure -> {
                    val error = result.error
                    if (error is AiError.Cancelled) {
                        _trip.update {
                            it.copy(
                                isGenerating = false,
                                isRecalculating = false,
                                notice = "Generation cancelled.",
                            )
                        }
                    } else {
                        // Keep the previous itinerary: only the error is new.
                        _trip.update {
                            it.copy(
                                isGenerating = false,
                                isRecalculating = false,
                                error = error,
                                retry = TripRetry(prompt, recalculateOnly),
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            _trip.update { it.copy(isGenerating = false, isRecalculating = false) }
        }
    }
}

/**
 * Persist the active trip exactly as it stands.
 *
 * Autosave runs on every change, so the app's own draft is what survives a restart. The stored
 * route is a snapshot: it is written here, never regenerated.
 */
internal fun PlannerViewModel.persistActiveTrip(title: String? = null) {
    val repo = tripRepository ?: return
    val state = _trip.value
    val tripId = activeTripId
    viewModelScope.launch {
        persistMutex.withLock {
            if (state.draft.isEmpty) {
                if (persistedActiveTrip && tripId == activeTripId) {
                    repo.delete(tripId)
                    persistedActiveTrip = false
                }
                return@withLock
            }
            val previous = repo.trip(tripId)
            repo.save(
                SavedTrip(
                    tripId = tripId,
                    title = title ?: previous?.title ?: state.itinerary?.title
                        ?: state.prompt.take(60).ifBlank { "My trip" },
                    summary = state.itinerary?.summary.orEmpty(),
                    draft = state.draft,
                    itinerary = state.itinerary,
                    isStale = state.isStale,
                    createdAtMillis = previous?.createdAtMillis ?: System.currentTimeMillis(),
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
            if (tripId == activeTripId) {
                persistedActiveTrip = true
            }
        }
    }
}

/** Explicit "Save trip" action: the same write, with the user's own title. */
internal fun PlannerViewModel.saveTrip(title: String) {
    persistActiveTrip(title)
    _trip.update { it.copy(notice = "Trip saved.") }
}

/**
 * Replace the active trip with a saved one.
 *
 * Nothing is fetched: the stored plan and its snapshot are restored as they were, so reopening
 * a trip costs no AI or routing request.
 */
internal fun PlannerViewModel.resumeTrip(saved: SavedTrip) {
    activeTripId = saved.tripId
    persistedActiveTrip = true
    _explore.update { it.copy(draft = saved.draft) }
    _trip.update { current ->
        current.copy(
            draft = saved.draft,
            itinerary = saved.itinerary,
            isStale = saved.isStale,
            error = null,
            retry = null,
            localPreview = saved.itinerary?.let { plan ->
                TripActions.preview(saved.draft, plan)
            },
            notice = "Restored \"${saved.title}\".",
        )
    }
}

