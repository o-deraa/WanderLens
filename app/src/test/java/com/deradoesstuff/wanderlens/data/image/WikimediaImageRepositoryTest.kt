package com.deradoesstuff.wanderlens.data.image

import com.deradoesstuff.wanderlens.domain.model.ImageKind
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Image resolution rules: only a real article photo becomes a [com.deradoesstuff.wanderlens.domain.model.PlaceImage],
 * a disambiguation page yields nothing, and a blank name makes no request at all.
 */
class WikimediaImageRepositoryTest {

    private val repository = WikimediaImageRepository(OkHttpClient(), language = "en")
    private val json = Json { ignoreUnknownKeys = true }

    private fun parse(payload: String) = repository.parse(json.parseToJsonElement(payload).jsonObject)

    @Test
    fun `blank name never requests an image`() = runTest {
        assertNull(repository.imageFor("id", "   ", null))
    }

    @Test
    fun `a real article keeps the original photo and its attribution`() {
        val image = parse(
            """{"type":"standard","title":"Borobudur",
               "thumbnail":{"source":"https://upload.wikimedia.org/t.jpg"},
               "originalimage":{"source":"https://upload.wikimedia.org/o.jpg"}}""",
        )
        assertNotNull(image)
        assertEquals("https://upload.wikimedia.org/o.jpg", image!!.url)
        assertEquals("https://upload.wikimedia.org/t.jpg", image.thumbnailUrl)
        assertTrue(image.attribution.contains("Borobudur"))
        // A real article photo is evidence; a representative image would not be.
        assertEquals(ImageKind.PLACE_PHOTO, image.kind)
    }

    @Test
    fun `a disambiguation page yields no image`() {
        assertNull(parse("""{"type":"disambiguation","title":"Surabaya"}"""))
    }

    @Test
    fun `a summary without a thumbnail yields no image`() {
        assertNull(parse("""{"type":"standard","title":"Nowhere"}"""))
    }

    @Test
    fun `only the thumbnail becomes the map marker url`() {
        val image = parse(
            """{"type":"standard","title":"Rawon",
               "thumbnail":{"source":"https://upload.wikimedia.org/small.jpg"}}""",
        )
        assertNotNull(image)
        assertEquals("https://upload.wikimedia.org/small.jpg", image!!.thumbnailUrl)
    }

    @Test
    fun `android's legacy indonesian code resolves to a real wiki host`() {
        // Android reports id-ID as "in", and in.wikipedia.org does not exist. This mapping is
        // what stopped every image from loading on an Indonesian device.
        assertEquals("id", wikiLanguage("in"))
        assertEquals("id", wikiLanguage("id"))
        assertEquals("id", wikiLanguage("in-ID"))
        assertEquals("en", wikiLanguage("en"))
        assertEquals("en", wikiLanguage(""))
    }

    @Test
    fun `a representative image is labelled as an illustration`() {
        assertEquals("illustration", ImageKind.REPRESENTATIVE.label)
        assertEquals("photo", ImageKind.PLACE_PHOTO.label)
    }
}
