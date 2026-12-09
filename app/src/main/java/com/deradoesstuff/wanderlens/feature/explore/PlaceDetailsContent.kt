package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.core.designsystem.rememberTactileFeedback
import com.deradoesstuff.wanderlens.core.designsystem.tactilePress
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceDetailsContent(
    selectedPlace: Place?,
    selectedPoint: GeoPoint?,
    headingSummary: String,
    onClearSelection: () -> Unit,
    onResetRegion: () -> Unit,
    /** Open the Tour Guide for the selected place, the natural action from place details. */
    onGuide: (Place?) -> Unit = {},
    /** Save this place to the collection (P9.1). Explicit action only. */
    onSavePlace: (Place) -> Unit = {},
    /** True when the selected place is already saved, so the button can say so. */
    isSaved: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberTactileFeedback()

    Column(modifier = modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (selectedPlace == null && selectedPoint == null) {
            Text(
                text = "Select a place or tap the map to view details.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (selectedPlace != null) {
            // Figma 05 Explore / Place detail hero photo with top-left badge and top-right close button.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(188.dp)
                    .clip(RoundedCornerShape(20.dp)),
            ) {
                PlacePhotoImage(
                    place = selectedPlace,
                    contentDescription = selectedPlace.displayTitle,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.40f),
                                0.45f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.35f),
                            ),
                        ),
                )
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.94f),
                    contentColor = Color(0xFF1A1A1A),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = selectedPlace.category.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(36.dp),
                ) {
                    IconButton(onClick = {
                        haptics.tick()
                        onClearSelection()
                    }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear selection",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = selectedPlace.displayTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selectedPlace.formattedAddress.isNotBlank()) {
                    Text(
                        text = selectedPlace.formattedAddress,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Place details is where a searched place actually lands, so the guide entry
            // point belongs here too, not only in the empty Explore state.
            val guideInteraction = remember { MutableInteractionSource() }
            val saveInteraction = remember { MutableInteractionSource() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        haptics.clack()
                        onGuide(selectedPlace)
                    },
                    interactionSource = guideInteraction,
                    modifier = Modifier
                        .weight(1f)
                        .tactilePress(guideInteraction),
                ) {
                    Text("Tour Guide", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = {
                        haptics.confirm()
                        onSavePlace(selectedPlace)
                    },
                    enabled = !isSaved,
                    interactionSource = saveInteraction,
                    modifier = Modifier.tactilePress(saveInteraction),
                ) {
                    Text(if (isSaved) "Saved" else "Save")
                }
            }
        } else if (selectedPoint != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Selected coordinate",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = selectedPoint.toDisplayString(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                TextButton(onClick = {
                    haptics.tick()
                    onClearSelection()
                }) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Clear", modifier = Modifier.padding(start = 4.dp))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = headingSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onResetRegion) {
                Text("Reset view")
            }
        }
    }
}
