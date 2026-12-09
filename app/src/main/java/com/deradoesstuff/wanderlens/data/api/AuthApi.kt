package com.deradoesstuff.wanderlens.data.api

import com.deradoesstuff.wanderlens.data.api.dto.AuthUserDto
import com.deradoesstuff.wanderlens.data.api.dto.ChangePasswordRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.LoginRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.MessageResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.RegisterRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.SessionResponseDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

/**
 * Retrofit contract for the `/api/v1/auth` endpoints (P10.1).
 *
 * Bound to the same WanderLens backend as [AiBackendApi] and nothing else: the bearer
 * token is added by an interceptor that is attached to this client only, so it can never
 * be sent to Geoapify, MapTiler or another host.
 */
interface AuthApi {

    @POST("api/v1/auth/register")
    suspend fun register(@Body body: RegisterRequestDto): Response<SessionResponseDto>

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: LoginRequestDto): Response<SessionResponseDto>

    /** Revokes the current session. The header comes from the interceptor. */
    @POST("api/v1/auth/logout")
    suspend fun logout(): Response<MessageResponseDto>

    /** Verifies the stored session is still valid server-side. */
    @GET("api/v1/auth/me")
    suspend fun me(): Response<AuthUserDto>

    /** Returns a replacement session; every other session is revoked. */
    @POST("api/v1/auth/change-password")
    suspend fun changePassword(@Body body: ChangePasswordRequestDto): Response<SessionResponseDto>
}
