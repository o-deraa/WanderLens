package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay

/**
 * Floating summary of the itinerary currently drawn on the map.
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
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
    ) {
        Column(Modifier.padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                ) {
                    Text(
                        text = overlay.title.ifBlank { "Your trip" },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = buildString {
                            append(overlay.distanceLabel)
                            append(" · ")
                            append(overlay.travelLabel)
                            append(" · ")
                            append(overlay.stops.size)
                            append(if (overlay.stops.size == 1) " stop" else " stops")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Default.Close, contentDescription = "Hide trip route")
                }
            }
            if (overlay.isLowerBound) {
                Text(
                    text = "${overlay.unroutableLegs} leg(s) could not be routed, so the " +
                        "distance and time shown are a lower bound.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(end = 8.dp, bottom = 2.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onFit) { Text("Fit route") }
                TextButton(onClick = onBackToTrip) { Text("Back to trip") }
            }
        }
    }
}
