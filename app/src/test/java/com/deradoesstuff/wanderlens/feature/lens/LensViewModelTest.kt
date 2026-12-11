package com.deradoesstuff.wanderlens.feature.lens

import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.AnalysisConfidence
import com.deradoesstuff.wanderlens.domain.model.CoordinateSource
import com.deradoesstuff.wanderlens.domain.model.DetectedObject
import com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.LandmarkSection
import com.deradoesstuff.wanderlens.domain.model.LensMode
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.ResolvedMode
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import com.deradoesstuff.wanderlens.feature.planner.MainDispatcherRule
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Travel Lens state machine (P6.1–P6.3).
 *
 * The behaviours pinned here are the ones that protect the user:
 *
 * * nothing is uploaded before an explicit Analyze,
 * * a cancelled analysis leaves the photo on screen,
 * * a failed analysis keeps the photo so Retry can replay it,
 * * a retake or "analyze another" deletes the temporary file,
 * * the sizing rules cap the longest edge and bound the decode.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LensViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val directory: File = File(System.getProperty("java.io.tmpdir"), "lens_test_${System.nanoTime()}")
    private val store = LensImageStore(directory)

    @After
    fun cleanUp() {
        directory.deleteRecursively()
    }

    private class FakeRepository(
        private val answer: (suspend () -> AiResult<VisionAnalysis>)? = null,
        private val followUpAnswer: (suspend () -> AiResult<FollowUpAnswer>)? = null,
        private val matchAnswer: (suspend () -> AiResult<LandmarkMatch>)? = null,
        private val restaurantsAnswer: (suspend () -> AiResult<RestaurantSuggestions>)? = null,
    ) : AiRepository {
        val analyzed = mutableListOf<String>()
        val askedModes = mutableListOf<String>()
        val askedLanguages = mutableListOf<String?>()
        val followUps = mutableListOf<Pair<String, Int>>()
        var matchCalls = 0
            private set
        var restaurantCalls = 0
            private set
        var lastMatchLocation: GeoPoint? = null
            private set

        override suspend fun resolveBackend(): String = "http://127.0.0.1:8000/"

        override suspend fun isReachable(): Boolean = true

        override suspend fun status(): AiResult<AiStatus> =
            AiResult.Success(AiStatus(available = true))

        override suspend fun groundedChat(
            prompt: String,
            history: List<AiMessage>,
            location: GeoPoint?,
            locationLabel: String?,
            knownPlaces: List<VerifiedPlace>,
        ): AiResult<GroundedAnswer> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun chat(prompt: String, history: List<AiMessage>): AiResult<String> =
            AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun recommendations(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            transport: String?,
            maxResults: Int,
        ): AiResult<RecommendationResult> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun itinerary(
            prompt: String,
            origin: GeoPoint?,
            originLabel: String?,
            destinations: List<ItineraryDestination>,
            departureTime: String?,
            availableMinutes: Int?,
            transport: TravelMode?,
            allowReplacement: Boolean,
            recalculateOnly: Boolean,
        ): AiResult<Itinerary> = AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun analyzeImage(
            image: File,
            question: String?,
            mode: String,
            targetLanguage: String?,
        ): AiResult<VisionAnalysis> {
            analyzed += image.name
            askedModes += mode
            askedLanguages += targetLanguage
            return answer?.invoke() ?: AiResult.Success(analysisOf())
        }

        override suspend fun visionFollowUp(
            image: File,
            question: String,
            mode: String,
            history: List<AiMessage>,
        ): AiResult<FollowUpAnswer> {
            // The history length is recorded so a test can prove it is bounded and that it
            // never carries across images.
            followUps += question to history.size
            return followUpAnswer?.invoke()
                ?: AiResult.Failure(AiError.Unavailable("not used"))
        }

        override suspend fun matchLandmark(
            name: String,
            alternatives: List<String>,
            location: GeoPoint?,
            locationLabel: String?,
        ): AiResult<LandmarkMatch> {
            matchCalls++
            lastMatchLocation = location
            return matchAnswer?.invoke()
                ?: AiResult.Failure(AiError.Unavailable("not used"))
        }

        override suspend fun nearbyRestaurants(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            maxResults: Int,
        ): AiResult<RestaurantSuggestions> {
            restaurantCalls++
            return restaurantsAnswer?.invoke()
                ?: AiResult.Failure(AiError.Unavailable("not used"))
        }

        override suspend fun generateGuide(
            destination: com.deradoesstuff.wanderlens.domain.model.GuideDestination,
            language: String,
            depth: com.deradoesstuff.wanderlens.domain.model.GuideDepth,
            interests: List<com.deradoesstuff.wanderlens.domain.model.GuideInterest>,
            location: GeoPoint?,
            locationLabel: String?,
            stops: List<String>,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.TourGuide> =
            AiResult.Failure(AiError.Unavailable("not used"))

        override suspend fun guideFollowUp(
            destination: com.deradoesstuff.wanderlens.domain.model.GuideDestination,
            question: String,
            language: String,
            depth: com.deradoesstuff.wanderlens.domain.model.GuideDepth,
            interests: List<com.deradoesstuff.wanderlens.domain.model.GuideInterest>,
            history: List<AiMessage>,
        ): AiResult<com.deradoesstuff.wanderlens.domain.model.GuideAnswer> =
            AiResult.Failure(AiError.Unavailable("not used"))
    }

    private fun image(file: File): File = file.apply {
        parentFile?.mkdirs()
        writeBytes(byteArrayOf(1, 2, 3))
    }

    private fun viewModel(repository: FakeRepository) = LensViewModel(repository, store)

    // ------------------------------------------------------------ camera state
    @Test
    fun `a denied camera is a state not an error`() {
        val vm = viewModel(FakeRepository())

        vm.onCameraPermission(false)

        val state = vm.state.value
        assertFalse(state.cameraGranted)
        assertNull(state.error)
        // Gallery selection stays reachable: the Photo Picker needs no camera permission.
        assertEquals(LensStage.CAMERA, state.stage)
    }

    @Test
    fun `a camera failure does not block the surface`() {
        val vm = viewModel(FakeRepository())

        vm.onCameraError("Camera in use by another app")

        assertEquals("Camera in use by another app", vm.state.value.cameraError)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `a camera failure can be cleared so the preview is retried`() {
        val vm = viewModel(FakeRepository())
        vm.onCameraError("Camera in use by another app")

        vm.clearCameraError()

        // Regression: the error used to latch, leaving gallery as the only way in for the
        // rest of the session.
        assertNull(vm.state.value.cameraError)
    }

    // ---------------------------------------------------------------- analysis
    @Test
    fun `analysis does nothing until an image is present`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)

        vm.analyze()
        advanceUntilIdle()

        assertTrue("nothing may be uploaded without an image", repository.analyzed.isEmpty())
        assertEquals(LensStage.CAMERA, vm.state.value.stage)
    }

    @Test
    fun `a successful analysis shows the result`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        val file = image(File(directory, "selected.jpg"))
        vm.acceptProcessedImage(file)

        vm.analyze("what is this?")
        advanceUntilIdle()

        assertEquals(LensStage.RESULT, vm.state.value.stage)
        assertEquals("A latte", vm.state.value.analysis?.detected?.title)
        // Exactly one upload, and only after the explicit call.
        assertEquals(listOf("selected.jpg"), repository.analyzed)
    }

    @Test
    fun `a cancelled analysis keeps the photo for another try`() = runTest {
        val gate = CompletableDeferred<AiResult<VisionAnalysis>>()
        val vm = viewModel(FakeRepository(answer = { gate.await() }))
        val file = image(File(directory, "cancelled.jpg"))
        vm.acceptProcessedImage(file)

        vm.analyze()
        advanceUntilIdle()
        assertEquals(LensStage.ANALYZING, vm.state.value.stage)

        vm.cancelAnalysis()
        gate.complete(AiResult.Failure(AiError.Cancelled))
        advanceUntilIdle()

        val state = vm.state.value
        assertNotNull("the photo must stay on screen", state.processedImage)
        assertTrue(state.processedImage!!.exists())
        assertEquals(LensStage.PREVIEW, state.stage)
    }

    @Test
    fun `a failed analysis keeps the image so Retry replays it`() = runTest {
        var attempts = 0
        val vm = viewModel(
            FakeRepository(
                answer = {
                    attempts++
                    if (attempts == 1) AiResult.Failure(AiError.Timeout("slow"))
                    else AiResult.Success(analysisOf())
                },
            ),
        )
        val file = image(File(directory, "retry.jpg"))
        vm.acceptProcessedImage(file)

        vm.analyze()
        advanceUntilIdle()

        assertNotNull(vm.state.value.processedImage)
        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.canRetry)

        vm.retry()
        advanceUntilIdle()

        assertEquals(LensStage.RESULT, vm.state.value.stage)
        assertNull(vm.state.value.error)
        assertEquals(2, attempts)
    }

    // ---------------------------------------------------------------- cleanup
    @Test
    fun `discarding deletes the temporary image`() = runTest {
        val vm = viewModel(FakeRepository())
        val file = image(File(directory, "discard.jpg"))
        vm.acceptProcessedImage(file)
        assertTrue(file.exists())

        vm.discard()

        assertNull(vm.state.value.processedImage)
        assertEquals(LensStage.CAMERA, vm.state.value.stage)
        assertFalse("the temp file must be deleted", file.exists())
    }

    @Test
    fun `analyze another drops the previous result and image`() = runTest {
        val vm = viewModel(FakeRepository())
        val file = image(File(directory, "another.jpg"))
        vm.acceptProcessedImage(file)
        vm.analyze()
        advanceUntilIdle()
        assertNotNull(vm.state.value.analysis)

        vm.analyzeAnother()

        assertNull(vm.state.value.analysis)
        assertNull(vm.state.value.processedImage)
        assertFalse(file.exists())
    }

    @Test
    fun `an expired temp image is purged`() = runTest {
        val old = image(File(directory, "old.jpg"))
        old.setLastModified(System.currentTimeMillis() - 2 * LensImageStore.MAX_AGE_MILLIS)
        val fresh = image(File(directory, "fresh.jpg"))

        val removed = store.purgeExpired()

        assertEquals(1, removed)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }

    // ------------------------------------------------------------- image rules
    @Test
    fun `long edges are capped at 2048`() {
        assertEquals(2048 to 1536, ImageProcessing.targetSize(4096, 3072))
        assertEquals(2048 to 2048, ImageProcessing.targetSize(5000, 5000))
        // An image already smaller than the cap is left alone.
        assertEquals(800 to 600, ImageProcessing.targetSize(800, 600))
    }

    @Test
    fun `decode is subsampled rather than full resolution`() {
        // 4032 / 2 = 2016 < 2048, so the smallest valid sample is 1 (then scaled down).
        assertEquals(1, ImageProcessing.inSampleSize(4032, 3024))
        // 8192 / 2 = 4096 >= 2048, so one halving is enough; /4 = 2048 still qualifies.
        assertEquals(4, ImageProcessing.inSampleSize(8192, 6144))
        // An already-small image is never subsampled.
        assertEquals(1, ImageProcessing.inSampleSize(1024, 768))
    }

    @Test
    fun `exif orientations map to a rotation or mirror`() {
        assertNull(ImageProcessing.exifTransform(ExifInterface.ORIENTATION_NORMAL))

        assertEquals(
            ImageProcessing.ExifTransform(90, mirrored = false),
            ImageProcessing.exifTransform(ExifInterface.ORIENTATION_ROTATE_90),
        )
        assertEquals(
            ImageProcessing.ExifTransform(180, mirrored = false),
            ImageProcessing.exifTransform(ExifInterface.ORIENTATION_ROTATE_180),
        )
        assertEquals(
            ImageProcessing.ExifTransform(270, mirrored = false),
            ImageProcessing.exifTransform(ExifInterface.ORIENTATION_ROTATE_270),
        )
        assertEquals(
            ImageProcessing.ExifTransform(0, mirrored = true),
            ImageProcessing.exifTransform(ExifInterface.ORIENTATION_FLIP_HORIZONTAL),
        )
        // Transpose is a 90-degree rotation plus a mirror, which is the detail that a
        // rotation-only implementation gets wrong.
        assertEquals(
            ImageProcessing.ExifTransform(90, mirrored = true),
            ImageProcessing.exifTransform(ExifInterface.ORIENTATION_TRANSPOSE),
        )
    }

    @Test
    fun `the byte ceiling is two mebibytes`() {
        assertEquals(2 * 1024 * 1024, ImageProcessing.MAX_PROCESSED_BYTES)
        assertEquals(85, ImageProcessing.START_QUALITY)
    }

    // ---------------------------------------------------------------- honesty
    @Test
    fun `an ambiguous result is flagged rather than asserting a name`() {
        val analysis = analysisOf().copy(
            detected = DetectedObject(
                type = "blurry object",
                name = "",
                confidence = AnalysisConfidence.LOW,
                alternatives = emptyList(),
            ),
        )

        assertTrue(analysis.isAmbiguous)
        assertEquals("blurry object", analysis.detected.title)
    }

    // ------------------------------------------------------- P6.4-P6.7: modes
    @Test
    fun `changing mode uploads nothing`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "m.jpg")))

        vm.onModeChange(LensMode.LANDMARK)
        vm.onModeChange(LensMode.FOOD)
        advanceUntilIdle()

        // The point of the modes: choosing one never spends provider quota on its own.
        assertTrue(repository.analyzed.isEmpty())
        assertEquals(LensMode.FOOD, vm.state.value.mode)
    }

    @Test
    fun `the selected mode is what the request asks for`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "m.jpg")))
        vm.onModeChange(LensMode.LANDMARK)

        vm.analyze()
        advanceUntilIdle()

        assertEquals(listOf("landmark"), repository.askedModes)
        // Only translate sends a target language.
        assertEquals(listOf<String?>(null), repository.askedLanguages)
    }

    @Test
    fun `translate mode sends the chosen target language`() = runTest {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "m.jpg")))
        vm.onModeChange(LensMode.TRANSLATE)
        vm.onTargetLanguageChange("Indonesian")

        vm.analyze()
        advanceUntilIdle()

        assertEquals(listOf("translate"), repository.askedModes)
        assertEquals(listOf<String?>("Indonesian"), repository.askedLanguages)
    }

    // ---------------------------------------------------- P6.4 landmark match
    @Test
    fun `a match is not attempted without consent`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            matchAnswer = { AiResult.Success(emptyMatch()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "l.jpg")))
        vm.onModeChange(LensMode.LANDMARK)
        vm.analyze()
        advanceUntilIdle()

        vm.matchLandmark(location = GeoPoint(-7.6, 110.2), locationLabel = "Here")
        advanceUntilIdle()

        // Sharing is off by default, so the coordinates the caller passed are dropped.
        assertNull(repository.lastMatchLocation)
        assertFalse(vm.state.value.locationShared)
    }

    @Test
    fun `a match sends coordinates only after explicit consent`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            matchAnswer = { AiResult.Success(emptyMatch()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "l.jpg")))
        vm.onModeChange(LensMode.LANDMARK)
        vm.analyze()
        advanceUntilIdle()

        vm.onLocationConsentChange(true)
        vm.matchLandmark(GeoPoint(-7.61, 110.21), "Borobudur")
        advanceUntilIdle()

        assertEquals(GeoPoint(-7.61, 110.21), repository.lastMatchLocation)
    }

    @Test
    fun `withdrawing consent drops the match computed with it`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            matchAnswer = { AiResult.Success(emptyMatch()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "l.jpg")))
        vm.onModeChange(LensMode.LANDMARK)
        vm.analyze()
        advanceUntilIdle()
        vm.onLocationConsentChange(true)
        vm.matchLandmark(GeoPoint(-7.61, 110.21), "Borobudur")
        advanceUntilIdle()

        vm.onLocationConsentChange(false)

        assertNull(vm.state.value.landmarkMatch)
    }

    @Test
    fun `a match requires an analysed landmark first`() = runTest {
        val repository = FakeRepository(matchAnswer = { AiResult.Success(emptyMatch()) })
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "l.jpg")))

        // No analysis yet, so there is no name to look for.
        vm.matchLandmark(GeoPoint(-7.6, 110.2), "Here")
        advanceUntilIdle()

        assertEquals(0, repository.matchCalls)
    }

    // ------------------------------------------------------- P6.5 restaurants
    @Test
    fun `finding restaurants falls back to the detected name`() = runTest {
        val repository = FakeRepository(restaurantsAnswer = { AiResult.Success(noRestaurants()) })
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "f.jpg")))
        vm.analyze()
        advanceUntilIdle()

        vm.findRestaurants()
        advanceUntilIdle()

        // analysisOf() has no dish section, so the detected name is used as the search subject
        // rather than searching for nothing.
        assertEquals(1, repository.restaurantCalls)
        assertNull(vm.state.value.error)
    }

    // --------------------------------------------------------- P6.7 follow-up
    @Test
    fun `a follow-up is asked about the selected image`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            followUpAnswer = { AiResult.Success(followUpOf()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "q.jpg")))
        vm.onModeChange(LensMode.LANDMARK)
        vm.analyze()
        advanceUntilIdle()

        vm.askFollowUp("What makes it important?")
        advanceUntilIdle()

        assertEquals(1, repository.followUps.size)
        assertEquals("What makes it important?", repository.followUps.first().first)
        assertEquals(1, vm.state.value.followUp.size)
        assertEquals("because of the reliefs", vm.state.value.followUp.first().answer?.answer)
    }

    @Test
    fun `follow-up history is bounded`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            followUpAnswer = { AiResult.Success(followUpOf()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "q.jpg")))
        vm.analyze()
        advanceUntilIdle()

        repeat(8) { index ->
            vm.askFollowUp("question $index")
            advanceUntilIdle()
        }

        // The transcript stops growing at the cap, so a request never grows without bound.
        assertTrue(vm.state.value.followUp.size <= LensViewModel.MAX_FOLLOW_UP_TURNS)
        assertTrue(repository.followUps.all { (_, history) -> history <= LensViewModel.MAX_HISTORY_MESSAGES })
    }

    @Test
    fun `a follow-up never carries across images`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            followUpAnswer = { AiResult.Success(followUpOf()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "one.jpg")))
        vm.analyze()
        advanceUntilIdle()
        vm.askFollowUp("first image question")
        advanceUntilIdle()

        vm.acceptProcessedImage(image(File(directory, "two.jpg")))
        vm.analyze()
        advanceUntilIdle()
        vm.askFollowUp("second image question")
        advanceUntilIdle()

        // The second question is sent with an empty history: no context leaked.
        assertEquals(0, repository.followUps.last().second)
        assertEquals(listOf("second image question"), vm.state.value.followUp.map { it.question })
    }

    @Test
    fun `a new analysis clears the previous thread`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            followUpAnswer = { AiResult.Success(followUpOf()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "q.jpg")))
        vm.analyze()
        advanceUntilIdle()
        vm.askFollowUp("first")
        advanceUntilIdle()
        assertEquals(1, vm.state.value.followUp.size)

        vm.analyze()
        advanceUntilIdle()

        assertTrue(vm.state.value.followUp.isEmpty())
    }

    @Test
    fun `discarding the image drops the thread`() = runTest {
        val repository = FakeRepository(
            answer = { AiResult.Success(landmarkAnalysis()) },
            followUpAnswer = { AiResult.Success(followUpOf()) },
        )
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "q.jpg")))
        vm.analyze()
        advanceUntilIdle()
        vm.askFollowUp("first")
        advanceUntilIdle()

        vm.discard()

        assertTrue(vm.state.value.followUp.isEmpty())
    }

    @Test
    fun `an empty follow-up question is ignored`() = runTest {
        val repository = FakeRepository(followUpAnswer = { AiResult.Success(followUpOf()) })
        val vm = viewModel(repository)
        vm.acceptProcessedImage(image(File(directory, "q.jpg")))

        vm.askFollowUp("   ")
        advanceUntilIdle()

        assertTrue(repository.followUps.isEmpty())
    }

    @Test
    fun `discard during in-flight analysis clears image and returns to CAMERA`() = runTest {
        val gate = CompletableDeferred<AiResult<VisionAnalysis>>()
        val vm = viewModel(FakeRepository(answer = { gate.await() }))
        val file = image(File(directory, "discard_inflight.jpg"))
        vm.acceptProcessedImage(file)
        vm.analyze()
        advanceUntilIdle()
        assertEquals(LensStage.ANALYZING, vm.state.value.stage)

        vm.discard()
        gate.complete(AiResult.Success(analysisOf()))
        advanceUntilIdle()

        assertEquals(LensStage.CAMERA, vm.state.value.stage)
        assertNull(vm.state.value.processedImage)
        assertFalse(file.exists())
    }
}

