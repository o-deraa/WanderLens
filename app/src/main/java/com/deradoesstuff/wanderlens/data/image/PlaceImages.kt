package com.deradoesstuff.wanderlens.data.image

import android.content.Context
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
import com.deradoesstuff.wanderlens.domain.repository.PlaceImageRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

/**
 * One image resolver for the whole app.
 *
 * Screens each remember() this, so the process keeps a single [WikimediaImageRepository] and its
 * lookup cache. That is what stops Explore, the quest board and the collection from repeating the
 * same Wikipedia request for the same place.
 *
 * Nothing here is trusted for identity: [imageFor] returns null when no article backs the name,
 * and the caller draws a placeholder rather than a guessed photo.
 */
class PlaceImages(
    context: Context,
    private val repository: PlaceImageRepository = WikimediaImageRepository(
        OkHttpClient(),
        // Android reports Indonesian as the legacy code `in`; the repository maps it to `id`.
        language = context.resources.configuration.locales[0].language.ifBlank { "en" },
    ),
) {

    /**
     * Null is a real answer ("no image"), and a ConcurrentHashMap cannot hold it, so the miss is
     * cached as a sentinel. Without this, every missing photo would be re-requested on each
     * recomposition.
     */
    private val cache = ConcurrentHashMap<String, PlaceImage>()
    private val lock = Mutex()

    suspend fun imageFor(placeId: String, name: String, city: String? = null): PlaceImage? {
        val key = placeId.ifBlank { name.lowercase() }
        cache[key]?.let { return it.takeIf { it.isUsable } }
        lock.withLock {
            cache[key]?.let { return it.takeIf { it.isUsable } }
            val image = repository.imageFor(placeId, name, city) ?: MISS
            cache[key] = image
            return image.takeIf { it.isUsable }
        }
    }

    private companion object {
        /** Stand-in for "looked up, nothing found". Never usable, so it is returned as null. */
        val MISS = PlaceImage(url = "")
    }
}
