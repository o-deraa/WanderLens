package com.deradoesstuff.wanderlens.feature.lens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.LensMode
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Lens surface is currently showing. */
enum class LensStage {
    /** Camera preview, nothing captured yet. */
    CAMERA,

    /** An image is selected; the user may retake, discard, or analyze it. */
    PREVIEW,

    /** Analysis in flight. */
    ANALYZING,

    /** Analysis finished; the result is on screen. */
    RESULT,
}

/**
 * Lens UI state (P6.1–P6.3).
 *
 * One invariant: [processedImage] is the *only* image that can be uploaded, it lives in
 * app-private cache, and it is deleted whenever it stops being needed.
 */
data class LensUiState(
    val stage: LensStage = LensStage.CAMERA,
    /** Whether the camera permission was granted by the user. */
    val cameraGranted: Boolean = false,
    /** Reason the camera is unusable (no hardware, in use by another app). */
    val cameraError: String? = null,
    val isProcessing: Boolean = false,
    /** The processed, metadata-free image that would be uploaded. */
    val processedImage: File? = null,
    /** Why processing failed, in a form the user can act on. */
    val processingError: String? = null,
    /** The result currently displayed. */
    val analysis: VisionAnalysis? = null,
    val error: AiError? = null,
    val notice: String? = null,

    // ------------------------------------------------------- P6.4-P6.7 additions
    /** Which analysis the next Analyze will request. Changing it uploads nothing. */
    val mode: LensMode = LensMode.AUTO,
    /** Language the user asked for in `translate` mode. */
    val targetLanguage: String = "English",
    /** Provider candidates for the landmark name, when a match was requested. */
    val landmarkMatch: LandmarkMatch? = null,
    /** True while the provider is being asked for candidates. */
    val isMatching: Boolean = false,
    /** The user opted into sharing a position for geographic matching. Off by default. */
    val locationShared: Boolean = false,
    /** Restaurants that may be relevant to the dish. */
    val restaurants: RestaurantSuggestions? = null,
    val isLoadingRestaurants: Boolean = false,
    /**
     * Follow-up transcript for the *current* image only.
     *
     * Cleared whenever the image changes, so context can never cross images.
     */
    val followUp: List<FollowUpTurn> = emptyList(),
    val isFollowingUp: Boolean = false,
    val followUpError: AiError? = null,
) {
    val canAnalyze: Boolean
        get() = processedImage != null && !isProcessing && stage == LensStage.PREVIEW

    val canRetry: Boolean get() = error != null && processedImage != null

    val hasResult: Boolean get() = analysis != null

    /** The dish name, when the analysed image produced one. */
    val dishName: String? get() = analysis?.food?.dishName?.takeIf { it.isNotBlank() }

    /** The landmark name the model proposed, if any. */
    val landmarkName: String? get() = analysis?.landmark?.name?.takeIf { it.isNotBlank() }

    /** Menu prices, names and numbers the user can copy out of a translation. */
    val copyableTranslation: String?
        get() = analysis?.translation
            ?.takeIf { it.translatedText.isNotBlank() }
            ?.translatedText
}

/**
 * One turn of the image-scoped follow-up transcript (P6.7).
 *
 * Kept in the UI state rather than the repository: the conversation belongs to this image
 * and this screen, and disappears with them.
 */
data class FollowUpTurn(
    val question: String,
    val answer: FollowUpAnswer?,
    val isError: Boolean = false,
)

/**
 * Lens state holder.
 *
 * Deliberately one-shot: nothing is uploaded until [analyze] is called, and the UI only
 * reaches that after the user taps Analyze and the disclosure has been shown. No continuous
 * frame uploads and no background analysis exist.
 */