private fun landmarkAnalysis() = analysisOf().copy(
    resolvedMode = ResolvedMode.LANDMARK,
    landmark = LandmarkSection(
        name = "Borobudur",
        alternatives = listOf("Prambanan"),
        historicalContext = "A 9th-century monument.",
        architecturalCharacteristics = listOf("stepped pyramid"),
        whyInteresting = "Largest Buddhist temple.",
        visitingInformation = "Arrive at sunrise.",
        uncertainty = AnalysisConfidence.MEDIUM,
        limitations = emptyList(),
    ),
)

private fun followUpOf() = FollowUpAnswer(
    answer = "because of the reliefs",
    basedOn = listOf("carvings"),
    uncertainty = AnalysisConfidence.MEDIUM,
    limitations = emptyList(),
)

private fun emptyMatch() = LandmarkMatch(
    query = "Borobudur",
    candidates = emptyList(),
    coordinateSource = CoordinateSource.NONE,
    locationShared = false,
    warnings = emptyList(),
)

private fun noRestaurants() = RestaurantSuggestions(
    items = emptyList(),
    warnings = emptyList(),
    limitations = emptyList(),
)

private fun analysisOf() = VisionAnalysis(
    detected = DetectedObject(
        type = "coffee cup",
        name = "A latte",
        confidence = AnalysisConfidence.MEDIUM,
        alternatives = listOf("cappuccino"),
    ),
    description = "A cup of coffee on a table.",
    observations = listOf("cup", "table"),
    extractedText = "",
    uncertainty = AnalysisConfidence.LOW,
    limitations = emptyList(),
    imageFacts = mapOf("width" to "2048", "metadata_removed" to "true"),
    warnings = emptyList(),
    requestId = "req-1",
)
