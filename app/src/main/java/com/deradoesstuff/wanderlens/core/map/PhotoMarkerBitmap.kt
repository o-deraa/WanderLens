package com.deradoesstuff.wanderlens.core.map

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Turns a photo URL into a round map icon.
 *
 * MapLibre draws markers as bitmaps, so the circle is cut here rather than in Compose. The photo
 * is decoded downsampled ([sizePx] square) and the ring is drawn in the caller's colour; a failed
 * download returns null and the caller keeps its normal dot marker instead of losing the place.
 */
object PhotoMarkerBitmap {

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                // Wikimedia asks for a descriptive UA; nothing user-specific is sent.
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", USER_AGENT)
                        .build(),
                )
            }
            .build()
    }

    /** Decoded, masked, ringed icon. Null means "no usable photo". */
    suspend fun load(url: String, sizePx: Int, ringColor: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        val request = Request.Builder().url(url).build()
        runCatching {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val bytes = response.body?.bytes() ?: return@use null
                val decoded = decode(bytes, sizePx) ?: return@use null
                circle(decoded, sizePx, ringColor)
            }
        }.getOrNull()
    }

    private fun decode(bytes: ByteArray, sizePx: Int): Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        val options = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, sizePx)
        }
        return runCatching {
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()
    }

    private fun sampleSize(width: Int, target: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= target) sample *= 2
        return sample
    }

    /** Square centre-crop, then a circular mask with a two-pixel ring. */
    private fun circle(source: Bitmap, sizePx: Int, ringColor: Int): Bitmap {
        val size = sizePx.coerceAtLeast(16)
        val side = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(
            source,
            (source.width - side) / 2,
            (source.height - side) / 2,
            side,
            side,
        )
        val scaled = Bitmap.createScaledBitmap(square, size, size, true)

        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val radius = size / 2f
        canvas.drawCircle(radius, radius, radius, paint)

        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = ringColor
            style = Paint.Style.STROKE
            strokeWidth = size * 0.09f
        }
        canvas.drawCircle(radius, radius, radius - ring.strokeWidth / 2f, ring)
        return output
    }

    private const val USER_AGENT =
        "WanderLens/0.1 (Android; map marker photo; https://github.com/o-deraa/WanderLens)"
}
