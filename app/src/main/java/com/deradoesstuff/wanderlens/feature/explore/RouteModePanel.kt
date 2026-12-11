package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.core.designsystem.ImagePlaceholderIcon
import com.deradoesstuff.wanderlens.core.designsystem.PlaceImageBox
import com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import com.deradoesstuff.wanderlens.domain.model.ItineraryMapStop
import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay
import com.deradoesstuff.wanderlens.domain.model.PlaceImage

/**
 * Route mode: the reference's map-first navigation panel.
 *
 * The old version drew a fake canvas preview of the route inside a card that floated over the
 * map. That was wrong twice: the map already shows the real geometry, and a hand-drawn box is
 * not navigation. This is the panel that belongs on top of the map instead.
 *
 * What it does not do: no turn-by-turn, no automatic arrival, no progress inferred from GPS.
 * "Start" only selects the first stop, and "Next stop" is an explicit tap — the same rule the
 * Trip timeline follows, so a visit can never be claimed by proximity.
 */
@Composable
fun RouteModePanel(
    overlay: ItineraryOverlay,
    currentStopId: String?,
    images: Map<String, PlaceImage>,
    /** Map data attribution. Hidden with the floating chip in route mode, so it lives here. */
    attribution: String,
    onAttributionClick: () -> Unit,
    onBack: () -> Unit,
    onClear: () -> Unit,
    onStart: () -> Unit,
    onSelectStop: (String) -> Unit,
    /** Straight-line distance from the user to the current stop, or null when unknown. */
    distanceToCurrentMeters: Double?,
    modifier: Modifier = Modifier,
) {
    val stops = overlay.stops.sortedBy { it.order }
    if (stops.isEmpty()) return
    val currentIndex = stops.indexOfFirst { it.placeId == currentStopId }.takeIf { it >= 0 } ?: 0
    val current = stops[currentIndex]
    val next = stops.getOrNull(currentIndex + 1)
    val started = currentStopId != null

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 16.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to trip")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = overlay.title.ifBlank { "Your trip" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Stop ${currentIndex + 1} of ${stops.size} · " +
                            "${overlay.distanceLabel} · ${overlay.travelLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Default.Close, contentDescription = "Hide trip route")
                }
            }

            Spacer(Modifier.height(10.dp))

            // Current / next destination. Travel and visiting stay separate, as they do in the
            // timeline: one number must never mean two things.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp))) {
                    PlaceImageBox(
                        image = images[current.placeId],
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        fallback = { ImagePlaceholderIcon() },
                    )
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        text = if (started) "Heading to" else "First stop",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = current.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    next?.let {
                        Text(
                            text = "Next: ${it.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (overlay.isLowerBound) {
                        Text(
                            text = "${overlay.unroutableLegs} leg(s) unrouted — totals are a lower bound",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Stop order, matching the map's numbered markers exactly.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(stops, key = { it.placeId }) { stop ->
                    StopPill(
                        stop = stop,
                        selected = stop.placeId == current.placeId,
                        onClick = { onSelectStop(stop.placeId) },
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // WanderLens is the map, so guidance happens here: the camera follows the user and
            // the panel reports the live distance to the current stop. Nothing is handed to an
            // external app -- that would defeat the point of the screen.
            if (started && distanceToCurrentMeters != null) {
                Text(
                    text = "${
                        if (distanceToCurrentMeters >= 1000.0) {
                            String.format(java.util.Locale.US, "%.1f km", distanceToCurrentMeters / 1000.0)
                        } else {
                            "${Math.round(distanceToCurrentMeters)} m"
                        }
                    } away",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!started) {
                    PrimaryButton(
                        text = "Start route",
                        onClick = onStart,
                        icon = WanderLensIcons.Navigate,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    PrimaryButton(
                        text = next?.let { "Next stop: ${it.name}" } ?: "Last stop reached",
                        onClick = { (next ?: current).let { onSelectStop(it.placeId) } },
                        icon = WanderLensIcons.Navigate,
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(onClick = onBack) {
                    Text("End", maxLines = 1)
                }
            }

            // Attribution is a licence obligation, not decoration: it moves here rather than
            // being dropped when the floating chip is hidden in route mode.
            Text(
                text = attribution,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onAttributionClick)
                    .padding(vertical = 4.dp),
            )
        }
    }
}

/** One numbered stop chip; the number is the provider order, never a ranking. */
@Composable
private fun StopPill(
    stop: ItineraryMapStop,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val container =
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val content =
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        onClick = onClick,
    ) {
        Row(
            Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(50))
                    .background(content.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stop.order.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = content,
                )
            }
            Spacer(Modifier.size(6.dp))
            Text(
                text = stop.name,
                style = MaterialTheme.typography.labelMedium,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
