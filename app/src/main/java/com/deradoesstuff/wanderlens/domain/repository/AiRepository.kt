package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace

/**
 * Backend AI access.
 *
 * The app never talks to Gemini or Groq directly and never selects a provider: it asks the backend,
 * which owns credentials, routing, grounding and quotas. [GroundedAnswer.provider] and
 * [GroundedAnswer.fallbackUsed] report what actually served the request.
 */
interface AiRepository {

    /** Resolve a reachable backend base URL, or null when none answers. */
    suspend fun resolveBackend(): String?

    /** Whether the backend currently answers `/health`. */
    suspend fun isReachable(): Boolean

    /** AI availability, provider routing state and remaining quota. */
    suspend fun status(): AiResult<AiStatus>

    /** Grounded answer with verified places and optional route. */
    suspend fun groundedChat(
        prompt: String,
        history: List<AiMessage> = emptyList(),
        location: GeoPoint? = null,
        locationLabel: String? = null,
        knownPlaces: List<VerifiedPlace> = emptyList(),
    ): AiResult<GroundedAnswer>

    /** Plain text completion (no tools). Kept for simple prompts and diagnostics. */
    suspend fun chat(prompt: String, history: List<AiMessage> = emptyList()): AiResult<String>
}
