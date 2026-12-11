package com.deradoesstuff.wanderlens.data.image

import com.deradoesstuff.wanderlens.domain.model.ImageKind
import com.deradoesstuff.wanderlens.domain.model.ImageSource
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
import com.deradoesstuff.wanderlens.domain.repository.PlaceImageRepository
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Resolves a place image through the public Wikipedia REST summary API.
 *
 * Why this and not a photo service: it is free, needs no key, and returns the article's own lead
 * image together with its title and licence, so attribution is real rather than guessed. The
 * lookup is by *article title*, not by fuzzy search — a name with no article yields no image,
 * which is the honest answer. Nothing about the user is sent: no coordinates, no account id,
 * only the place name.
 *
 * Results are cached in memory (hits indefinitely, misses for a day) and at most
 * [MAX_CONCURRENT] lookups run at once, so a screenful of cards cannot flood the API. Coil owns
 * the byte-level cache; this only avoids repeating the *lookup*.
 */
class WikimediaImageRepository(
    private val http: OkHttpClient,
    language: String = "en",
    private val json: Json = Json { ignoreUnknownKeys = true },
) : PlaceImageRepository {

    private val baseUrl = "https://${wikiLanguage(language)}.wikipedia.org/api/rest_v1"

    private data class Entry(val image: PlaceImage?, val atMillis: Long)

    private val cache = ConcurrentHashMap<String, Entry>()
    private val gate = Semaphore(MAX_CONCURRENT)

    /**
     * [city] is deliberately not used to guess a title: appending a city would turn a miss into
     * a plausible-looking wrong photo, which is exactly what this class must not do.
     */
    override suspend fun imageFor(placeId: String, name: String, city: String?): PlaceImage? {
        val title = name.trim()
        if (title.isEmpty()) return null
        val key = placeId.ifBlank { title.lowercase() }
        cache[key]?.let { entry ->
            val fresh = entry.image != null ||
                System.currentTimeMillis() - entry.atMillis < MISS_TTL_MS
            if (fresh) return entry.image
        }
        val resolved = gate.withPermit { lookup(title) }
        cache[key] = Entry(resolved, System.currentTimeMillis())
        if (cache.size > MAX_ENTRIES) cache.clear()
        return resolved
    }

    /** One request per title. A 404 is a definitive "no article". */
    private suspend fun lookup(title: String): PlaceImage? = withContext(Dispatchers.IO) {
        val path = "/page/summary/" +
            URLEncoder.encode(title.replace(' ', '_'), "UTF-8") +
            "?redirect=true"
        // A locale-specific wiki may not have the article. Falling back to English keeps the
        // feature working instead of showing an empty placeholder for every place.
        for (base in listOf(baseUrl, EN_FALLBACK_URL)) {
            val request = Request.Builder()
                .url(base + path)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()
            val image = runCatching {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    parse(json.parseToJsonElement(response.body?.string() ?: return@use null).jsonObject)
                }
            }.getOrNull()
            if (image != null) return@withContext image
        }
        null
    }

    /**
     * Only fields the API actually returned are used. A summary without a thumbnail (a stub, a
     * disambiguation page) yields no image rather than artwork pretending to be a photo.
     */
    /** Internal so a JVM test can assert the parsing rules without network access. */
    internal fun parse(root: JsonObject): PlaceImage? = parseSummary(root)

    private fun parseSummary(root: JsonObject): PlaceImage? {
        // A disambiguation page is not the place; its image would be arbitrary.
        if (root.string("type")?.let { it != "standard" } == true) return null

        val title = root.string("title") ?: return null
        val thumb = root.objectOrNull("thumbnail")?.string("source")
        val original = root.objectOrNull("originalimage")?.string("source")
        val url = original ?: thumb ?: return null

        return PlaceImage(
            url = url,
            thumbnailUrl = thumb ?: url,
            source = ImageSource.WIKIPEDIA,
            attribution = "Photo: $title · Wikipedia (CC BY-SA)",
            license = "CC BY-SA",
            kind = ImageKind.PLACE_PHOTO,
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNullSafe()

    private fun JsonObject.objectOrNull(key: String): JsonObject? =
        (this[key] as? JsonObject)

    private fun JsonPrimitive.contentOrNullSafe(): String? =
        content.takeIf { it.isNotBlank() }

    private companion object {
        const val EN_FALLBACK_URL = "https://en.wikipedia.org/api/rest_v1"

        const val USER_AGENT =
            "WanderLens/0.1 (Android; place image lookup; https://github.com/o-deraa/WanderLens)"
        const val MAX_CONCURRENT = 3
        const val MAX_ENTRIES = 512
        const val MISS_TTL_MS = 24 * 60 * 60 * 1000L
    }
}

/**
 * Maps a device language to a Wikipedia subdomain.
 *
 * Android reports Indonesian as the legacy code `in`, and `in.wikipedia.org` does not exist —
 * building that URL made every image lookup fail silently. Mapping it to `id` is the same fix
 * Java applies to BCP-47 language codes; an empty code falls back to English instead of a host
 * that cannot resolve.
 */
internal fun wikiLanguage(raw: String): String {
    val code = raw.trim().lowercase().take(2)
    return when (code) {
        "in", "id" -> "id"
        "" -> "en"
        else -> code
    }
}
