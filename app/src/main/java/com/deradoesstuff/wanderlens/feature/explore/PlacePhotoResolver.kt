package com.deradoesstuff.wanderlens.feature.explore

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.R
import com.deradoesstuff.wanderlens.core.designsystem.rememberTactileFeedback
import com.deradoesstuff.wanderlens.core.designsystem.tactilePress
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches real place photos on demand from Wikipedia (en/id) and Wikimedia Commons without
 * requiring an API key, with in-memory URL + bitmap caching so scrolling stays smooth.
 */
internal object PlacePhotoFetcher {
    private const val USER_AGENT = "WanderLensAndroid/0.1 (https://github.com/o-deraa/WanderLens)"
    private const val MAX_EDGE_PX = 800

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    /** Maps place key -> resolved image URL (or empty string if none found). */
    private val urlCache = ConcurrentHashMap<String, String>()

    /** Bounded bitmap cache so list scrolling never re-decodes or OOMs. */
    private val bitmapCache = object : LruCache<String, ImageBitmap>(48) {}

    suspend fun fetchBitmap(place: Place): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = place.id.ifBlank { "${place.displayTitle}:${place.point.latitude}:${place.point.longitude}" }
        synchronized(bitmapCache) { bitmapCache.get(key) }?.let { return@withContext it }

        val url = resolveUrl(key, place) ?: return@withContext null
        val bitmap = downloadBitmap(url) ?: return@withContext null
        synchronized(bitmapCache) { bitmapCache.put(key, bitmap) }
        bitmap
    }

    private fun resolveUrl(key: String, place: Place): String? {
        urlCache[key]?.let { cached -> return cached.ifEmpty { null } }

        val title = place.displayTitle.trim()
        val city = place.city?.trim().orEmpty()
        val query = if (city.isNotBlank() && !title.contains(city, ignoreCase = true)) {
            "$title $city"
        } else {
            title
        }

        val resolved = searchWikipediaImage("id", query)
            ?: searchWikipediaImage("en", query)
            ?: searchCommonsImage(query)
            ?: if (query != title) searchCommonsImage(title) else null
            ?: geoSearchWikipediaImage("id", place.point.latitude, place.point.longitude)
            ?: geoSearchWikipediaImage("en", place.point.latitude, place.point.longitude)

        urlCache[key] = resolved.orEmpty()
        return resolved
    }

    private fun searchWikipediaImage(lang: String, query: String): String? {
        if (query.isBlank()) return null
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://$lang.wikipedia.org/w/api.php" +
            "?action=query&generator=search&gsrsearch=$encoded&gsrlimit=3" +
            "&prop=pageimages&piprop=thumbnail&pithumbsize=640&format=json"
        return extractPageImageUrl(getJson(url))
    }

    private fun geoSearchWikipediaImage(lang: String, lat: Double, lon: Double): String? {
        val url = "https://$lang.wikipedia.org/w/api.php" +
            "?action=query&generator=geosearch&ggscoord=$lat|$lon&ggsradius=350&ggslimit=3" +
            "&prop=pageimages&piprop=thumbnail&pithumbsize=640&format=json"
        return extractPageImageUrl(getJson(url))
    }

    private fun searchCommonsImage(query: String): String? {
        if (query.isBlank()) return null
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php" +
            "?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=4" +
            "&prop=imageinfo&iiprop=url|mime&iiurlwidth=640&format=json"
        val body = getJson(url) ?: return null
        return runCatching {
            val pages = json.parseToJsonElement(body).jsonObject["query"]
                ?.jsonObject?.get("pages")?.jsonObject ?: return null
            pages.values.firstNotNullOfOrNull { entry ->
                val info = entry.jsonObject["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?: return@firstNotNullOfOrNull null
                val mime = info["mime"]?.jsonPrimitive?.content.orEmpty()
                if (!mime.startsWith("image/") || mime.contains("svg")) {
                    return@firstNotNullOfOrNull null
                }
                info["thumburl"]?.jsonPrimitive?.content
                    ?: info["url"]?.jsonPrimitive?.content
            }
        }.getOrNull()
    }

    private fun extractPageImageUrl(body: String?): String? {
        if (body == null) return null
        return runCatching {
            val pages = json.parseToJsonElement(body).jsonObject["query"]
                ?.jsonObject?.get("pages")?.jsonObject ?: return null
            pages.values.firstNotNullOfOrNull { entry ->
                entry.jsonObject["thumbnail"]?.jsonObject?.get("source")?.jsonPrimitive?.content
            }
        }.getOrNull()
    }

    private fun getJson(url: String): String? = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun downloadBitmap(url: String): ImageBitmap? = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / (sample * 2) >= MAX_EDGE_PX) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/** Local fallback drawable used only when no Wikimedia/Wikipedia photo exists for a place. */
