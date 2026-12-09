package com.deradoesstuff.wanderlens.data.api

import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * Builds the [AuthApi] client.
 *
 * Two deliberate properties:
 *
 * * **The bearer token is attached here and nowhere else.** This OkHttp instance is used
 *   only for the WanderLens backend, so a token cannot leak into a Geoapify or MapTiler
 *   request — those use their own clients.
 * * **The token is never logged.** The interceptor only reads it; no logging interceptor is
 *   installed on this client.
 */
object AuthClientFactory {

    private const val CONNECT_TIMEOUT_SECONDS = 10L
    private const val READ_TIMEOUT_SECONDS = 30L

    private val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    fun create(baseUrl: String, tokenProvider: () -> String?): AuthApi =
        Retrofit.Builder()
            .baseUrl(AiBackendEndpoints.normalize(baseUrl))
            .client(httpClient(tokenProvider))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(AuthApi::class.java)

    fun httpClient(tokenProvider: () -> String?): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            // The backend defines its own retry policy; never double-submit a login.
            .retryOnConnectionFailure(false)
            .addInterceptor(BearerInterceptor(tokenProvider))
            .build()

    /** Adds `Authorization: Bearer <token>` when a session exists. */
    class BearerInterceptor(private val tokenProvider: () -> String?) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val token = tokenProvider()
            val request = if (token.isNullOrBlank()) {
                chain.request()
            } else {
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $token")
                    .build()
            }
            return chain.proceed(request)
        }
    }
}
