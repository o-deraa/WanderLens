package com.deradoesstuff.wanderlens.data.image

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.deradoesstuff.wanderlens.domain.model.ImageKind
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
import com.deradoesstuff.wanderlens.domain.repository.PlaceImageRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Caching rules for place images: a hit is served without a second lookup, and a **miss is
 * cached too** — otherwise every recomposition would re-ask Wikipedia for a place that has no
 * article, which is the traffic the bounded lookup exists to prevent.
 */
@RunWith(RobolectricTestRunner::class)
class PlaceImagesCacheTest {

    private class CountingRepository(
        private val answer: (String) -> PlaceImage?,
    ) : PlaceImageRepository {
        var calls = 0
        override suspend fun imageFor(placeId: String, name: String, city: String?): PlaceImage? {
            calls++
            return answer(placeId)
        }
    }

    private fun images(repo: PlaceImageRepository) = PlaceImages(
        ApplicationProvider.getApplicationContext<Context>(),
        repo,
    )

    @Test
    fun `a hit is looked up once`() = runTest {
        val repo = CountingRepository {
            PlaceImage(url = "https://x/y.jpg", placeId = it, kind = ImageKind.PLACE_PHOTO)
        }
        val cache = images(repo)
        repeat(3) { cache.imageFor("p1", "Borobudur") }
        assertEquals(1, repo.calls)
    }

    @Test
    fun `a miss is cached so a recomposition does not re-ask`() = runTest {
        val repo = CountingRepository { null }
        val cache = images(repo)
        repeat(3) { assertNull(cache.imageFor("p2", "Warkop Yani")) }
        assertEquals(1, repo.calls)
    }

    @Test
    fun `an empty url is treated as no image rather than an unusable success`() = runTest {
        // The sentinel used to cache misses must never leak out as a usable image.
        val repo = CountingRepository { PlaceImage(url = "") }
        val cache = images(repo)
        assertNull(cache.imageFor("p3", "Nowhere"))
    }

    @Test
    fun `different places are looked up independently`() = runTest {
        val repo = CountingRepository {
            PlaceImage(url = "https://x/$it.jpg", placeId = it, kind = ImageKind.PLACE_PHOTO)
        }
        val cache = images(repo)
        cache.imageFor("a", "A")
        cache.imageFor("b", "B")
        assertEquals(2, repo.calls)
    }
}
