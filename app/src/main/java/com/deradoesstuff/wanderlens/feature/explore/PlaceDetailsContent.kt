package com.deradoesstuff.wanderlens.feature.explore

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.core.designsystem.ImageAttribution
import com.deradoesstuff.wanderlens.core.designsystem.ImagePlaceholderIcon
import com.deradoesstuff.wanderlens.core.designsystem.PlaceImageBox
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceImage

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceDetailsContent(
    selectedPlace: Place?,
    selectedPoint: GeoPoint?,
    headingSummary: String,
    /** Resolved cover photo, or null when no reliable image exists. */
    image: PlaceImage? = null,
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
    Column(modifier = modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (selectedPlace == null && selectedPoint == null) {
            Text(
                text = "Select a place or tap the map to view details.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (selectedPlace != null) {
            // A place without a verified image shows a labelled placeholder rather than a
            // generic photo that would read as this destination.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(16.dp)),
            ) {
                PlaceImageBox(
                    image = image,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    fallback = { ImagePlaceholderIcon() },
                )
            }
            ImageAttribution(image, Modifier.padding(top = 2.dp))

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = selectedPlace.displayTitle,
                    style = MaterialTheme.typography.headlineSmall,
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onGuide(selectedPlace) }) {
                    Text("Tour Guide", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { onSavePlace(selectedPlace) },
                    enabled = !isSaved,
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
                TextButton(onClick = onClearSelection) {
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
