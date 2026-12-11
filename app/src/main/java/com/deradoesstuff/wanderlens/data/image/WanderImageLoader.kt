package com.deradoesstuff.wanderlens.data.image

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient

/**
 * Builds the app's single Coil loader.
 *
 * It exists for one concrete reason: Wikimedia answers **403** to requests whose User-Agent does
 * not identify the client, and Coil's default agent is generic. Their policy requires a
 * descriptive agent, so one is added here instead of per request. Memory and disk caches are
 * declared explicitly so a thumbnail is decoded once and reused.
 *
 * Nothing user-specific is sent: the agent names the app and a URL, nothing else.
 */
internal object WanderImageLoader {

    private var installed = false

    /** Idempotent: called from the Activity, before any composable asks for an image. */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        coil.Coil.setImageLoader(
            ImageLoader.Builder(app)
                .okHttpClient {
                    OkHttpClient.Builder()
                        .addInterceptor { chain ->
                            chain.proceed(
                                chain.request().newBuilder()
                                    .header("User-Agent", USER_AGENT)
                                    .build(),
                            )
                        }
                        .build()
                }
                .memoryCache {
                    MemoryCache.Builder(app).maxSizePercent(0.15).build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(app.cacheDir.resolve("image_cache"))
                        .build()
                }
                .crossfade(true)
                .build(),
        )
    }

    /**
     * Wikimedia's User-Agent policy needs a descriptive agent with a real URL. A generic or empty
     * agent is refused with HTTP 403, which is what made every image fail silently.
     */
    private const val USER_AGENT =
        "WanderLens/0.1 (Android; destination photos; https://github.com/o-deraa/WanderLens)"
}
