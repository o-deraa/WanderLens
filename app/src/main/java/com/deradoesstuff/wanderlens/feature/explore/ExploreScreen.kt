package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deradoesstuff.wanderlens.core.common.UiState
import com.deradoesstuff.wanderlens.core.map.WanderLensMap
import com.deradoesstuff.wanderlens.domain.model.GeoPoint

/**
 * Explore is map-first from P2.1 on: the MapLibre surface fills the screen and the
 * existing controls (search field, planner/guide entry points) sit on top of it as
 * overlays. The collapsible bottom sheet is finalised in P2.5.
 */
@Composable
fun ExploreScreen(onPlanner: () -> Unit, onGuide: () -> Unit, vm: ExploreViewModel = viewModel()) {
    val query by vm.query.collectAsStateWithLifecycle()
    val camera by vm.camera.collectAsStateWithLifecycle()
    val selectedPoint by vm.selectedPoint.collectAsStateWithLifecycle()
    val mapLoadState by vm.mapLoadState.collectAsStateWithLifecycle()
    val retryToken by vm.retryToken.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        WanderLensMap(
            camera = camera,
            selectedPoint = selectedPoint,
            onCameraIdle = vm::onMapCameraIdle,
            onMapTap = vm::onMapTap,
            onLoadStateChange = vm::onMapLoadStateChange,
            retryToken = retryToken,
            modifier = Modifier.fillMaxSize(),
        )

        SearchOverlay(
            query = query,
            onQueryChange = vm::updateQuery,
            modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp, vertical = 8.dp),
        )

        CameraControls(
            onZoomIn = { vm.zoomBy(1.0) },
            onZoomOut = { vm.zoomBy(-1.0) },
            onResetNorth = vm::resetNorth,
            onResetRegion = vm::resetToFallbackRegion,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
        )

        ExploreBottomPanel(
            selectedPoint = selectedPoint,
            onClearSelection = vm::clearSelectedPoint,
            onPlanner = onPlanner,
            onGuide = onGuide,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
        )

        when (val state = mapLoadState) {
            is UiState.Loading -> MapStatusOverlay(
                modifier = Modifier.align(Alignment.Center),
                title = "Loading map",
                body = "Fetching the OpenFreeMap Liberty style.",
                showProgress = true,
            )

            is UiState.Error -> MapStatusOverlay(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                title = "Map unavailable",
                body = state.message,
                actionLabel = "Retry",
                onAction = vm::retryMapLoad,
            )

            else -> Unit
        }
    }
}

@Composable
private fun SearchOverlay(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 3.dp,
        shadowElevation = 2.dp,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            label = { Text("What do you want to explore?") },
            supportingText = { Text("Draft only · search arrives in P3/P5") },
            singleLine = true,
        )
    }
}

@Composable
private fun CameraControls(
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetNorth: () -> Unit,
    onResetRegion: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MapControlButton(label = "Zoom in", onClick = onZoomIn) {
            Text("+", style = MaterialTheme.typography.titleMedium)
        }
        MapControlButton(label = "Zoom out", onClick = onZoomOut) {
            Text("−", style = MaterialTheme.typography.titleMedium)
        }
        MapControlButton(label = "Reset bearing to north", onClick = onResetNorth) {
            Text("N", style = MaterialTheme.typography.labelLarge)
        }
        MapControlButton(label = "Recenter on Surabaya", onClick = onResetRegion) {
            Icon(Icons.Default.Place, contentDescription = null)
        }
    }
}

@Composable
private fun MapControlButton(
    label: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun ExploreBottomPanel(
    selectedPoint: GeoPoint?,
    onClearSelection: () -> Unit,
    onPlanner: () -> Unit,
    onGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        text = if (selectedPoint == null) "No pin yet" else "Selected coordinate",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        text = selectedPoint?.toDisplayString() ?: "Tap the map to drop a pin",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (selectedPoint != null) {
                    IconButton(onClick = onClearSelection) {
                        Icon(Icons.Default.Close, contentDescription = "Clear pin")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPlanner, modifier = Modifier.weight(1f)) { Text("AI Planner") }
                OutlinedButton(onClick = onGuide, modifier = Modifier.weight(1f)) { Text("Tour Guide") }
            }
            Text(
                text = "Map data: OpenFreeMap © OpenMapTiles · © OpenStreetMap contributors",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MapStatusOverlay(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    showProgress: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.widthIn(max = 320.dp),
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showProgress) CircularProgressIndicator()
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}
