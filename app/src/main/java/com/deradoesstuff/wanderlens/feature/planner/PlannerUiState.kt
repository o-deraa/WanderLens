package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.AiStatus

/** Reachability of the local AI backend. */
enum class BackendConnection {
    /** Probing `/health` for the first time. */
    CHECKING,
    ONLINE,
    OFFLINE,
}

/**
 * State of the Planner AI assistant.
 *
 * Everything the UI needs to be honest about provenance lives here: the resolved backend, the
 * provider/model that answered, whether the fallback was used, and the grounding of each answer.
 */
data class PlannerUiState(
    val messages: List<AiMessage> = emptyList(),
    val input: String = "",
    val isSending: Boolean = false,
    val connection: BackendConnection = BackendConnection.CHECKING,
    val status: AiStatus? = null,
    val resolvedBackend: String? = null,
    /** Explicit, user-controlled consent to share the current location with the backend. */
    val shareLocation: Boolean = false,
    /** Last transport/backend failure, shown as a retryable banner. */
    val error: AiError? = null,
    /** Prompt to resend when the user presses Retry. */
    val failedPrompt: String? = null,
    /** Non-blocking notices (e.g. location unavailable while sharing). */
    val notice: String? = null,
) {
    val canSend: Boolean get() = input.isNotBlank() && !isSending
    val isEmpty: Boolean get() = messages.isEmpty()
    val canRetry: Boolean get() = failedPrompt != null && !isSending

    /** Provider label for the small indicator, e.g. "Groq". */
    val activeProviderLabel: String
        get() = status?.activeProvider?.label ?: "—"

    val activeModel: String
        get() = messages.lastOrNull { it.role == AiRole.ASSISTANT && it.model.isNotBlank() }
            ?.model
            ?: status?.modelIdentifier
            ?: ""

    val lastAnswerUsedFallback: Boolean
        get() = messages.lastOrNull { it.role == AiRole.ASSISTANT }?.fallbackUsed == true
}
