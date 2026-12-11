package com.deradoesstuff.wanderlens.feature.lens

import android.content.Context
import android.net.Uri
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Temporary, app-private image storage for Travel Lens (P6.2).
 *
 * Not a cache in the sharing sense: nothing is shared with other apps, nothing is retained
 * after analysis, and `cacheDir/lens` is used because the OS may reclaim it under pressure —
 * the correct failure mode for a photo the user can simply take again.
 *
 * The directory is injected rather than created from a `Context`, so the cleanup rules are
 * testable on a plain JVM.
 */
open class LensImageStore(
    private val directory: File,
    /** Opens an input stream for a picked/captured Uri. Unused by tests. */
    private val openSource: (Uri) -> java.io.InputStream? = { null },
) {

    private fun dir(): File = directory.apply { if (!exists()) mkdirs() }

    /** Copy [source] into private storage, process it, and return only the processed file. */
    suspend fun process(source: Uri): File? = withContext(Dispatchers.IO) {
        val raw = File.createTempFile("raw_", ".bin", dir())
        try {
            val stream = openSource(source) ?: return@withContext null
            stream.use { input -> raw.outputStream().use { input.copyTo(it) } }

            val processed = File.createTempFile("lens_", ".jpg", dir())
            val result = ImageProcessing.process(raw, processed)
            if (result == null) processed.delete()
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A picked file can disappear between selection and read; that is not a crash.
            null
        } finally {
            // The original never outlives processing: only the sanitised copy is kept.
            raw.delete()
        }
    }

    /**
     * Remove one image.
     *
     * Synchronous on purpose: it is a single small unlink, and one caller is `onCleared`,
     * where launching a coroutine would be the bug rather than the fix.
     */
    open fun delete(file: File?) {
        file?.takeIf { it.exists() }?.delete()
    }

    /**
     * Delete images older than [maxAgeMillis].
     *
     * Covers the case where the user backgrounds the app mid-capture: the file would
     * otherwise sit in the cache indefinitely. Run once when Lens opens.
     */
    suspend fun purgeExpired(maxAgeMillis: Long = MAX_AGE_MILLIS): Int =
        withContext(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - maxAgeMillis
            dir().listFiles()
                ?.count { it.isFile && it.lastModified() < cutoff && it.delete() }
                ?: 0
        }

    companion object {
        const val DIRECTORY = "lens"

        /** One hour is far longer than any capture-to-analysis flow. */
        const val MAX_AGE_MILLIS = 60 * 60 * 1000L

        /** Production constructor: the app's private cache directory. */
        fun forContext(context: Context): LensImageStore = LensImageStore(
            directory = File(context.cacheDir, DIRECTORY),
            openSource = { uri -> context.contentResolver.openInputStream(uri) },
        )
    }
}
