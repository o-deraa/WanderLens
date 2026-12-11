package com.deradoesstuff.wanderlens.core.designsystem

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.deradoesstuff.wanderlens.domain.model.PlaceImage

/**
 * The one place images are drawn. Every screen goes through here so loading, error and
 * attribution behaviour cannot drift between Explore, Quests and the collection.
 *
 * A failed load never removes the caller: [fallback] is drawn in the same box, so a marker with a
 * broken photo still exists on the map.
 */
@Composable
fun PlaceImageBox(
    image: PlaceImage?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    fallback: @Composable () -> Unit = {},
) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (image == null || !image.isUsable) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { fallback() }
        } else {
            SubcomposeAsyncImage(
                model = image.thumbnailUrl.ifBlank { image.url },
                contentDescription = image.attribution.ifBlank { null },
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                loading = { Box(Modifier.fillMaxSize()) { fallback() } },
                error = { state ->
                    // A photo that fails must still leave the caller visible, but a silent
                    // failure makes a real bug invisible. Log the reason once per request.
                    Log.w("WanderLens.Image", "Image failed: ${state.result.throwable}")
                    Box(Modifier.fillMaxSize()) { fallback() }
                },
            )
        }
    }
}

/**
 * Circular photo marker for a place. Falls back to a plain dot so a place whose image failed to
 * load still has a marker at its true coordinates.
 */
@Composable
fun PhotoMarker(
    image: PlaceImage?,
    size: Dp = 44.dp,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val ring = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .border(if (highlighted) 3.dp else 2.dp, ring, CircleShape),
    ) {
        PlaceImageBox(
            image = image,
            modifier = Modifier.fillMaxSize().clip(CircleShape),
            fallback = {
                Box(
                    Modifier
                        .size(if (highlighted) 14.dp else 10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            },
        )
    }
}

/**
 * Attribution line for a photo. Required wherever a real destination photo is shown as one; a
 * representative illustration is labelled as such instead of borrowing a photographer's credit.
 */
@Composable
fun ImageAttribution(image: PlaceImage?, modifier: Modifier = Modifier) {
    val text = when {
        image == null -> return
        image.kind == com.deradoesstuff.wanderlens.domain.model.ImageKind.REPRESENTATIVE ->
            "Representative illustration · not a photo of this place"
        image.attribution.isNotBlank() -> image.attribution
        else -> return
    }
    androidx.compose.material3.Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Small icon used when a caller has no artwork of its own to substitute. */
@Composable
fun ImagePlaceholderIcon(modifier: Modifier = Modifier) {
    Icon(
        imageVector = WanderLensIcons.Explore,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(20.dp),
    )
}
