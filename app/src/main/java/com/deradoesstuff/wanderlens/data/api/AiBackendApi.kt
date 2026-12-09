package com.deradoesstuff.wanderlens.data.api

import com.deradoesstuff.wanderlens.data.api.dto.AiStatusDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideFollowUpRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideFollowUpResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideGenerationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GuideResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.PhotoValidationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestGenerationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.QuestGenerationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.HealthDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.JournalSummaryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.JournalSummaryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.LandmarkMatchRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.LandmarkMatchResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.NearbyRestaurantRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.NearbyRestaurantResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.VisionAnalysisResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.VisionFollowUpResponseDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

/**
 * Retrofit contract for the local WanderLens AI backend.
 *
 * The base URL is runtime-selected (see [AiBackendEndpoints]) because emulators reach the host at
 * `10.0.2.2` while physical devices use `adb reverse` with `127.0.0.1`.
 *
 * No provider credential is ever sent from the app: the backend owns Gemini/Groq keys entirely.
 */
interface AiBackendApi {

    @GET("api/v1/health")
    suspend fun health(): Response<HealthDto>

    @GET("api/v1/ai/status")
    suspend fun status(): Response<AiStatusDto>

    @POST("api/v1/ai/chat")
    suspend fun chat(@Body body: ChatRequestDto): Response<ChatResponseDto>

    @POST("api/v1/ai/grounded")
    suspend fun grounded(@Body body: GroundedChatRequestDto): Response<GroundedChatResponseDto>

    @POST("api/v1/ai/recommendations")
    suspend fun recommendations(
        @Body body: RecommendationRequestDto,
    ): Response<RecommendationResponseDto>

    @POST("api/v1/ai/itinerary")
    suspend fun itinerary(@Body body: ItineraryRequestDto): Response<ItineraryResponseDto>

    /**
     * Travel Lens: analyse one processed image.
     *
     * Multipart because the image is binary and the small metadata fields travel with it. The
     * image is uploaded only when the user explicitly taps Analyze.
     */
    @Multipart
    @POST("api/v1/ai/vision/analyze")
    suspend fun analyzeImage(
        @Part image: MultipartBody.Part,
        @Part("question") question: RequestBody?,
        @Part("mode") mode: RequestBody,
        /** Only for `translate`; ignored by the other modes. */
        @Part("target_language") targetLanguage: RequestBody?,
    ): Response<VisionAnalysisResponseDto>

    /**
     * P6.7: one question about the current image.
     *
     * The image is re-uploaded per question rather than cached server-side, so nothing is
     * retained and a session cannot leak into another one.
     */
    @Multipart
    @POST("api/v1/ai/vision/follow-up")
    suspend fun visionFollowUp(
        @Part("image") image: RequestBody,
        @Part("question") question: RequestBody,
        @Part("mode") mode: RequestBody,
        @Part("history") history: RequestBody?,
    ): Response<VisionFollowUpResponseDto>

    /** P6.4: resolve a landmark name against provider records (no model call). */
    @POST("api/v1/ai/vision/landmark/match")
    suspend fun matchLandmark(
        @Body body: LandmarkMatchRequestDto,
    ): Response<LandmarkMatchResponseDto>

    /** P6.5: restaurants that may be relevant to a dish (reuses Smart Explore). */
    @POST("api/v1/ai/vision/restaurants")
    suspend fun nearbyRestaurants(
        @Body body: NearbyRestaurantRequestDto,
    ): Response<NearbyRestaurantResponseDto>

    /** P7.0: generate a narrated guide for one destination. */
    @POST("api/v1/ai/guide/generate")
    suspend fun guideGenerate(
        @Body body: GuideGenerationRequestDto,
    ): Response<GuideResponseDto>

    /** P7.4: one question about the destination the guide describes. */
    @POST("api/v1/ai/guide/follow-up")
    suspend fun guideFollowUp(
        @Body body: GuideFollowUpRequestDto,
    ): Response<GuideFollowUpResponseDto>

    /** P8.1: generate safe travel quests for Adventure Mode. */
    @POST("api/v1/ai/quests/generate")
    suspend fun questGenerate(
        @Body body: QuestGenerationRequestDto,
    ): Response<QuestGenerationResponseDto>

    /** P8.3: validate one photo against one quest objective. */
    @Multipart
    @POST("api/v1/ai/quests/validate-photo")
    suspend fun questValidatePhoto(
        @Part image: MultipartBody.Part,
        @Part("objective") objective: RequestBody,
    ): Response<PhotoValidationResponseDto>

    /** P9.5: summarise the user's own journal entry. The server owns the instruction. */
    @POST("api/v1/ai/journal/summarise")
    suspend fun journalSummarise(
        @Body body: JournalSummaryRequestDto,
    ): Response<JournalSummaryResponseDto>

    companion object {
        /** Path prefix appended to the resolved base URL. */
        const val PATH_PREFIX = "api/v1/"
    }
}