class LensViewModel(
    private val repository: AiRepository,
    private val imageStore: LensImageStore,
) : ViewModel() {

    private val _state = MutableStateFlow(LensUiState())
    val state: StateFlow<LensUiState> = _state.asStateFlow()

    /** The last analysis question, so Retry replays exactly what failed. */
    private var lastQuestion: String? = null

    private var analysisJob: Job? = null
    private var matchJob: Job? = null
    private var restaurantJob: Job? = null
    private var followUpJob: Job? = null
    private var processingJob: Job? = null

    /** Record the permission result. A denial is a state, not an error. */
    fun onCameraPermission(granted: Boolean) {
        _state.update { it.copy(cameraGranted = granted) }
    }

    /** The camera could not start. The surface still offers the gallery. */
    fun onCameraError(message: String) {
        _state.update { it.copy(cameraError = message) }
    }

    /**
     * Clear the camera fault so the preview is tried again.
     *
     * Exists because a bind failure is transient: without this the stage latched into the
     * "gallery only" fallback for the rest of the session.
     */
    fun clearCameraError() {
        _state.update { it.copy(cameraError = null) }
    }

    /** Delete images left behind by an earlier session. */
    fun onOpen() {
        viewModelScope.launch { imageStore.purgeExpired() }
    }

    /**
     * Process a captured or picked image off the main thread.
     *
     * [source] is the raw camera output or the picked file; only the processed copy is kept,
     * so a retake never leaves the original lying around.
     */
    fun onImageSelected(source: Uri, rawCaptureFile: File? = null) {
        processingJob?.cancel()
        _state.update { it.copy(isProcessing = true, processingError = null, error = null) }
        val bodyStarted = java.util.concurrent.atomic.AtomicBoolean(false)
        processingJob = viewModelScope.launch {
            val previous = _state.value.processedImage
            val result = try {
                bodyStarted.set(true)
                withContext(Dispatchers.IO) { imageStore.process(source) }
            } finally {
                rawCaptureFile?.let { imageStore.delete(it) }
            }
            // The old processed image is superseded; dropping it keeps at most one file.
            imageStore.delete(previous)
            _state.update {
                it.copy(
                    isProcessing = false,
                    processedImage = result,
                    stage = if (result != null) LensStage.PREVIEW else LensStage.CAMERA,
                    processingError = if (result == null) {
                        "This image could not be prepared. Try a different photo."
                    } else {
                        null
                    },
                    analysis = null,
                    // A different photo means a different session: nothing carries over.
                    followUp = emptyList(),
                    followUpError = null,
                    landmarkMatch = null,
                    restaurants = null,
                    error = null,
                )
            }
        }.also { job ->
            if (rawCaptureFile != null) {
                job.invokeOnCompletion {
                    if (!bodyStarted.get()) imageStore.delete(rawCaptureFile)
                }
            }
        }
    }

    /**
     * Accept an already-processed image.
     *
     * Used by the tests that exercise the state machine without CameraX or a ContentResolver.
     * Production code always reaches the same state through [onImageSelected].
     */
    internal fun acceptProcessedImage(file: File) {
        imageStore.delete(_state.value.processedImage)
        _state.update {
            it.copy(
                stage = LensStage.PREVIEW,
                processedImage = file,
                analysis = null,
                error = null,
                processingError = null,
            )
        }
    }

    /** Throwing away the current image (Retake / Discard). */
    fun discard() {
        processingJob?.cancel()
        processingJob = null
        analysisJob?.cancel()
        followUpJob?.cancel()
        matchJob?.cancel()
        restaurantJob?.cancel()
        imageStore.delete(_state.value.processedImage)
        _state.update {
            it.copy(
                stage = LensStage.CAMERA,
                isProcessing = false,
                processedImage = null,
                analysis = null,
                error = null,
                notice = null,
                processingError = null,
                followUp = emptyList(),
                followUpError = null,
                landmarkMatch = null,
                restaurants = null,
                isFollowingUp = false,
                isMatching = false,
                isLoadingRestaurants = false,
            )
        }
    }

    /** Analyze the selected image. Only reachable after the disclosure is acknowledged. */
    fun analyze(question: String? = null) {
        val image = _state.value.processedImage ?: return
        if (analysisJob?.isActive == true) return

        lastQuestion = question
        val mode = _state.value.mode
        val targetLanguage = _state.value.targetLanguage
        _state.update {
            it.copy(
                stage = LensStage.ANALYZING,
                error = null,
                notice = null,
                // A new analysis starts a new conversation about this image.
                followUp = emptyList(),
                followUpError = null,
                landmarkMatch = null,
                restaurants = null,
            )
        }
        analysisJob = viewModelScope.launch {
            try {
                when (
                    val result = repository.analyzeImage(
                        image = image,
                        question = question,
                        mode = mode.apiValue,
                        // Only the translate mode needs a target language.
                        targetLanguage = if (mode == LensMode.TRANSLATE) targetLanguage else null,
                    )
                ) {
                    is AiResult.Success -> _state.update {
                        it.copy(stage = LensStage.RESULT, analysis = result.data, error = null)
                    }

                    is AiResult.Failure -> {
                        if (result.error is AiError.Cancelled) {
                            _state.update {
                                it.copy(stage = LensStage.PREVIEW, notice = "Analysis cancelled.")
                            }
                        } else {
                            // Keep the image: the failure is the request, not the photo.
                            _state.update {
                                it.copy(stage = LensStage.PREVIEW, error = result.error)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                _state.update { current ->
                    if (current.processedImage == null) {
                        current
                    } else {
                        current.copy(stage = LensStage.PREVIEW, notice = "Analysis cancelled.")
                    }
                }
                throw e
            }
        }
    }

    /** Cancel the in-flight analysis. The selected image stays on screen. */
    fun cancelAnalysis() {
        analysisJob?.cancel()
        analysisJob = null
        _state.update {
            if (it.stage == LensStage.ANALYZING) {
                it.copy(stage = LensStage.PREVIEW, notice = "Analysis cancelled.")
            } else {
                it
            }
        }
    }

    /** Replay the failed request exactly. */
    fun retry() = analyze(lastQuestion)

    /**
     * Change the analysis mode.
     *
     * Only records the choice: nothing is uploaded until the user presses Analyze again, so
     * switching modes can never spend provider quota on its own.
     */
    fun onModeChange(mode: LensMode) {
        _state.update {
            it.copy(
                mode = mode,
                // A different question invalidates the previous answer.
                analysis = null,
                landmarkMatch = null,
                restaurants = null,
                followUp = emptyList(),
                followUpError = null,
                stage = if (it.processedImage != null) LensStage.PREVIEW else it.stage,
            )
        }
    }

    fun onTargetLanguageChange(language: String) {
        _state.update { it.copy(targetLanguage = language.take(40)) }
    }

    /**
     * Record the user's explicit consent to share a position for geographic matching.
     *
     * Off by default and never implied; clearing it also drops any previous match, because
     * that match was computed with coordinates the user has now withdrawn.
     */
    fun onLocationConsentChange(shared: Boolean) {
        _state.update {
            it.copy(
                locationShared = shared,
                landmarkMatch = if (shared) it.landmarkMatch else null,
            )
        }
    }

    /**
     * Resolve the AI landmark name against provider records (P6.4).
     *
     * The photo alone never produced this: the model proposed a name, the map provider is
     * asked whether such a place exists, and only its records are shown as candidates.
     * No model call is made, so this spends no AI quota.
     */
    fun matchLandmark(location: GeoPoint? = null, locationLabel: String? = null) {
        val analysis = _state.value.analysis ?: return
        val landmark = analysis.landmark ?: return
        if (matchJob?.isActive == true) return

        _state.update { it.copy(isMatching = true, landmarkMatch = null) }
        matchJob = viewModelScope.launch {
            val shared = if (_state.value.locationShared) location else null
            val result = repository.matchLandmark(
                name = landmark.name,
                alternatives = landmark.alternatives,
                location = shared,
                locationLabel = if (shared != null) locationLabel else null,
            )
            _state.update {
                when (result) {
                    is AiResult.Success -> it.copy(isMatching = false, landmarkMatch = result.data)
                    is AiResult.Failure -> it.copy(
                        isMatching = false,
                        error = if (result.error is AiError.Cancelled) null else result.error,
                    )
                }
            }
        }
    }

    /** Find restaurants that may be relevant to the dish (P6.5). Reuses Smart Explore. */
    fun findRestaurants(location: GeoPoint? = null, locationLabel: String? = null) {
        val analysis = _state.value.analysis ?: return
        val dish = analysis.food?.dishName?.takeIf { it.isNotBlank() }
            ?: analysis.detected.name
        if (dish.isBlank()) return
        if (restaurantJob?.isActive == true) return

        _state.update { it.copy(isLoadingRestaurants = true, restaurants = null) }
        restaurantJob = viewModelScope.launch {
            val shared = if (_state.value.locationShared) location else null
            val result = repository.nearbyRestaurants(
                // The prompt describes what to look for; the backend owns the search.
                prompt = "restaurants or food places related to $dish",
                location = shared,
                locationLabel = if (shared != null) locationLabel else null,
            )
            _state.update {
                when (result) {
                    is AiResult.Success ->
                        it.copy(isLoadingRestaurants = false, restaurants = result.data)
                    is AiResult.Failure -> it.copy(
                        isLoadingRestaurants = false,
                        error = if (result.error is AiError.Cancelled) null else result.error,
                    )
                }
            }
        }
    }

    /**
     * Ask one question about the current image (P6.7).
     *
     * The transcript is capped and belongs to this image; [onImageSelected] and [discard]
     * both clear it, so no answer can drift onto a different photo.
     */
    fun askFollowUp(question: String) {
        val image = _state.value.processedImage ?: return
        val asked = question.trim().take(MAX_FOLLOW_UP_CHARS)
        if (asked.isEmpty() || followUpJob?.isActive == true) return

        _state.update {
            it.copy(
                isFollowingUp = true,
                followUpError = null,
                followUp = (it.followUp + FollowUpTurn(asked, null)).takeLast(MAX_FOLLOW_UP_TURNS),
            )
        }
        followUpJob = viewModelScope.launch {
            // History is the completed part of this image's transcript only.
            val history = _state.value.followUp
                .filter { it.answer != null }
                .flatMap {
                    listOf(
                        AiMessage(0L, AiRole.USER, it.question),
                        AiMessage(0L, AiRole.ASSISTANT, it.answer?.answer.orEmpty()),
                    )
                }
                .takeLast(MAX_HISTORY_MESSAGES)

            val result = repository.visionFollowUp(
                image = image,
                question = asked,
                mode = _state.value.mode.apiValue,
                history = history,
            )
            _state.update { current ->
                when (result) {
                    is AiResult.Success -> current.copy(
                        isFollowingUp = false,
                        followUp = current.followUp.map { turn ->
                            if (turn.question == asked && turn.answer == null) {
                                turn.copy(answer = result.data)
                            } else {
                                turn
                            }
                        },
                    )
                    is AiResult.Failure -> current.copy(
                        isFollowingUp = false,
                        followUpError = if (result.error is AiError.Cancelled) null else result.error,
                    )
                }
            }
        }
    }

    fun cancelFollowUp() {
        followUpJob?.cancel()
        followUpJob = null
        _state.update {
            it.copy(
                isFollowingUp = false,
                followUp = it.followUp.filterNot { turn -> turn.answer == null },
            )
        }
    }

    fun dismissFollowUpError() {
        _state.update { it.copy(followUpError = null) }
    }

    /** Confirmation that the translation reached the clipboard. No state is stored. */
    fun onTranslationCopied() {
        _state.update { it.copy(notice = "Translation copied.") }
    }

    /** Confirmation that the append reached the shared trip draft. */
    fun onAddedToTrip(name: String) {
        _state.update { it.copy(notice = "$name added to your trip.") }
    }

    /** Analyze another image: drops the current one and returns to the camera. */
    fun analyzeAnother() = discard()

    fun dismissNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    override fun onCleared() {
        // The image is temporary by contract; the ViewModel cannot assume it will be shown
        // again. A synchronous delete is fine here: it is one small file.
        _state.value.processedImage?.delete()
        super.onCleared()
    }

    companion object {
        /** Matches the backend's history bound, so no request is ever rejected for length. */
        const val MAX_HISTORY_MESSAGES = 10

        /** Enough turns to keep a thread useful without growing without limit. */
        const val MAX_FOLLOW_UP_TURNS = 5

        const val MAX_FOLLOW_UP_CHARS = 500

        fun factory(
            repository: AiRepository,
            imageStore: LensImageStore,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LensViewModel(repository, imageStore) as T
        }
    }
}
