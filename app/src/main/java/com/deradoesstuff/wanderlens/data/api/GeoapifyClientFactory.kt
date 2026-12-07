package com.deradoesstuff.wanderlens.data.api

import android.content.Context
import com.deradoesstuff.wanderlens.data.quota.QuotaTracker
import com.deradoesstuff.wanderlens.data.repository.GeoapifyPlaceRepository
import com.deradoesstuff.wanderlens.data.repository.GeoapifyRoutingRepository
import com.deradoesstuff.wanderlens.domain.repository.PlaceRepository
import com.deradoesstuff.wanderlens.domain.repository.RoutingRepository
import java.io.File
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * Factory that constructs [PlaceRepository] and [RoutingRepository] with OkHttp caching,
 * redacting interceptor and quota tracking.
 */
object GeoapifyClientFactory {

    fun createPlaceRepository(context: Context, apiKey: String): PlaceRepository? {
        if (apiKey.isBlank()) return null

        val cacheDir = File(context.cacheDir, "geoapify_cache")
        val cache = Cache(cacheDir, 5 * 1024 * 1024L) // 5 MB HTTP cache

        val okHttpClient = OkHttpClient.Builder()
            .cache(cache)
            .addInterceptor(RedactingLoggingInterceptor())
            .build()

        val json = Json { ignoreUnknownKeys = true }

        val retrofit = Retrofit.Builder()
            .baseUrl(GeoapifyApi.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

        val api = retrofit.create(GeoapifyApi::class.java)
        val quotaTracker = QuotaTracker(context.applicationContext)

        return GeoapifyPlaceRepository(api = api, apiKey = apiKey, quotaTracker = quotaTracker)
    }

    fun createRoutingRepository(context: Context, apiKey: String): RoutingRepository? {
        if (apiKey.isBlank()) return null

        val cacheDir = File(context.cacheDir, "geoapify_cache")
        val cache = Cache(cacheDir, 5 * 1024 * 1024L)

        val okHttpClient = OkHttpClient.Builder()
            .cache(cache)
            .addInterceptor(RedactingLoggingInterceptor())
            .build()

        val json = Json { ignoreUnknownKeys = true }

        val retrofit = Retrofit.Builder()
            .baseUrl(GeoapifyApi.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

        val api = retrofit.create(GeoapifyApi::class.java)
        val quotaTracker = QuotaTracker(context.applicationContext)

        return GeoapifyRoutingRepository(api = api, apiKey = apiKey, quotaTracker = quotaTracker)
    }
}
