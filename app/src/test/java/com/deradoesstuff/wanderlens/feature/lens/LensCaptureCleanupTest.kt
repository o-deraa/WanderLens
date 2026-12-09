package com.deradoesstuff.wanderlens.feature.lens

import android.net.Uri
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.AiStatus
import com.deradoesstuff.wanderlens.domain.model.FollowUpAnswer
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.GroundedAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideAnswer
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.RecommendationResult
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.model.TourGuide
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import com.deradoesstuff.wanderlens.domain.repository.AiRepository
import com.deradoesstuff.wanderlens.feature.planner.MainDispatcherRule
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LensCaptureCleanupTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val directory = File(System.getProperty("java.io.tmpdir"), "lens_cleanup_${System.nanoTime()}")

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    @Test
    fun `onImageSelected deletes rawCaptureFile and discard resets stage while processing`() = runTest {
        directory.mkdirs()
        val rawFile = File(directory, "raw_cam.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val gate = CountDownLatch(1)
        val deleted = CountDownLatch(1)
        val store = object : LensImageStore(
            directory,
            openSource = {
                gate.await(1, TimeUnit.SECONDS)
                null
            },
        ) {
            override fun delete(file: File?) {
                super.delete(file)
                if (file == rawFile) deleted.countDown()
            }
        }
        val vm = LensViewModel(repository = NoopAiRepository(), imageStore = store)

        vm.onImageSelected(Uri.fromFile(rawFile), rawCaptureFile = rawFile)
        vm.discard()
        gate.countDown()
        val deadline = System.currentTimeMillis() + 2_000L
        while (deleted.count > 0 && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            Thread.sleep(10)
        }
        assertEquals("raw capture file delete should be invoked", 0L, deleted.count)
        advanceUntilIdle()

        assertFalse("raw capture file must be deleted", rawFile.exists())
        assertEquals(LensStage.CAMERA, vm.state.value.stage)
    }

    private class NoopAiRepository : AiRepository {
        override suspend fun resolveBackend(): String = "http://127.0.0.1:8000/"
        override suspend fun isReachable(): Boolean = true
        override suspend fun status(): AiResult<AiStatus> = AiResult.Success(AiStatus(available = true))
        override suspend fun groundedChat(
            prompt: String,
            history: List<AiMessage>,
            location: GeoPoint?,
            locationLabel: String?,
            knownPlaces: List<VerifiedPlace>,
        ): AiResult<GroundedAnswer> = AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun chat(prompt: String, history: List<AiMessage>): AiResult<String> =
            AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun recommendations(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            transport: String?,
            maxResults: Int,
        ): AiResult<RecommendationResult> = AiResult.Failure(AiError.Unavailable("unused"))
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
        ): AiResult<Itinerary> = AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun analyzeImage(
            image: File,
            question: String?,
            mode: String,
            targetLanguage: String?,
        ): AiResult<VisionAnalysis> = AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun visionFollowUp(
            image: File,
            question: String,
            mode: String,
            history: List<AiMessage>,
        ): AiResult<FollowUpAnswer> = AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun matchLandmark(
            name: String,
            alternatives: List<String>,
            location: GeoPoint?,
            locationLabel: String?,
        ): AiResult<LandmarkMatch> = AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun nearbyRestaurants(
            prompt: String,
            location: GeoPoint?,
            locationLabel: String?,
            maxResults: Int,
        ): AiResult<RestaurantSuggestions> = AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun generateGuide(
            destination: GuideDestination,
            language: String,
            depth: GuideDepth,
            interests: List<GuideInterest>,
            location: GeoPoint?,
            locationLabel: String?,
            stops: List<String>,
        ): AiResult<TourGuide> = AiResult.Failure(AiError.Unavailable("unused"))
        override suspend fun guideFollowUp(
            destination: GuideDestination,
            question: String,
            language: String,
            depth: GuideDepth,
            interests: List<GuideInterest>,
            history: List<AiMessage>,
        ): AiResult<GuideAnswer> = AiResult.Failure(AiError.Unavailable("unused"))
    }
}
