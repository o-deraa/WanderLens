package com.deradoesstuff.wanderlens.data.api

import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * Builds Retrofit clients for the local AI backend.
 *
 * A new [AiBackendApi] is created per base URL because Retrofit binds the base URL at build time.
 * The shared [OkHttpClient] is reused so connections are pooled across host switches.
 *
 * Timeouts are generous compared with the Geoapify layer: a grounded answer may make several
 * provider round-trips plus geospatial tool calls, and the backend enforces its own deadlines.
 */
object AiBackendClientFactory {

    private const val CONNECT_TIMEOUT_SECONDS = 5L
    private const val READ_TIMEOUT_SECONDS = 90L
    private const val PROBE_TIMEOUT_SECONDS = 3L

    /** Shared JSON settings: tolerate new backend fields and never emit explicit nulls. */
    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    /** Client for real requests. */
    fun httpClient(): OkHttpClient = baseBuilder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .addInterceptor(RedactingLoggingInterceptor())
        .build()

    /** Short-timeout client used only for the startup `/health` probe. */
    fun probeClient(): OkHttpClient = baseBuilder()
        .connectTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private fun baseBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
        // The backend sets its own retry policy; transport-level retries would double-count quota.
        .retryOnConnectionFailure(false)

    /** Retrofit service bound to [baseUrl] (must be normalized, ending in `/`). */
    fun create(
        baseUrl: String,
        client: OkHttpClient = httpClient(),
    ): AiBackendApi = Retrofit.Builder()
        .baseUrl(AiBackendEndpoints.normalize(baseUrl))
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(AiBackendApi::class.java)
}
