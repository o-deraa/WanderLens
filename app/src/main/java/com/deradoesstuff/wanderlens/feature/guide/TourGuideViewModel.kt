package com.deradoesstuff.wanderlens.feature.guide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GuideAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.TourGuide
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Tour Guide state holder (P7.3–P7.7).
 *
 * Three invariants:
 *
 * 1. **A guide belongs to one destination.** Changing the destination clears the guide, the
 *    Q&A transcript and the nearby results, so nothing leaks across places.
 * 2. **Narration never regenerates content.** Playback replays the guide already on screen;
 *    it never touches [repository].
 * 3. **Location is opt-in.** [locationSource] is only called when the user turned sharing on,
 *    and only for a request that actually uses it.
 */
class TourGuideViewModel(
    private val repository: AiRepository,
    /** Returns the current fix only when the user has enabled sharing. */
    private val locationSource: suspend () -> GeoPoint? = { null },
    private val narrator: Narrator? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(TourGuideUiState(destination = PLACEHOLDER))
    val state: StateFlow<TourGuideUiState> = _state.asStateFlow()

    private var guideJob: Job? = null
    private var askJob: Job? = null
    private var nearbyJob: Job? = null

    /** Playback position survives pause, so resume continues the same section. */
    private var playlist: NarrationPlaylist = NarrationPlaylist(emptyList())

    init {
        narrator?.setOnAudioFocusLost {
            _state.update { current ->
                if (current.narrationStatus == NarrationStatus.PLAYING) {
                    current.copy(narrationStatus = NarrationStatus.PAUSED)
                } else {
                    current
                }
            }
        }
    }

    /**
     * Start a new guide session for [destination].
     *
     * Called when the screen opens. Resets everything that belongs to the previous place.
     */
    fun start(
        destination: GuideDestination,
        stops: List<GuideDestination> = emptyList(),
        visitMinutes: Int? = null,
    ) {
        val current = _state.value
        // Retain all generated/searched content (guide, audio, Q&A, nearby) if returning to the same destination.
        if (current.destination.placeId == destination.placeId && destination.placeId.isNotBlank()) {
            _state.update {
                it.copy(
                    itineraryStops = stops,
                    itineraryIndex = stops.indexOfFirst { s -> s.placeId == destination.placeId },
                    visitMinutes = visitMinutes,
                )
            }
            return
        }

        guideJob?.cancel()
        askJob?.cancel()
        nearbyJob?.cancel()
        stopNarration()
        playlist = NarrationPlaylist(emptyList())
        val index = stops.indexOfFirst { it.placeId == destination.placeId }
        _state.value = TourGuideUiState(
            destination = destination,
            itineraryStops = stops,
            itineraryIndex = index,
            visitMinutes = visitMinutes,
            // Retain the selectors so a user's language/depth choice carries over a stop change.
            language = _state.value.language,
            depth = _state.value.depth,
            interests = _state.value.interests,
            locationShared = _state.value.locationShared,
            narrationSpeed = _state.value.narrationSpeed,
        )
    }

    /** Move to the previous itinerary stop and regenerate for it. Never marks anything visited. */
    fun previousStop() {
        val previous = _state.value.previousStop ?: return
        val index = _state.value.itineraryIndex
        start(previous, _state.value.itineraryStops, null)
        _state.update { it.copy(itineraryIndex = index - 1) }
        generate()
    }

    /** Move to the next itinerary stop and regenerate for it. */
    fun nextStop() {
        val next = _state.value.nextStop ?: return
        val index = _state.value.itineraryIndex
        start(next, _state.value.itineraryStops, null)
        _state.update { it.copy(itineraryIndex = index + 1) }
        generate()
    }

    // ----------------------------------------------------------------- selectors
    fun setLanguage(language: String) {
        _state.update { it.copy(language = language.ifBlank { "English" }.take(20)) }
    }

    fun setDepth(depth: GuideDepth) {
        _state.update { it.copy(depth = depth) }
    }

    fun toggleInterest(interest: GuideInterest) {
        _state.update {
            val next = if (interest in it.interests) it.interests - interest else it.interests + interest
            it.copy(interests = next)
        }
    }

    /** Explicit location consent. Off by default; withdrawing it drops nothing already shown. */
    fun setLocationShared(shared: Boolean) {
        _state.update { it.copy(locationShared = shared) }
    }

    // -------------------------------------------------------------------- guide
    /** Generate (or regenerate) the guide for the current destination. */
    fun generate() {
        val current = _state.value
        guideJob?.cancel()
        stopNarration()
        _state.update { it.copy(isLoading = true, error = null, notice = null) }

        guideJob = viewModelScope.launch {
            val location = if (current.locationShared) {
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
            val stops = current.itineraryStops.map { it.name }
            when (val result = repository.generateGuide(
                destination = current.destination,
                language = current.language,
                depth = current.depth,
                interests = current.interests.toList(),
                location = location,
                locationLabel = if (location != null) "Shared location" else null,
                stops = stops,
            )) {
                is AiResult.Success -> acceptGuide(result.data)
                is AiResult.Failure -> {
                    if (result.error is AiError.Cancelled) return@launch
                    _state.update { it.copy(isLoading = false, error = result.error) }
                }
            }
        }
    }

    private fun acceptGuide(guide: TourGuide) {
        playlist = NarrationPlaylist(_state.value.copy(guide = guide).narrationSections)
        _state.update {
            it.copy(
                // The destination the backend resolved replaces the app's claim, so the
                // position shown is the provider's when one exists.
                destination = guide.destination,
                guide = guide,
                isLoading = false,
                error = null,
                // A new guide is a new context for Q&A.
                history = emptyList(),
                answerError = null,
            )
        }
        // Select the guide's language voice, reporting a missing language without blocking.
        val languageTag = LOCALE_BY_LANGUAGE[_state.value.language.trim().lowercase()] ?: "en-US"
        val problem = narrator?.setLanguage(languageTag)
        if (problem != null) {
            _state.update { it.copy(narrationStatus = NarrationStatus.UNAVAILABLE, narrationMessage = problem) }
        } else {
            _state.update {
                if (it.narrationStatus == NarrationStatus.UNAVAILABLE) {
                    it.copy(narrationStatus = NarrationStatus.IDLE, narrationMessage = null)
                } else {
                    it
                }
            }
            narrator?.setSpeed(_state.value.narrationSpeed)
        }
    }

    fun cancelGeneration() {
        guideJob?.cancel()
        _state.update { it.copy(isLoading = false) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    // ---------------------------------------------------------------- Q&A (P7.4)
    fun setAskInput(text: String) {
        _state.update { it.copy(askInput = text.take(TourGuideUiState.MAX_QUESTION_CHARS)) }
    }

    /** Explicit Send. Nothing is asked without it. */
    fun ask() {
        val current = _state.value
        val question = current.askInput.trim()
        if (question.isEmpty() || current.isAnswering) return
        askJob?.cancel()
        _state.update {
            it.copy(isAnswering = true, answerError = null, askInput = "", history = it.history + GuideTurn(question))
        }

        askJob = viewModelScope.launch {
            val result = repository.guideFollowUp(
                destination = current.destination,
                question = question,
                language = current.language,
                depth = current.depth,
                interests = current.interests.toList(),
                history = current.wireHistory,
            )
            when (result) {
                is AiResult.Success -> completeTurn(result.data)
                is AiResult.Failure -> {
                    if (result.error is AiError.Cancelled) return@launch
                    failTurn(result.error)
                }
            }
        }
    }

    private fun completeTurn(answer: GuideAnswer) {
        _state.update { state ->
            val history = state.history.toMutableList()
            val index = history.indexOfLast { it.answer == null }
            if (index >= 0) history[index] = history[index].copy(answer = answer) else history += GuideTurn("", answer)
            state.copy(history = history, isAnswering = false)
        }
    }

    private fun failTurn(error: AiError) {
        _state.update { state ->
            val history = state.history.toMutableList()
            val index = history.indexOfLast { turn -> turn.answer == null && !turn.isError }
            if (index >= 0) history[index] = history[index].copy(isError = true) else history += GuideTurn("", isError = true)
            state.copy(history = history, isAnswering = false, answerError = error)
        }
    }

    fun cancelAnswer() {
        askJob?.cancel()
        _state.update { it.copy(isAnswering = false) }
    }

    fun retryAnswer() {
        val last = _state.value.history.lastOrNull { it.isError } ?: return
        _state.update { it.copy(history = it.history.dropLast(1), askInput = last.question, answerError = null) }
        ask()
    }

    // ------------------------------------------------------------ nearby (P7.6)
    /** What the user wants to find nearby. Empty means nothing was asked for. */
    fun setNearbyPrompt(text: String) {
        _state.update { it.copy(nearbyPrompt = text.take(TourGuideUiState.NEARBY_PROMPT_MAX)) }
    }

    /**
     * Discover Nearby: an explicit action, reusing the Smart Explore pipeline.
     *
     * The prompt is required. The backend refuses to recommend anything when it cannot tell
     * what kind of place is wanted (a nonsense query returning cafes was a real defect), so
     * sending a fabricated "interesting places" prompt guaranteed a useless empty result.
     */
    fun discoverNearby() {
        val current = _state.value
        if (current.isLoadingNearby) return
        val prompt = current.nearbyPrompt.trim()
        if (prompt.isEmpty()) {
            _state.update { it.copy(notice = "Type what you are looking for, for example \"temples\" or \"coffee\".") }
            return
        }
        nearbyJob?.cancel()
        _state.update { it.copy(isLoadingNearby = true, notice = null) }

        nearbyJob = viewModelScope.launch {
            val location = if (current.locationShared) {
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
            val result = repository.recommendations(
                prompt = prompt,
                // The destination itself when nothing was shared: a real position, not a default region.
                location = location ?: current.destination.point,
                locationLabel = current.destination.name,
                maxResults = 5,
            )
            when (result) {
                is AiResult.Success -> _state.update { it.copy(nearby = result.data, isLoadingNearby = false) }
                is AiResult.Failure -> {
                    if (result.error is AiError.Cancelled) return@launch
                    _state.update { it.copy(isLoadingNearby = false, notice = "Nearby places could not be loaded.") }
                }
            }
        }
    }

    // ------------------------------------------------------------- audio (P7.3)
    /** Play from the current section, or resume after a pause. */
    fun play() {
        val speaker = narrator ?: run {
            _state.update { it.copy(narrationStatus = NarrationStatus.UNAVAILABLE, narrationMessage = "Narration is not available on this build.") }
            return
        }
        val current = _state.value
        if (current.narrationStatus == NarrationStatus.PAUSED) {
            resumeFromPlaylist(speaker)
            return
        }
        if (playlist.isEmpty || playlist.sections.size != current.narrationSections.size) {
            playlist = NarrationPlaylist(current.narrationSections)
        }
        speakSection(playlist.index)
    }

    private fun resumeFromPlaylist(speaker: Narrator) {
        val section = playlist.current ?: return
        val chunks = GuideSpeech.chunksFor(section.text)
        if (chunks.isEmpty()) {
            stopNarration()
            return
        }
        speaker.setSpeed(_state.value.narrationSpeed)
        _state.update { it.copy(narrationStatus = NarrationStatus.PLAYING, narrationIndex = playlist.index) }
        speaker.speak(
            sectionIndex = playlist.index,
            chunks = chunks,
            onFinished = { index -> onSectionFinished(index) },
            onError = ::onNarrationError,
        )
    }

    /** Play a specific section, without any network call. */
    fun playSection(index: Int) {
        val target = playlist.seek(index) ?: return
        val chunks = GuideSpeech.chunksFor(target.text)
        if (chunks.isEmpty()) return
        _state.update { it.copy(narrationIndex = playlist.index, narrationStatus = NarrationStatus.PLAYING, narrationMessage = null) }
        narrator?.speak(
            sectionIndex = playlist.index,
            chunks = chunks,
            onFinished = { i -> onSectionFinished(i) },
            onError = ::onNarrationError,
        )
    }

    fun pause() {
        if (_state.value.narrationStatus != NarrationStatus.PLAYING) return
        narrator?.stop()
        _state.update { it.copy(narrationStatus = NarrationStatus.PAUSED) }
    }

    fun stop() {
        stopNarration()
    }

    /** Previous section. At the start of playback this restarts the first section. */
    fun previousSection() {
        if (playlist.previous() == null) {
            playlist.seek(0)
        }
        playSection(playlist.index)
    }

    /** Next section, or stop cleanly at the end. */
    fun nextSection() {
        if (!playlist.hasNext) {
            stopNarration()
            return
        }
        playlist.next()
        playSection(playlist.index)
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        narrator?.setSpeed(clamped)
        _state.update { it.copy(narrationSpeed = clamped) }
    }

    private fun speakSection(index: Int) {
        val section = playlist.seek(index) ?: return
        val chunks = GuideSpeech.chunksFor(section.text)
        if (chunks.isEmpty()) {
            // Nothing speakable in this section; nothing to play.
            stopNarration()
            return
        }
        _state.update { it.copy(narrationStatus = NarrationStatus.PLAYING, narrationIndex = playlist.index, narrationMessage = null) }
        narrator?.speak(
            sectionIndex = playlist.index,
            chunks = chunks,
            onFinished = { i -> onSectionFinished(i) },
            onError = ::onNarrationError,
        )
    }

    private fun onSectionFinished(index: Int) {
        // Advance while the user has not paused or stopped in the meantime.
        if (_state.value.narrationStatus != NarrationStatus.PLAYING) return
        if (playlist.hasNext) {
            playlist.next()
            speakSection(playlist.index)
        } else {
            stopNarration()
            _state.update { it.copy(narrationIndex = index) }
        }
    }

    private fun onNarrationError(message: String) {
        _state.update {
            it.copy(
                narrationStatus = NarrationStatus.FAILED,
                narrationMessage = message,
                // The written guide is untouched: a failed read does not lose content.
            )
        }
    }

    private fun stopNarration() {
        narrator?.stop()
        _state.update { it.copy(narrationStatus = NarrationStatus.IDLE) }
    }

    /**
     * Stop playback when the screen leaves the foreground.
     *
     * Speech is not a background service, so losing visibility ends narration rather than
     * talking from a guide the user can no longer see.
     */
    fun onScreenHidden() {
        if (_state.value.narrationStatus == NarrationStatus.PLAYING) {
            narrator?.stop()
            _state.update { it.copy(narrationStatus = NarrationStatus.PAUSED) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        guideJob?.cancel()
        askJob?.cancel()
        nearbyJob?.cancel()
        narrator?.release()
    }

    companion object {
        /** Placeholder destination until [start] is called; never shown. */
        private val PLACEHOLDER = GuideDestination(
            placeId = "",
            name = "",
            formattedAddress = "",
            point = GeoPoint(0.0, 0.0),
        )

        /** Languages the UI offers, mapped to a TTS locale tag. English is the default. */
        private val LOCALE_BY_LANGUAGE = mapOf(
            "english" to "en-US",
            "indonesian" to "id-ID",
            "spanish" to "es-ES",
            "french" to "fr-FR",
            "german" to "de-DE",
            "japanese" to "ja-JP",
            "chinese" to "zh-CN",
        )

        /** Language choices the guide offers. Free-text would invite unsupported locales. */
        val LANGUAGES: List<String> = listOf(
            "English", "Indonesian", "Spanish", "French", "German", "Japanese", "Chinese",
        )

        fun factory(
            repository: AiRepository,
            locationSource: suspend () -> GeoPoint? = { null },
            narrator: Narrator? = null,
            narratorFactory: () -> Narrator? = { narrator },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { TourGuideViewModel(repository, locationSource, narratorFactory()) }
        }
    }
}
