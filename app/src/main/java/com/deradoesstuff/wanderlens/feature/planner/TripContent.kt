package com.deradoesstuff.wanderlens.feature.planner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.core.designsystem.PlaceImageBox
import com.deradoesstuff.wanderlens.data.image.PlaceImages
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.ItineraryStatus
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.userFacingMessage

/** Visit-length step for the +/- control, in minutes. */
private const val VISIT_STEP_MINUTES = 15

/** Time-budget presets, in minutes. Null is "no budget stated". */
private val DURATION_PRESETS: List<Pair<String, Int?>> = listOf(
    "Any" to null,
    "2 h" to 120,
    "4 h" to 240,
    "6 h" to 360,
    "8 h" to 480,
)

/** A destructive trip action that needs confirming before it runs. */
private enum class PendingTripAction { NEW_TRIP, CLEAR_STOPS }

/**
 * The Trip surface (P5.4–P5.7).
 *
 * Layout rule: the request field and the two primary actions sit above the scrolling list, so
 * generation and route recalculation stay reachable on a long itinerary and with the keyboard
 * open. Everything below scrolls in one [LazyColumn] — no nested unbounded scroller. "View
 * route" gets its own full-width button rather than sharing a row, because a trailing
 * icon+label in a crowded row wrapped into unreadable lines on a narrow screen.
 *
 * Honesty rule: every number shown comes from [TripUiState.summary], i.e. one reconciled
 * snapshot. Nothing here recomputes a total, so the header can never contradict the timeline.
 */
