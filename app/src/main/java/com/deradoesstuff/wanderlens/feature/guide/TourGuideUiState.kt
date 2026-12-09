package com.deradoesstuff.wanderlens.feature.guide

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.GuideAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.TourGuide

/** Where a guide was opened from, so the screen can preserve the originating surface. */
enum class GuideSource { EXPLORE, LENS, PLANNER }

/** One Q&A turn about the current destination. */
data class GuideTurn(
    val question: String,
    val answer: GuideAnswer? = null,
    val isError: Boolean = false,
)

/** Audio playback status, mirrored from the narrator by the ViewModel. */
enum class NarrationStatus { IDLE, PLAYING, PAUSED, UNAVAILABLE, FAILED }

/**
 * State of the Tour Guide screen (P7.3–P7.7).
 *
 * [guide] is the AI explanation plus its destination. [history] is scoped to the current
 * destination and cleared whenever the destination changes, so a question can never be
 * answered with another place's context.
 */
data class TourGuideUiState(
    /** The destination being described, from provider data or the app's claim. */
    val destination: GuideDestination,
    val guide: TourGuide? = null,
    val isLoading: Boolean = false,
    val error: AiError? = null,

    // ------------------------------------------------------------ selectors
    val language: String = "English",
    val depth: GuideDepth = GuideDepth.STANDARD,
    val interests: Set<GuideInterest> = emptySet(),

    // ------------------------------------------------------- location consent
    /** Off by default. Nothing is sent unless the user turns this on. */
    val locationShared: Boolean = false,

    // ------------------------------------------------------------- itinerary
    /** The active trip's stops in order, so Previous/Next can move between them. */
    val itineraryStops: List<GuideDestination> = emptyList(),
    /** Index of [destination] in [itineraryStops], or -1 when it is not part of a trip. */
    val itineraryIndex: Int = -1,
    /** Suggested visit length for this stop, when the trip provided one. */
    val visitMinutes: Int? = null,

    // -------------------------------------------------------------- Q&A (P7.4)
    val history: List<GuideTurn> = emptyList(),
    val askInput: String = "",
    val isAnswering: Boolean = false,
    val answerError: AiError? = null,

    // ------------------------------------------------------------ nearby (P7.6)
    /** What the user wants to find nearby. Required: the backend cannot guess a category. */
    val nearbyPrompt: String = "",
    val nearby: RecommendationResult? = null,
    val isLoadingNearby: Boolean = false,

    // ------------------------------------------------------------- audio (P7.3)
    val narrationStatus: NarrationStatus = NarrationStatus.IDLE,
    val narrationIndex: Int = -1,
    val narrationSpeed: Float = 1.0f,
    /** Why narration is unavailable, when it is. The written guide is always shown. */
    val narrationMessage: String? = null,

    val notice: String? = null,
) {
    val canGenerate: Boolean get() = !isLoading

    val hasGuide: Boolean get() = guide != null

    /** Sections that will actually be read, in order. */
    val narrationSections: List<NarrationSectionText>
        get() = guide?.let { g ->
            buildList {
                if (g.body.introduction.isNotBlank()) {
                    add(NarrationSectionText("Welcome", g.body.introduction))
                }
                if (g.body.historyAndCulture.isNotBlank()) {
                    add(NarrationSectionText("History and culture", g.body.historyAndCulture))
                }
                if (g.body.characteristics.isNotEmpty()) {
                    add(NarrationSectionText("Characteristics", g.body.characteristics.joinToString(". ")))
                }
                if (g.body.thingsToObserve.isNotEmpty()) {
                    add(NarrationSectionText("What to look for", g.body.thingsToObserve.joinToString(". ")))
                }
                if (g.body.practicalTips.isNotEmpty()) {
                    add(NarrationSectionText("Practical tips", g.body.practicalTips.joinToString(". ")))
                }
                // Explicit narration sections come last so the structured fields lead.
                g.body.narration.forEach { section ->
                    add(NarrationSectionText(section.title.ifBlank { "Story" }, section.text))
                }
            }
        } ?: emptyList()

    val canNarrate: Boolean get() = narrationSections.isNotEmpty()

    val itineraryPositionLabel: String?
        get() = if (itineraryIndex >= 0 && itineraryStops.size > 1) {
            "Stop ${itineraryIndex + 1} of ${itineraryStops.size}"
        } else {
            null
        }

    val hasPreviousStop: Boolean get() = itineraryIndex > 0

    val hasNextStop: Boolean
        get() = itineraryIndex >= 0 && itineraryIndex < itineraryStops.lastIndex

    val previousStop: GuideDestination? get() = itineraryStops.getOrNull(itineraryIndex - 1)

    val nextStop: GuideDestination? get() = itineraryStops.getOrNull(itineraryIndex + 1)

    /** Bounded transcript for the wire, matching the backend's 10-turn ceiling. */
    val wireHistory: List<AiMessage>
        get() = history
            .flatMap { turn ->
                buildList {
                    add(AiMessage(id = 0, role = AiRole.USER, text = turn.question))
                    turn.answer?.let { answer ->
                        add(AiMessage(id = 0, role = AiRole.ASSISTANT, text = answer.answer))
                    }
                }
            }
            .filter { it.text.isNotBlank() }
            .takeLast(MAX_HISTORY_MESSAGES)

    companion object {
        /** Matches the backend's bounded conversation window. */
        const val MAX_HISTORY_MESSAGES = 10

        /** Matches the backend's question bound. */
        const val MAX_QUESTION_CHARS = 500

        /** Matches the Smart Explore prompt bound. */
        const val NEARBY_PROMPT_MAX = 200
    }
}
