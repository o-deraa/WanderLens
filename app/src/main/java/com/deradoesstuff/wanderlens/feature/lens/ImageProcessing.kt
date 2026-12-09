package com.deradoesstuff.wanderlens.feature.lens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Image preprocessing for Travel Lens (P6.2).
 *
 * The whole file answers one question honestly: *what exactly is uploaded?* Every step is
 * bounded, and the output carries no EXIF, GPS or ICC data at all, because a fresh bitmap
 * re-encoded to JPEG starts with none.
 *
 * The pure geometry helpers ([inSampleSize], [targetSize]) are separated from the Android
 * calls so the sizing rules are testable without a device.
 */
object ImageProcessing {

    /** Longest edge after resize. Matches the server's expectation and keeps tokens sane. */
    const val MAX_EDGE_PX = 2048

    /** Hard ceiling for the processed file. Re-compressed below it if necessary. */
    const val MAX_PROCESSED_BYTES = 2 * 1024 * 1024

    /** Starting JPEG quality. Lowered only while the result still exceeds the ceiling. */
    const val START_QUALITY = 85

    /** Quality floor: below this the image stops being useful to the model. */
    const val MIN_QUALITY = 55

    /**
     * Power-of-two subsample factor so decoding never allocates the full-resolution bitmap.
     *
     * Decoding a 12 MP photo at full size is ~48 MB before any resizing; sampling at 2 or 4
     * keeps that bounded with no visible loss once the longest edge is capped at 2048.
     */
    fun inSampleSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE_PX): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (max(width, height) / (sample * 2) >= maxEdge) {
            sample *= 2
        }
        return sample
    }

    /** Target size preserving aspect ratio, longest edge at most [maxEdge]. */
    fun targetSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE_PX): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val longest = max(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toFloat() / longest
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /**
     * What an EXIF orientation means, expressed without touching `android.graphics`.
     *
     * Keeping this pure is what lets the orientation rules be unit-tested on a plain JVM;
     * [orientationMatrix] only turns the result into a Matrix.
     */
    data class ExifTransform(val rotationDegrees: Int, val mirrored: Boolean)

    fun exifTransform(orientation: Int): ExifTransform? = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> ExifTransform(90, mirrored = false)
        ExifInterface.ORIENTATION_ROTATE_180 -> ExifTransform(180, mirrored = false)
        ExifInterface.ORIENTATION_ROTATE_270 -> ExifTransform(270, mirrored = false)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransform(0, mirrored = true)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifTransform(180, mirrored = true)
        ExifInterface.ORIENTATION_TRANSPOSE -> ExifTransform(90, mirrored = true)
        ExifInterface.ORIENTATION_TRANSVERSE -> ExifTransform(270, mirrored = true)
        else -> null
    }

    /**
     * Rotation/mirroring matrix for an EXIF orientation, or null when none is needed.
     *
     * Camera sensors and galleries disagree about "up", so this is applied before resizing;
     * otherwise the server receives a sideways image and text in it becomes unreadable.
     */
    fun orientationMatrix(orientation: Int): Matrix? {
        val transform = exifTransform(orientation) ?: return null
        val matrix = Matrix()
        // Rotation first, then the mirror: that is the order EXIF defines for the
        // transpose/transverse cases.
        if (transform.rotationDegrees != 0) matrix.postRotate(transform.rotationDegrees.toFloat())
        if (transform.mirrored) matrix.postScale(-1f, 1f)
        return matrix
    }

    /**
     * Decode, orient, resize and re-encode [source] into app-private [destination].
     *
     * Returns the processed file, or null when the source cannot be decoded or cannot be
     * brought under the byte ceiling. Runs off the main thread by contract: the caller
     * invokes it on `Dispatchers.IO`.
     */
    fun process(source: File, destination: File): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = inSampleSize(bounds.outWidth, bounds.outHeight)
            // No density scaling: the pixel size we compute must be the size we get.
            inScaled = false
        }
        val decoded = BitmapFactory.decodeFile(source.absolutePath, decodeOptions) ?: return null

        // Orientation is read from the source before the bitmap is re-encoded.
        val orientation = runCatching {
            ExifInterface(source.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val oriented = applyOrientation(decoded, orientation)
        val (targetW, targetH) = targetSize(oriented.width, oriented.height)
        val resized = if (oriented.width != targetW || oriented.height != targetH) {
            oriented.scale(targetW, targetH, filter = true)
        } else {
            oriented
        }

        try {
            var quality = START_QUALITY
            var bytes = compress(resized, quality)
            while (bytes.size > MAX_PROCESSED_BYTES && quality > MIN_QUALITY) {
                quality -= 10
                bytes = compress(resized, quality)
            }
            if (bytes.size > MAX_PROCESSED_BYTES) return null
            destination.outputStream().use { it.write(bytes) }
            return destination
        } finally {
            // Recycle explicitly: a 2048 px bitmap is 16 MB and these are short-lived.
            if (resized !== oriented && !oriented.isRecycled) oriented.recycle()
            if (decoded !== oriented && !decoded.isRecycled) decoded.recycle()
            if (!resized.isRecycled) resized.recycle()
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = orientationMatrix(orientation) ?: return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** JPEG bytes at [quality]. A fresh compress writes no EXIF, GPS or ICC profile. */
    private fun compress(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }
}
