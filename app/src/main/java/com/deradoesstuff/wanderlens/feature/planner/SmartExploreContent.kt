package com.deradoesstuff.wanderlens.feature.planner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.MatchStrength
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.userFacingMessage

/**
 * Smart Explore surface: a natural-language search over the same grounded backend, with
 * verified place cards that can be opened on the map or added to a trip draft.
 *
 * The list is a single [LazyColumn]; the trip draft is a bounded section above it rather
 * than a nested scroller, so there is exactly one unbounded scroll container.
 */
@Composable
fun SmartExploreContent(
    state: SmartExploreUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onTransportChange: (TravelMode?) -> Unit,
    onViewOnMap: (PlaceRecommendation) -> Unit,
    onAddToTrip: (PlaceRecommendation) -> Unit,
    onRemoveFromTrip: (String) -> Unit,
    onMoveInTrip: (String, Int) -> Unit,
    onClearTrip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SearchControls(
            state = state,
            onQueryChange = onQueryChange,
            onSearch = onSearch,
            onCancel = onCancel,
            onTransportChange = onTransportChange,
        )
        HorizontalDivider()

        if (state.draft.isEmpty.not() || state.hasResults) {
            TripDraftStrip(
                draft = state.draft,
                onRemove = onRemoveFromTrip,
                onMove = onMoveInTrip,
                onClear = onClearTrip,
            )
            HorizontalDivider()
        }

        state.notice?.let { notice ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismissError, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss")
                }
            }
        }

        state.error?.let { error ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        error.userFacingMessage(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.canRetry) {
                            TextButton(onClick = onRetry) { Text("Retry") }
                        }
                        TextButton(onClick = onDismissError) { Text("Dismiss") }
                    }
                }
            }
        }

        if (state.isSearching) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Looking for verified places…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.isEmptyResult) {
            EmptyResults(state)
        }

        if (state.hasResults) {
            ResultHeader(state)
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.recommendations, key = { it.placeId }) { place ->
                    RecommendationCard(
                        place = place,
                        inDraft = state.isInDraft(place.placeId),
                        draftFull = !state.draft.canAddMore,
                        onViewOnMap = { onViewOnMap(place) },
                        onAddToTrip = { onAddToTrip(place) },
                    )
                }
            }
        }

        if (!state.hasResults && !state.isSearching && state.result == null) {
            ExploreIntro(state)
        }
    }
}

// ------------------------------------------------------------------ controls
@Composable
private fun SearchControls(
    state: SmartExploreUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onCancel: () -> Unit,
    onTransportChange: (TravelMode?) -> Unit,
) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("e.g. quiet coffee, cheap street food, museums") },
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
            Spacer(Modifier.width(8.dp))
            if (state.isSearching) {
                FilledIconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel search")
                }
            } else {
                FilledIconButton(onClick = onSearch, enabled = state.canSearch) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Search places")
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                WanderLensChip(
                    selected = state.filters.transport == null,
                    onClick = { onTransportChange(null) },
                    label = "Any",
                )
            }
            items(TravelMode.entries) { mode ->
                WanderLensChip(
                    selected = state.filters.transport == mode,
                    onClick = { onTransportChange(mode) },
                    label = mode.label,
                )
            }
        }
    }
}

// --------------------------------------------------------------- trip draft
@Composable
private fun TripDraftStrip(
    draft: ItineraryDraft,
    onRemove: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    onClear: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear stops?") },
            text = { Text("Remove all stops from this trip draft? Travel settings will be kept.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClear() }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Trip draft",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${draft.waypointCount}/${ItineraryDraft.MAX_WAYPOINTS}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (draft.isEmpty.not()) {
                IconButton(onClick = { confirmClear = true }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Clear trip draft")
                }
            }
        }
        if (draft.isEmpty) {
            Text(
                "Add places from the results below.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        // Bounded: a draft can never exceed 10 stops, so a plain column is safe here.
        draft.places.forEachIndexed { index, place ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${index + 1}.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(20.dp),
                )
                Text(
                    place.displayTitle,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onMove(place.placeId, -1) },
                    enabled = index > 0,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = "Move up",
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = { onMove(place.placeId, 1) },
                    enabled = index < draft.size - 1,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Move down",
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(onClick = { onRemove(place.placeId) }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Remove ${place.name}",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------- results
@Composable
private fun ResultHeader(state: SmartExploreUiState) {
    val intent = state.result?.intent
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GroundingBadge(state.result?.grounding ?: AiGrounding.UNKNOWN)
            Spacer(Modifier.width(8.dp))
            Text(
                "${state.recommendations.size} verified place(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (intent != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Searching for: ${intent.summary}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.usedDefaultArea) {
                // Honest disclosure: results are not centred on the user.
                Text(
                    "Centred on ${intent.area?.label ?: "a default region"} — " +
                        "share your location for results near you.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            intent.assumptions.takeIf { it.isNotEmpty() }?.let { assumptions ->
                Text(
                    "Assumed: ${assumptions.joinToString("; ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.result?.warnings?.takeIf { it.isNotEmpty() }?.forEach { warning ->
            Text(
                "• $warning",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
}

@Composable
private fun RecommendationCard(
    place: PlaceRecommendation,
    inDraft: Boolean,
    draftFull: Boolean,
    onViewOnMap: () -> Unit,
    onAddToTrip: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Place,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    place.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // VERIFIED: provider facts only.
            if (place.verified.subtitle.isNotBlank()) {
                Text(
                    place.verified.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val verifiedBits = buildList {
                place.verified.openingHours?.let { add(it) }
                place.distanceMeters?.let { add(formatDistance(it)) }
            }
            if (verifiedBits.isNotEmpty()) {
                Text(
                    verifiedBits.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // INFERRED: explicitly labelled as an opinion, never as a fact.
            if (place.inferred.reason.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Text(
                            "Why it matches (AI suggestion, not a verified fact)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            place.inferred.reason,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            matchLabel(place.inferred.strength),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            place.attribution?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onViewOnMap) {
                    Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("View on map")
                }
                if (inDraft) {
                    AssistChip(
                        onClick = {},
                        enabled = false,
                        label = { Text("In trip") },
                    )
                } else {
                    OutlinedButton(onClick = onAddToTrip, enabled = !draftFull) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (draftFull) "Trip full" else "Add to trip")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyResults(state: SmartExploreUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Default.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text("No verified places found", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            "Nothing matched, so nothing is recommended rather than guessing. " +
                "Try a broader request or a bigger area.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        state.result?.limitations?.forEach { limitation ->
            Text(
                "• $limitation",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExploreIntro(state: SmartExploreUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Default.Place,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(36.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text("Describe what you want", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Recommendations always come from real map data. Suitability is an AI opinion " +
                "and is labelled as one.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun GroundingBadge(grounding: AiGrounding) {
    val (label, color) = when (grounding) {
        AiGrounding.VERIFIED -> "Verified data" to MaterialTheme.colorScheme.primary
        AiGrounding.PARTIAL -> "Partly verified" to MaterialTheme.colorScheme.tertiary
        AiGrounding.UNVERIFIED -> "Unverified" to MaterialTheme.colorScheme.error
        AiGrounding.UNKNOWN -> "Grounding unknown" to MaterialTheme.colorScheme.outline
    }
    Box(
        Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

internal fun matchLabel(strength: MatchStrength): String = when (strength) {
    MatchStrength.STRONG -> "Strong match for your request (AI opinion)"
    MatchStrength.PLAUSIBLE -> "Possible match (AI opinion)"
    MatchStrength.WEAK -> "Loose match (AI opinion)"
}
