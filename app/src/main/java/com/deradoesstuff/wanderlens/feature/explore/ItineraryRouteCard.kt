package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.core.designsystem.SecondaryButton
import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay
import kotlinx.coroutines.delay

/**
 * Floating summary of the itinerary currently drawn on the map (Figma frame 07 route header).
 *
 * It exists so the route is never shown without its numbers and without a way back: distance
 * and travel time come straight from the backend's routed totals, and an unroutable leg is
 * labelled as unknown rather than being presented as a complete route.
 */
@Composable
fun ItineraryRouteCard(
    overlay: ItineraryOverlay,
    onFit: () -> Unit,
    onClear: () -> Unit,
    onBackToTrip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(start = 4.dp, top = 6.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackToTrip) {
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
                        text = buildString {
                            append(overlay.stops.size)
                            append(if (overlay.stops.size == 1) " stop" else " stops")
                            append(" · ")
                            append(overlay.distanceLabel)
                            append(" · ")
                            append(overlay.travelLabel)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Default.Close, contentDescription = "Hide trip route")
                }
            }
            // Numbered stops in the user's order, popping in one after another.
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                overlay.stops.sortedBy { it.order }.forEachIndexed { index, stop ->
                    StopPill(index, stop.name)
                }
            }
            if (overlay.isLowerBound) {
                Text(
                    text = "${overlay.unroutableLegs} leg(s) could not be routed, so the " +
                        "distance and time shown are a lower bound.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            SecondaryButton(
                text = "Fit route",
                onClick = onFit,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun StopPill(index: Int, name: String) {
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(70L * index.coerceAtMost(9))
        pop.animateTo(1f, tween(260))
    }
    Row(
        Modifier
            .graphicsLayer {
                alpha = pop.value
                scaleX = 0.8f + 0.2f * pop.value
                scaleY = 0.8f + 0.2f * pop.value
            }
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
