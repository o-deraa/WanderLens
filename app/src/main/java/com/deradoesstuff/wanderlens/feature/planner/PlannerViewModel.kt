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
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the Planner AI assistant.
 *
 * Deliberately free of Android and networking types: the backend is a detail of [AiRepository] and
 * the position is a detail of [locationSource]. Provider selection stays entirely server-side; this
 * class only reports what the backend says it used.
 */
class PlannerViewModel(
    private val repository: AiRepository,
    /** Returns the current fix only when the user has enabled location sharing. */
    private val locationSource: suspend () -> GeoPoint? = { null },
) : ViewModel() {

    private val _state = MutableStateFlow(PlannerUiState())
    val state: StateFlow<PlannerUiState> = _state.asStateFlow()

    private var sendJob: Job? = null
    private var nextMessageId = 0L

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
                // Cancellation is expected user intent; state was already updated by cancel().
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
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                PlannerViewModel(repository = repository, locationSource = locationSource)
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

