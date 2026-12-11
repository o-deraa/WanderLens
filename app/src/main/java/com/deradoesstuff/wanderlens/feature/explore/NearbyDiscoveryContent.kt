package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory

@Composable
fun NearbyDiscoveryContent(
    selectedCategory: PlaceCategory?,
    nearbyPlaces: List<Place>,
    nearbyRadiusMeters: Double,
    onSetNearbyRadius: (Double) -> Unit,
    onSelectPlace: (Place) -> Unit,
    onCloseMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCloseMode, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = selectedCategory?.let { "Nearby ${it.label}" } ?: "Nearby Discovery",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        // Radius Selector
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(1000.0 to "1 km", 2000.0 to "2 km", 5000.0 to "5 km", 10000.0 to "10 km").forEach { (r, label) ->
                WanderLensChip(
                    selected = nearbyRadiusMeters == r,
                    onClick = { onSetNearbyRadius(r) },
                    label = label,
                )
            }
        }

        if (nearbyPlaces.isEmpty()) {
            Text(
                text = "No nearby places found for this category and radius. Try searching this area or changing radius.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = "A short walk away · ${nearbyPlaces.size} found",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(nearbyPlaces, key = { it.id }) { place ->
                    PlacePhotoCard(
                        place = place,
                        onClick = { onSelectPlace(place) },
                    )
                }
            }
        }
    }
}