@DrawableRes
internal fun placePhotoRes(place: Place): Int {
    val name = place.displayTitle.lowercase()
    return when {
        listOf("sampoerna", "museum", "heritage", "monumen", "tugu", "masjid", "gereja", "colonial")
            .any { it in name } -> R.drawable.place_sampoerna
        listOf("rawon", "warung", "kopi", "cafe", "resto", "soto", "bakso", "kuliner", "food", "coffee", "es krim")
            .any { it in name } -> R.drawable.place_rawon
        listOf("kampung", "maspati", "taman", "alun", "park", "pasar")
            .any { it in name } -> R.drawable.place_kampung_maspati
        else -> when (place.category) {
            PlaceCategory.CATERING, PlaceCategory.CAFES -> R.drawable.place_rawon
            PlaceCategory.TOURISM, PlaceCategory.ENTERTAINMENT -> R.drawable.place_sampoerna
            else -> R.drawable.place_kampung_maspati
        }
    }
}

private sealed interface PhotoLoadState {
    data object Loading : PhotoLoadState
    data class Remote(val bitmap: ImageBitmap) : PhotoLoadState
    data object Fallback : PhotoLoadState
}

/**
 * Displays a live-fetched Wikimedia/Wikipedia photo for [place], crossfading smoothly from a
 * neutral placeholder into the fetched image (or the local category fallback if none is found).
 */
@Composable
internal fun PlacePhotoImage(
    place: Place,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val loadState by produceState<PhotoLoadState>(
        initialValue = PhotoLoadState.Loading,
        key1 = place.id,
        key2 = place.displayTitle,
    ) {
        val fetched = PlacePhotoFetcher.fetchBitmap(place)
        value = if (fetched != null) PhotoLoadState.Remote(fetched) else PhotoLoadState.Fallback
    }

    Crossfade(
        targetState = loadState,
        animationSpec = tween(220),
        label = "place-photo-crossfade",
        modifier = modifier,
    ) { state ->
        when (state) {
            PhotoLoadState.Loading -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            is PhotoLoadState.Remote -> Image(
                bitmap = state.bitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            PhotoLoadState.Fallback -> Image(
                painter = painterResource(placePhotoRes(place)),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Figma-style vertical place card (04 Explore / Home): rounded photo with top-left category pill
 * badge and bold title + muted address below.
 */
@Composable
internal fun PlacePhotoCard(
    place: Place,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberTactileFeedback()
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .width(164.dp)
            .tactilePress(interactionSource, pressedScale = 0.95f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.tick()
                    onClick()
                },
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp)
                .clip(RoundedCornerShape(16.dp)),
        ) {
            PlacePhotoImage(
                place = place,
                contentDescription = place.displayTitle,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.30f),
                            0.45f to Color.Transparent,
                        ),
                    ),
            )
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.94f),
                contentColor = Color(0xFF1A1A1A),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            ) {
                Text(
                    text = place.category.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Text(
            text = place.displayTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (place.formattedAddress.isNotBlank()) {
            Text(
                text = place.formattedAddress,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
