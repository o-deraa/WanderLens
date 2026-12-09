package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.JournalSummary
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.PhotoValidation
import com.deradoesstuff.wanderlens.domain.model.QuestGeneration
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.model.TourGuide
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import java.io.File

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

    /**
     * Smart Explore: intent-based recommendations backed by real provider places.
     *
     * [location] is only ever sent when the caller has explicit consent; passing null keeps
     * coordinates on the device.
     */
    suspend fun recommendations(
        prompt: String,
        location: GeoPoint? = null,
        locationLabel: String? = null,
        transport: String? = null,
        maxResults: Int = 5,
    ): AiResult<RecommendationResult>

    /**
     * Generate a single-day itinerary over the supplied destinations.
     *
     * [destinations] may be empty: the backend then discovers real candidates through the same
     * pipeline the Discover tab uses, instead of inventing places.
     *
     * [allowReplacement] must stay false unless the user explicitly asks the AI to replace
     * their chosen stops. [recalculateOnly] refreshes the route and schedule without calling the
     * model, which is what the "Recalculate route" action uses.
     */
    suspend fun itinerary(
        prompt: String,
        origin: GeoPoint? = null,
        originLabel: String? = null,
        destinations: List<ItineraryDestination> = emptyList(),
        departureTime: String? = null,
        availableMinutes: Int? = null,
        transport: TravelMode? = null,
        allowReplacement: Boolean = false,
        recalculateOnly: Boolean = false,
    ): AiResult<Itinerary>

    /**
     * Travel Lens: analyse one processed image.
     *
     * [image] is a temporary, app-private, metadata-free JPEG. It is sent only when the caller
     * invokes this method, which the UI does exclusively after an explicit Analyze tap and its
     * disclosure. Nothing is uploaded in the background.
     */
    suspend fun analyzeImage(
        image: File,
        question: String? = null,
        mode: String = "auto",
        targetLanguage: String? = null,
    ): AiResult<VisionAnalysis>

    /**
     * P6.7: one follow-up question about the *same* image.
     *
     * [history] is this image's bounded transcript only. A new image starts a new session, so
     * context can never cross images.
     */
    suspend fun visionFollowUp(
        image: File,
        question: String,
        mode: String = "auto",
        history: List<AiMessage> = emptyList(),
    ): AiResult<FollowUpAnswer>

    /**
     * P6.4: resolve a landmark name against provider records.
     *
     * [location] is only sent when the user explicitly shared it for this action. The result
     * carries provider candidates or nothing; the model never contributes coordinates.
     */
    suspend fun matchLandmark(
        name: String,
        alternatives: List<String> = emptyList(),
        location: GeoPoint? = null,
        locationLabel: String? = null,
    ): AiResult<LandmarkMatch>

    /**
     * P6.5: restaurants that may be relevant to a dish, reusing Smart Explore.
     *
     * A listing never states a menu, so no item is claimed to serve the dish.
     */
    suspend fun nearbyRestaurants(
        prompt: String,
        location: GeoPoint? = null,
        locationLabel: String? = null,
        maxResults: Int = 5,
    ): AiResult<RestaurantSuggestions>

    /**
     * P7: generate a narrated guide for one destination.
     *
     * [location] is only sent when the user explicitly shared it. [stops] is the active trip's
     * context, so the guide can place the destination among the user's other stops.
     */
    suspend fun generateGuide(
        destination: GuideDestination,
        language: String = "English",
        depth: GuideDepth = GuideDepth.STANDARD,
        interests: List<GuideInterest> = emptyList(),
        location: GeoPoint? = null,
        locationLabel: String? = null,
        stops: List<String> = emptyList(),
    ): AiResult<TourGuide>

    /**
     * P7.4: one question about the *same* destination.
     *
     * [history] is this destination's own bounded transcript; the app clears it when the
     * guide changes, so context can never cross destinations.
     */
    suspend fun guideFollowUp(
        destination: GuideDestination,
        question: String,
        language: String = "English",
        depth: GuideDepth = GuideDepth.STANDARD,
        interests: List<GuideInterest> = emptyList(),
        history: List<AiMessage> = emptyList(),
    ): AiResult<GuideAnswer>

    /**
     * P8.1: generate safe travel quests for Adventure Mode.
     *
     * [location] is only sent with explicit consent. [stops] is the active trip used as
     * optional context, never a source of coordinates.
     */
    suspend fun generateQuests(
        interests: List<String> = emptyList(),
        difficulty: String? = null,
        durationMinutes: Int? = null,
        location: GeoPoint? = null,
        locationLabel: String? = null,
        stops: List<String> = emptyList(),
        language: String = "English",
    ): AiResult<QuestGeneration> = AiResult.Failure(
        AiError.Unavailable("Quest generation is not supported by this repository."),
    )

    /**
     * P8.3: validate one photo against one quest objective.
     *
     * Only [PhotoValidationResult.MATCH] satisfies the objective; the backend re-encodes the
     * image before upload, so metadata never leaves the device.
     */
    suspend fun validateQuestPhoto(
        image: File,
        objectiveDescription: String,
    ): AiResult<PhotoValidation> = AiResult.Failure(
        AiError.Unavailable("Quest photo validation is not supported by this repository."),
    )

    /**
     * P9.5: summarise the user's own journal entry.
     *
     * Only the caller's text and a language are sent; the instruction is server-controlled. The
     * summary is an AI opinion about the user's writing and is stored separately from it.
     */
    suspend fun summariseJournal(
        title: String,
        body: String,
        language: String = "English",
    ): AiResult<JournalSummary> = AiResult.Failure(
        AiError.Unavailable("Journal summarisation is not supported by this repository."),
    )
}
