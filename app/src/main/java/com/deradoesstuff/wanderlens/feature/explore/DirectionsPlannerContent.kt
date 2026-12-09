package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.core.common.UiState
import com.deradoesstuff.wanderlens.domain.model.Route
import com.deradoesstuff.wanderlens.domain.model.RouteWaypoint
import com.deradoesstuff.wanderlens.domain.model.TravelMode

@Composable
fun DirectionsPlannerContent(
    waypoints: List<RouteWaypoint>,
    travelMode: TravelMode,
    routeState: UiState<Route>,
    canLocate: Boolean,
    onSetTravelMode: (TravelMode) -> Unit,
    onSwapWaypoints: () -> Unit,
    onAddStop: () -> Unit,
    onRemoveWaypoint: (Int) -> Unit,
    onMoveWaypointUp: (Int) -> Unit,
    onMoveWaypointDown: (Int) -> Unit,
    onSearchOrigin: () -> Unit,
    onUseMyLocationAsOrigin: () -> Unit,
    onCloseMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCloseMode, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Directions Planner", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp))
            }
            IconButton(onClick = onSwapWaypoints, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "Swap origin and destination")
            }
        }

        // Travel Mode Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TravelMode.routableModes.forEach { mode ->
                val selected = travelMode == mode
                OutlinedButton(
                    onClick = { onSetTravelMode(mode) },
                    modifier = Modifier.weight(1f),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    ),
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Origin and Destination fields
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val originLabel = waypoints.firstOrNull()?.label ?: "Choose starting point"
                val destLabel = waypoints.lastOrNull()?.label ?: "Destination"

                Row(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onSearchOrigin),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("From:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(55.dp))
                    Text(originLabel, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = onSearchOrigin) { Text("Change") }
                }

                if (canLocate) {
                    TextButton(onClick = onUseMyLocationAsOrigin, modifier = Modifier.fillMaxWidth()) {
                        Text("Use My Current Location")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("To:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(55.dp))
                    Text(destLabel, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
        }

        // Intermediate waypoints list
        if (waypoints.size > 2) {
            Text("Stops (${waypoints.size - 2}):", style = MaterialTheme.typography.labelMedium)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                waypoints.forEachIndexed { index, wp ->
                    if (index > 0 && index < waypoints.size - 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${index}.", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(20.dp))
                            Text(wp.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onMoveWaypointUp(index) }, modifier = Modifier.size(36.dp)) {
                                Text("↑")
                            }
                            IconButton(onClick = { onMoveWaypointDown(index) }, modifier = Modifier.size(36.dp)) {
                                Text("↓")
                            }
                            IconButton(onClick = { onRemoveWaypoint(index) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove stop", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        if (waypoints.size < 10) {
            OutlinedButton(onClick = onAddStop, modifier = Modifier.fillMaxWidth()) {
                Text("+ Add Intermediate Stop")
            }
        }

        when (routeState) {
            is UiState.Loading -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(" Calculating route...", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
                }
            }

            is UiState.Error -> {
                Text(
                    text = routeState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            else -> Unit
        }
    }
}