@Composable
fun TripContent(
    state: TripUiState,
    onPromptChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onRecalculate: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onSetTransport: (TravelMode) -> Unit,
    onSetDepartureTime: (String?) -> Unit,
    onSetAvailableMinutes: (Int?) -> Unit,
    onSetVisitMinutes: (String, Int) -> Unit,
    onRemoveStop: (String) -> Unit,
    onMoveStop: (String, Int) -> Unit,
    onViewRoute: (Itinerary) -> Unit,
    onUseMyLocation: () -> Unit,
    onClearOrigin: () -> Unit,
    /** Adds stops through the existing Discover flow instead of a second search UI. */
    onAddStops: () -> Unit,
    onNewTrip: () -> Unit,
    onClearStops: () -> Unit,
    modifier: Modifier = Modifier,
    /** Open the tour guide for one of the trip's destinations. */
    onOpenGuide: (PlaceRecommendation) -> Unit = {},
) {
    var pending by remember { mutableStateOf<PendingTripAction?>(null) }

    //
    // Which stop the progress panel describes. Set only by an explicit tap on a timeline row:
    // nothing here infers arrival from GPS, and a stop is never marked visited by proximity.
    var currentStopId by remember { mutableStateOf<String?>(null) }

    // Stop thumbnails: resolved once per place id from the stored itinerary, so the timeline and
    // the map markers cannot disagree about a destination's photo.
    val context = LocalContext.current
    val images = remember { PlaceImages(context.applicationContext) }
    val stopImages = remember { androidx.compose.runtime.mutableStateMapOf<String, PlaceImage>() }
    val stopIds = remember(state.itinerary?.stops?.map { it.placeId to it.name }) {
        state.itinerary?.stops?.map { it.placeId to it.name }.orEmpty()
    }
    LaunchedEffect(stopIds) {
        stopIds.forEach { (id, name) ->
            if (stopImages.containsKey(id)) return@forEach
            images.imageFor(id, name)?.let { stopImages[id] = it }
        }
    }

    pending?.let { action ->
        val (title, body) = when (action) {
            PendingTripAction.NEW_TRIP ->
                "Start a new trip?" to
                    "This clears the stops, the plan and the travel settings."
            PendingTripAction.CLEAR_STOPS ->
                "Clear all stops?" to (
                    "This removes every stop and the plan built from them. " +
                        "Your travel settings are kept."
                    )
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pending = null
                        when (action) {
                            PendingTripAction.NEW_TRIP -> onNewTrip()
                            PendingTripAction.CLEAR_STOPS -> onClearStops()
                        }
                    },
                ) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("Cancel") }
            },
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        RequestCard(
            state = state,
            onPromptChange = onPromptChange,
            onGenerate = onGenerate,
        )
        ActionRow(
            state = state,
            onRecalculate = onRecalculate,
            onCancel = onCancel,
            onRetry = onRetry,
            onViewRoute = onViewRoute,
        )
        HorizontalDivider()

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "notice") {
                state.notice?.let { NoticeLine(it, onDismiss = onDismiss) }
            }
            item(key = "error") {
                state.error?.let { error ->
                    ErrorLine(
                        message = error.userFacingMessage(),
                        canRetry = state.canRetry,
                        onRetry = onRetry,
                        onDismiss = onDismiss,
                    )
                }
            }
            item(key = "stale") {
                state.staleBanner?.let { banner ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null)
                            Text(
                                text = banner,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 8.dp),
                            )
                            TextButton(
                                onClick = onRecalculate,
                                enabled = state.canRecalculate,
                            ) { Text("Recalculate") }
                        }
                    }
                }
            }

            item(key = "options") {
                TripOptions(
                    draft = state.draft,
                    onSetTransport = onSetTransport,
                    onSetDepartureTime = onSetDepartureTime,
                    onSetAvailableMinutes = onSetAvailableMinutes,
                    onUseMyLocation = onUseMyLocation,
                    onClearOrigin = onClearOrigin,
                )
            }

            item(key = "draft-header") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader(
                            title = "Stops",
                            trailing = "${state.draft.waypointCount}/${ItineraryDraft.MAX_WAYPOINTS}",
                            modifier = Modifier.weight(1f),
                        )
                        if (state.draft.canAddMore) {
                            TextButton(onClick = onAddStops) { Text("Add stops") }
                        }
                    }
                    if (state.draft.isEmpty.not() || state.hasItinerary) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { pending = PendingTripAction.NEW_TRIP }) {
                                Text("New trip")
                            }
                            TextButton(onClick = { pending = PendingTripAction.CLEAR_STOPS }) {
                                Text("Clear stops")
                            }
                        }
                    }
                }
            }

            if (state.draft.isEmpty) {
                item(key = "draft-empty") {
                    Text(
                        text = "No stops yet. Add places from Discover, or describe the trip " +
                            "above and let the assistant find real ones.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.draft.places, key = { it.placeId }) { place ->
                    DraftStopRow(
                        name = place.displayTitle,
                        subtitle = place.verified.subtitle,
                        visitMinutes = state.draft.visitMinutesFor(place.placeId)
                            ?: defaultVisit(state.itinerary, place.placeId),
                        canMoveUp = state.draft.placeIds.firstOrNull() != place.placeId,
                        canMoveDown = state.draft.placeIds.lastOrNull() != place.placeId,
                        onVisitChange = { onSetVisitMinutes(place.placeId, it) },
                        onRemove = { onRemoveStop(place.placeId) },
                        onMove = { onMoveStop(place.placeId, it) },
                        onGuide = { onOpenGuide(place) },
                    )
                }
            }

            val itinerary = state.itinerary
            val summary = state.summary
            if (itinerary != null && summary != null) {
                item(key = "summary") {
                    ItinerarySummary(
                        itinerary = itinerary,
                        summary = summary,
                        draftOrder = state.draft.placeIds,
                    )
                }
                val rows = buildTripTimeline(itinerary, state.localPreview)
                // Progress panel: stop N of M, the selected destination, and its own leg. It
                // reads the same rows the timeline draws, so it cannot disagree with them.
                item(key = "progress") {
                    RouteProgressPanel(
                        title = itinerary.title.ifBlank { "Your trip" },
                        rows = rows,
                        currentStopId = currentStopId,
                        image = rows.firstOrNull { it.placeId == currentStopId }
                            ?.let { stopImages[it.placeId] },
                    )
                }
                item(key = "timeline-header") {
                    SectionHeader(title = "Timeline", trailing = null)
                }
                items(rows, key = { "row-${it.placeId}" }) { row ->
                    TimelineRow(
                        row = row,
                        image = stopImages[row.placeId],
                        selected = row.placeId == currentStopId,
                        onClick = { currentStopId = row.placeId },
                    )
                }
            }

            if (itinerary == null && state.draft.isEmpty) {
                item(key = "hint") {
                    Text(
                        text = "Generate an itinerary to see ordered stops, travel legs and a " +
                            "day schedule. Nothing is invented: places, distances and routes " +
                            "come from the map provider.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ request row
@Composable
private fun RequestCard(
    state: TripUiState,
    onPromptChange: (String) -> Unit,
    onGenerate: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = state.prompt,
            onValueChange = onPromptChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Describe your trip") },
            placeholder = { Text("e.g. coffee, a museum and a park for 5 hours") },
            singleLine = false,
            maxLines = 2,
            enabled = !state.busy,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onGenerate() }),
            trailingIcon = {
                IconButton(onClick = onGenerate, enabled = state.canGenerate) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Generate itinerary")
                }
            },
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // One generation control whose label states what it will do. There used to be a
            // second "Regenerate" button beside it, which was the same action twice.
            Button(
                onClick = onGenerate,
                enabled = state.canGenerate,
            ) {
                if (state.isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (state.hasItinerary) "Regenerate itinerary" else "Generate itinerary")
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    state.isGenerating -> "Planning…"
                    state.isRecalculating -> "Recalculating route…"
                    state.draft.isEmpty && state.prompt.isBlank() -> "Add stops or describe a trip"
                    else -> "${state.draft.size} stop(s) · ${state.draft.transport.label}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActionRow(
    state: TripUiState,
    onRecalculate: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onViewRoute: (Itinerary) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.busy) {
                OutlinedButton(onClick = onCancel) { Text("Cancel") }
            } else {
                // Route recalculation is a different operation from generation: it keeps the
                // order and visit lengths and spends no model request.
                OutlinedButton(
                    onClick = onRecalculate,
                    enabled = state.canRecalculate,
                ) { Text("Recalculate route") }
            }
            Spacer(Modifier.weight(1f))
            if (state.canRetry) {
                TextButton(onClick = onRetry) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Retry")
                }
            }
        }
        // Full width and single line: the label can never wrap into several fragments.
        val itinerary = state.itinerary
        OutlinedButton(
            onClick = { if (itinerary != null) onViewRoute(itinerary) },
            enabled = state.canViewRoute && itinerary != null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("View route", maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------------- options
@Composable
private fun TripOptions(
    draft: ItineraryDraft,
    onSetTransport: (TravelMode) -> Unit,
    onSetDepartureTime: (String?) -> Unit,
    onSetAvailableMinutes: (Int?) -> Unit,
    onUseMyLocation: () -> Unit,
    onClearOrigin: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Getting around", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ROUTABLE_MODES.forEach { mode ->
                WanderLensChip(
                    selected = draft.transport == mode,
                    onClick = { onSetTransport(mode) },
                    label = mode.label,
                )
            }
        }
        // Every offered mode is one the routing provider supports, so no mode is ever
        // silently substituted for another.

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft.departureTime.orEmpty(),
                onValueChange = { raw ->
                    val cleaned = raw.filter { it.isDigit() || it == ':' }.take(5)
                    onSetDepartureTime(cleaned.ifBlank { null })
                },
                modifier = Modifier.width(140.dp),
                label = { Text("Departure") },
                placeholder = { Text("09:00") },
                singleLine = true,
                isError = draft.departureTime != null &&
                    TripActions.parseClock(draft.departureTime) == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    "Leave empty for durations only",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (draft.departureTime != null && TripActions.parseClock(draft.departureTime) == null) {
                    Text(
                        "Use HH:MM, for example 09:30",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Text("Time available", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DURATION_PRESETS.forEach { (label, minutes) ->
                WanderLensChip(
                    selected = draft.availableMinutes == minutes,
                    onClick = { onSetAvailableMinutes(minutes) },
                    label = label,
                )
            }
        }
        Text(
            text = "A duration in your description takes precedence over this selection.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = draft.originLabel?.let { "Starting at $it" }
                    ?: "No start point; the first stop begins the trip",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (draft.origin == null) {
                TextButton(onClick = onUseMyLocation) { Text("Start here") }
            } else {
                TextButton(onClick = onClearOrigin) { Text("Clear") }
            }
        }
    }
}

// ----------------------------------------------------------------------- draft
@Composable
private fun DraftStopRow(
    name: String,
    subtitle: String,
    visitMinutes: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onVisitChange: (Int) -> Unit,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit,
    onGuide: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                ) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up")
                }
                IconButton(onClick = { onMove(1) }, enabled = canMoveDown) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down")
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove $name")
                }
                IconButton(onClick = onGuide) {
                    Icon(Icons.Default.Star, contentDescription = "Tour guide for $name")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Visit",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(
                    onClick = { onVisitChange(visitMinutes - VISIT_STEP_MINUTES) },
                    enabled = visitMinutes - VISIT_STEP_MINUTES >= ItineraryDraft.MIN_VISIT,
                ) { Text("−", style = MaterialTheme.typography.titleMedium) }
                Text(
                    text = "$visitMinutes min",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(64.dp),
                    textAlign = TextAlign.Center,
                )
                IconButton(
                    onClick = { onVisitChange(visitMinutes + VISIT_STEP_MINUTES) },
                    enabled = visitMinutes + VISIT_STEP_MINUTES <= ItineraryDraft.MAX_VISIT,
                ) { Text("+", style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}

// --------------------------------------------------------------------- summary
@Composable
private fun ItinerarySummary(
    itinerary: Itinerary,
    summary: TripSummary,
    draftOrder: List<String>,
) {
    val planOrder = itinerary.stops.map { it.placeId }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                itinerary.title.ifBlank { "Your trip" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (itinerary.summary.isNotBlank()) {
                Text(itinerary.summary, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = "${summary.travelLabel} + ${summary.visitLabel} = " +
                    "${summary.totalLabel} · ${summary.distanceText}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "${summary.stopCount} stop(s) · ${itinerary.status.label()}",
                style = MaterialTheme.typography.labelSmall,
            )

            // One of these three is always true when a budget exists, and they cannot
            // contradict each other: they are derived from the same snapshot.
            summary.overBudgetMinutes?.let { over ->
                Text(
                    "Runs about $over min past the " +
                        "${summary.availableMinutes} min you allowed.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (summary.hasTimeConflict && summary.overBudgetMinutes == null) {
                Text(
                    "The plan does not fit the time you allowed.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (summary.fitsBudget) {
                Text(
                    "Fits in ${summary.availableMinutes} min (${summary.totalMinutes} min planned).",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (summary.isLowerBound) {
                Text(
                    "Some legs could not be routed, so these totals are a lower bound.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (draftOrder.isNotEmpty() && draftOrder != planOrder) {
                Text(
                    "The assistant suggested a different order. Your stop list is unchanged.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            itinerary.conflicts.forEach { conflict ->
                Text(
                    text = "• ${conflict.message}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            itinerary.warnings.forEach { warning ->
                Text("• $warning", style = MaterialTheme.typography.labelSmall)
            }
            itinerary.assumptions.forEach { assumption ->
                Text(
                    "Assumed: $assumption",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itinerary.limitations.forEach { limitation ->
                Text(
                    "Limited: $limitation",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (itinerary.grounding != AiGrounding.VERIFIED) {
                Text(
                    text = "Grounding: ${itinerary.grounding.name.lowercase()}. Some details " +
                        "were not verified by the map provider.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TimelineRow(
    row: TripTimelineRow,
    image: PlaceImage? = null,
    selected: Boolean = false,
    onClick: () -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            // Making the row the "current stop" is the user's action; there is no auto-advance.
            .clickable(onClick = onClick)
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
            ),
    ) {
        if (row.travelMinutes != null || !row.travelKnown) {
            Text(
                text = "↓ ${row.travelLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 28.dp, bottom = 2.dp),
            )
        }
        Row(verticalAlignment = Alignment.Top) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            ) {
                Text(
                    text = row.order.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
            // Stop thumbnail: the destination's own photo, or the numbered pill alone when no
            // image could be resolved. Never a stand-in picture of somewhere else.
            if (image != null) {
                Box(
                    Modifier
                        .padding(start = 8.dp)
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp)),
                ) {
                    PlaceImageBox(
                        image = image,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
            ) {
                Text(row.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                if (row.activity.isNotBlank()) {
                    Text(
                        row.activity,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    val times = listOfNotNull(
                        row.arrivalTime?.let { "arrive $it" },
                        row.departureTime?.let { "leave $it" },
                    )
                    Text(
                        text = times.joinToString(" · ").ifBlank { "times unknown" },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Text(
                    text = "${row.visitLabel} · ${row.visitSourceLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                row.openingHours?.let { hours ->
                    Text(
                        text = "Open: $hours",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Compact route progress: which stop is selected, out of how many, and the leg into it.
 *
 * Every number comes from [rows], the same list the timeline renders. There is deliberately no
 * automatic advancement: the current stop is whatever the user last tapped, so this panel can
 * never claim a visit that did not happen.
 */
@Composable
private fun RouteProgressPanel(
    title: String,
    rows: List<TripTimelineRow>,
    currentStopId: String?,
    image: PlaceImage?,
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) return
    val index = rows.indexOfFirst { it.placeId == currentStopId }.takeIf { it >= 0 } ?: 0
    val current = rows[index]
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Stop ${index + 1} of ${rows.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (image != null) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    ) {
                        PlaceImageBox(
                            image = image,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        text = current.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Travel and visiting stay separate, exactly as the timeline keeps them.
                    Text(
                        text = current.travelLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = current.visitLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (current.activity.isNotBlank()) {
                Text(current.activity, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = "Tap a stop below to make it current.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ----------------------------------------------------------------------- pieces
@Composable
private fun SectionHeader(
    title: String,
    trailing: String?,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoticeLine(text: String, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss")
        }
    }
}

@Composable
private fun ErrorLine(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            if (canRetry) {
                TextButton(onClick = onRetry) { Text("Retry") }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss error")
            }
        }
    }
}

private fun defaultVisit(itinerary: Itinerary?, placeId: String): Int =
    itinerary?.stops?.firstOrNull { it.placeId == placeId }?.visitMinutes
        ?: ItineraryDraft.MIN_VISIT

private fun ItineraryStatus.label(): String = when (this) {
    ItineraryStatus.OK -> "route verified"
    ItineraryStatus.PARTIAL -> "partly routed"
    ItineraryStatus.UNROUTABLE -> "route unavailable"
    ItineraryStatus.UNKNOWN -> "status unknown"
}
