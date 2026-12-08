package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.core.map.MapLayerState
import com.deradoesstuff.wanderlens.core.map.MapStyle
import kotlin.math.roundToInt

@Composable
fun ExploreMapControls(
    layer: MapLayerState,
    heading: HeadingUiState,
    followMode: CameraMode,
    mapBearing: Double,
    onSelectStyle: (MapStyle) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetNorth: () -> Unit,
    onToggleHeadingFollow: () -> Unit,
    showZoom: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MapLayerControl(layer = layer, onSelectStyle = onSelectStyle)
        CompassControl(
            bearing = mapBearing,
            headingFollowActive = followMode == CameraMode.FOLLOW_HEADING,
            onResetNorth = onResetNorth,
        )
        if (heading.hasHeading) {
            val followingHeading = followMode == CameraMode.FOLLOW_HEADING
            MapControlButton(
                label = if (followingHeading) "Stop following heading" else "Follow heading",
                onClick = onToggleHeadingFollow,
                active = followingHeading,
            ) {
                Icon(
                    imageVector = HeadingFollowIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        if (showZoom) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 2.dp,
            ) {
                Column {
                    ZoomButton(label = "Zoom in", symbol = "+", onClick = onZoomIn)
                    HorizontalDivider(Modifier.width(28.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ZoomButton(label = "Zoom out", symbol = "−", onClick = onZoomOut)
                }
            }
        }
    }
}

@Composable
private fun CompassControl(
    bearing: Double,
    headingFollowActive: Boolean,
    onResetNorth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val roundedBearing = bearing.roundToInt() % 360
    val northColor = MaterialTheme.colorScheme.primary
    val southColor = MaterialTheme.colorScheme.onSurfaceVariant
    val label = if (headingFollowActive) {
        "Compass, map facing $roundedBearing degrees, heading follow on. " +
            "Tap to reset north and stop heading follow."
    } else {
        "Compass, map facing $roundedBearing degrees. Tap to reset north."
    }
    MapControlButton(
        label = label,
        onClick = onResetNorth,
        active = headingFollowActive,
        modifier = modifier,
    ) {
        Canvas(Modifier.size(26.dp)) {
            rotate(degrees = -bearing.toFloat()) {
                val centerX = size.width / 2f
                val middleY = size.height / 2f
                val halfWidth = size.width * 0.16f

                val northNeedle = Path().apply {
                    moveTo(centerX, size.height * 0.06f)
                    lineTo(centerX + halfWidth, middleY)
                    lineTo(centerX - halfWidth, middleY)
                    close()
                }
                val southNeedle = Path().apply {
                    moveTo(centerX, size.height * 0.94f)
                    lineTo(centerX + halfWidth, middleY)
                    lineTo(centerX - halfWidth, middleY)
                    close()
                }
                drawPath(southNeedle, color = southColor.copy(alpha = 0.55f))
                drawPath(northNeedle, color = northColor)
            }
        }
    }
}

@Composable
private fun ZoomButton(label: String, symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun MapLayerControl(
    layer: MapLayerState,
    onSelectStyle: (MapStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(value = false) }
    Box(modifier) {
        MapControlButton(
            label = "Map layer: ${layer.selected.label}",
            onClick = { expanded = true },
        ) {
            Icon(
                imageVector = LayersIcon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MapStyle.entries.forEach { style ->
                DropdownMenuItem(
                    text = { Text(style.label) },
                    enabled = layer.isEnabled(style),
                    trailingIcon = if (style == layer.selected) {
                        { Text("✓", style = MaterialTheme.typography.labelLarge) }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelectStyle(style)
                    },
                )
            }
            if (!layer.satelliteConfigured) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Satellite needs a MapTiler key",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    enabled = false,
                    onClick = {},
                )
            }
        }
    }
}
