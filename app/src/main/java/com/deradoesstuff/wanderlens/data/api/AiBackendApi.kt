package com.deradoesstuff.wanderlens.data.api

import com.deradoesstuff.wanderlens.data.api.dto.AiStatusDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.GroundedChatResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.HealthDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.RecommendationResponseDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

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

    companion object {
        /** Path prefix appended to the resolved base URL. */
        const val PATH_PREFIX = "api/v1/"
    }
}
