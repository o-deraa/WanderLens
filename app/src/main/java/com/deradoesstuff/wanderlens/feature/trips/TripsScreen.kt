package com.deradoesstuff.wanderlens.feature.trips

import androidx.compose.foundation.horizontalScroll
import com.deradoesstuff.wanderlens.core.designsystem.WanderChip
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deradoesstuff.wanderlens.core.designsystem.ImagePlaceholderIcon
import com.deradoesstuff.wanderlens.core.designsystem.PlaceImageBox
import com.deradoesstuff.wanderlens.core.designsystem.ScoutAvatar
import com.deradoesstuff.wanderlens.core.designsystem.ScoutEmptyState
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.data.image.PlaceImages
import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Travel Collection dashboard (P9.6).
 *
 * Every row is real stored data; there is no placeholder content and no button without an
 * action. Deletions go through a confirmation, and "clear all" is one explicit action that
 * removes only the app's own records.
 */
@Composable
fun TripsScreen(
    viewModel: TripsViewModel,
    modifier: Modifier = Modifier,
    /** Resume a saved trip as the active trip in Planner. */
    onOpenTrip: (SavedTrip) -> Unit = {},
    /** Focus a saved place on the Explore map. */
    onViewPlace: (SavedPlace) -> Unit = {},
    /** Reopen a saved discovery or guide. */
    onOpenDiscovery: (SavedDiscovery) -> Unit = {},
    /** Jump to the Quest tab; the feed only points at existing surfaces. */
    onOpenQuest: (Quest) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Cover photos for saved places, trips and discoveries. Resolved from the stored record
    // itself, so a card never borrows an image from a different destination; missing images
    // keep the card's own illustration/glyph.
    val images = remember { PlaceImages(context.applicationContext) }
    val covers = remember { androidx.compose.runtime.mutableStateMapOf<String, PlaceImage>() }
    val coverTargets = remember(state.places, state.trips, state.discoveries) {
        buildList {
            state.places.forEach { add(it.placeId to it.displayTitle) }
            state.trips.forEach { add(it.tripId to it.title) }
            state.discoveries.forEach { add(it.discoveryId to it.title) }
        }.filter { it.second.isNotBlank() }
    }
    LaunchedEffect(coverTargets) {
        coverTargets.forEach { (id, title) ->
            if (covers.containsKey(id)) return@forEach
            images.imageFor(id, title)?.let { covers[id] = it }
        }
    }

    var editing by remember { mutableStateOf<JournalEntry?>(null) }
    var creating by remember { mutableStateOf(false) }
    var clearConfirm by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                // Figma search pill: no label box, rounded, filled.
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    placeholder = { Text("Search your journal") },
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.CircleShape,
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CollectionTab.entries.forEach { tab ->
                        WanderChip(
                            label = tab.label,
                            selected = state.tab == tab,
                            onClick = { viewModel.selectTab(tab) },
                        )
                    }
                }
            }

            if (state.isClearing) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScoutAvatar(size = 32.dp, mood = ScoutMood.Thinking, animated = true)
                        Spacer(Modifier.width(8.dp))
                        Text("Clearing local data…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (state.isEmpty) {
                item {
                    ScoutEmptyState(
                        // Figma frame 16 wording.
                        title = if (state.query.isBlank()) "Your journal is waiting" else "Nothing matches",
                        body = state.emptyMessage,
                        mood = ScoutMood.Sleepy,
                        scoutSize = 132.dp,
                    )
                }
            }

            when (state.tab) {
                CollectionTab.ALL -> itemsIndexed(state.feed, key = { _, item -> item.id }) { index, item ->
                    Appear(index) {
                        AllFeedCard(
                            item = item,
                            onOpen = {
                                // Each row routes to its existing detail surface; nothing new here.
                                when {
                                    item.trip != null -> onOpenTrip(item.trip)
                                    item.place != null -> onViewPlace(item.place)
                                    item.discovery != null -> onOpenDiscovery(item.discovery)
                                    item.journal != null -> editing = item.journal
                                    item.quest != null -> onOpenQuest(item.quest)
                                }
                            },
                            onDelete = {
                                val target = when {
                                    item.trip != null ->
                                        PendingDelete.Trip(item.trip.tripId, item.trip.title)
                                    item.place != null ->
                                        PendingDelete.Place(item.place.placeId, item.place.displayTitle)
                                    item.discovery != null ->
                                        PendingDelete.Discovery(
                                            item.discovery.discoveryId,
                                            item.discovery.title,
                                        )
                                    item.journal != null ->
                                        PendingDelete.Journal(item.journal.entryId, item.journal.title)
                                    else -> null
                                }
                                // A quest is not deletable from the collection; it is history.
                                if (target != null) viewModel.requestDelete(target)
                            },
                            canDelete = item.quest == null,
                        )
                    }
                }

                CollectionTab.TRIPS -> itemsIndexed(state.trips, key = { _, trip -> trip.tripId }) { index, trip ->
                    Appear(index) {
                        TripCard(
                            trip = trip,
                            cover = covers[trip.tripId],
                            onOpen = { onOpenTrip(trip) },
                            onDelete = {
                                viewModel.requestDelete(PendingDelete.Trip(trip.tripId, trip.title))
                            },
                        )
                    }
                }

                CollectionTab.PLACES -> {
                    // A two-column grid: saved places are pictures first, so the list layout
                    // spent a full row per thumbnail. Deleting stays one tap on the tile.
                    items(items = state.places.chunked(2), key = { row -> row.first().placeId }) { row ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            row.forEach { place ->
                                PlaceTile(
                                    place = place,
                                    cover = covers[place.placeId],
                                    onView = { onViewPlace(place) },
                                    onDelete = {
                                        viewModel.requestDelete(
                                            PendingDelete.Place(place.placeId, place.displayTitle),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            // Keeps the last odd tile the same width as the others.
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                CollectionTab.DISCOVERIES -> itemsIndexed(state.discoveries, key = { _, item -> item.discoveryId }) { index, item ->
                    Appear(index) {
                        DiscoveryCard(
                            discovery = item,
                            onOpen = { onOpenDiscovery(item) },
                            onDelete = {
                                viewModel.requestDelete(
                                    PendingDelete.Discovery(item.discoveryId, item.title),
                                )
                            },
                        )
                    }
                }

                CollectionTab.JOURNAL -> {
                    item {
                        Button(
                            onClick = { creating = true },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text("New journal entry", style = MaterialTheme.typography.labelLarge) }
                    }
                    itemsIndexed(state.journal, key = { _, entry -> entry.entryId }) { index, entry ->
                        Appear(index) {
                            JournalCard(
                                entry = entry,
                                onEdit = { editing = entry },
                                onSummarise = { viewModel.requestSummary(entry) },
                                isSummarising = state.isSummarising,
                                onDelete = {
                                    viewModel.requestDelete(PendingDelete.Journal(entry.entryId, entry.title))
                                },
                            )
                        }
                    }
                }

                CollectionTab.ADVENTURE -> item {
                    AdventureSummaryCard(state)
                }
            }

            item {
                HorizontalDivider()
                OutlinedButton(
                    onClick = { clearConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Clear all local travel data") }
                Text(
                    "Removes saved trips, places, discoveries, journal entries and quest progress " +
                        "from this device. Provider credentials and backend quotas are not touched.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }

    // Consent before the user's own words leave the device.
    state.summariseTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = viewModel::cancelSummary,
            title = { Text("Summarise with AI?") },
            text = {
                Text(
                    "Your entry \"${entry.title.ifBlank { "Untitled entry" }}\" will be sent to " +
                        "the configured AI provider for a summary. The summary is saved in a " +
                        "separate field: your own text is never changed.",
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmSummary) { Text("Send and summarise") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelSummary) { Text("Cancel") }
            },
        )
    }

    state.error?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissError,
            confirmButton = { TextButton(onClick = viewModel::dismissError) { Text("OK") } },
            title = { Text("Could not save") },
            text = { Text(message) },
        )
    }

    (editing != null || creating).let { open ->
        if (open) {
            JournalEditorDialog(
                entry = editing,
                onDismiss = { editing = null; creating = false },
                onSave = { title, body ->
                    viewModel.saveJournalEntry(editing?.entryId, title, body)
                    editing = null
                    creating = false
                },
            )
        }
    }

    state.pendingDelete?.let { target ->
        val label = when (target) {
            is PendingDelete.Trip -> target.title
            is PendingDelete.Place -> target.title
            is PendingDelete.Discovery -> target.title
            is PendingDelete.Journal -> target.title
            is PendingDelete.Everything -> "all local travel data"
        }
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text("Delete?") },
            text = { Text("\"$label\" will be removed from this device. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDelete) { Text("Cancel") }
            },
        )
    }

    if (clearConfirm) {
        AlertDialog(
            onDismissRequest = { clearConfirm = false },
            title = { Text("Clear all local travel data?") },
            text = {
                Text(
                    "Deletes every saved trip, place, discovery, journal entry and quest record " +
                        "on this device. Your provider keys and backend quota are not affected.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    clearConfirm = false
                    viewModel.requestDelete(PendingDelete.Everything)
                    viewModel.confirmDelete()
                }) { Text("Clear everything") }
            },
            dismissButton = {
                TextButton(onClick = { clearConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

// ------------------------------------------------------------------------------ cards

@Composable
private fun Appear(index: Int, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay((index.coerceAtMost(6) * 35).toLong())
        shown = true
    }
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 6 },
    ) { content() }
}

@Composable
private fun CollectionCard(content: @Composable () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) { content() }
}

/**
 * Square-ish saved-place tile for the two-column grid.
 *
 * The image is the primary content, so it fills the tile when one exists; otherwise the
 * category glyph carries it. Nothing here invents a statistic — the caption is the stored
 * category and the provider-verified flag.
 */
@Composable
private fun PlaceTile(
    place: SavedPlace,
    cover: PlaceImage?,
    onView: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.clickable(onClick = onView)) {
            Box(Modifier.fillMaxWidth().height(120.dp)) {
                PlaceImageBox(
                    image = cover,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    fallback = { ImagePlaceholderIcon() },
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Remove saved place",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    place.displayTitle,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${place.category.label} · " +
                        if (place.isProviderVerified) "provider record" else "unverified",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Cover band for a collection card. Only drawn when a real image was resolved: a card without
 * one keeps its plain layout rather than reserving space for artwork that does not exist.
 */
@Composable
private fun CollectionCover(cover: PlaceImage?) {
    if (cover == null) return
    Box(Modifier.fillMaxWidth().height(140.dp)) {
        PlaceImageBox(
            image = cover,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            fallback = { ImagePlaceholderIcon() },
        )
    }
}

@Composable
private fun AllFeedCard(
    item: CollectionItem,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    canDelete: Boolean,
) {
    CollectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (canDelete) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove ${item.kind.label}")
                    }
                }
            }
            // The category is always named, so a unified row never hides what it is.
            Text(
                "${item.kind.label} · ${if (item.timestamp > 0) formatDate(item.timestamp) else "quest history"}",
                style = MaterialTheme.typography.labelSmall,
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(onClick = onOpen) { Text("Open") }
        }
    }
}

@Composable
private fun TripCard(
    trip: SavedTrip,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    cover: PlaceImage? = null,
) {
    CollectionCard {
        CollectionCover(cover)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    trip.title.ifBlank { "Untitled trip" },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete trip")
                }
            }
            Text(
                "${trip.stopCount} stops · saved ${formatDate(trip.updatedAtMillis)}",
                style = MaterialTheme.typography.labelSmall,
            )
            if (trip.isStale) {
                Text(
                    "The plan may be out of date. Recalculate the route in Trip.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(
                "Opening a saved trip restores the stored plan; it does not re-run the AI or the router.",
                style = MaterialTheme.typography.labelSmall,
            )
            Button(onClick = onOpen, enabled = trip.stopCount > 0) { Text("Resume trip") }
        }
    }
}

@Composable
private fun PlaceCard(
    place: SavedPlace,
    onView: () -> Unit,
    onDelete: () -> Unit,
    cover: PlaceImage? = null,
) {
    CollectionCard {
        CollectionCover(cover)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Place, contentDescription = null)
                Text(
                    place.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove saved place")
                }
            }
            if (place.address.isNotBlank()) {
                Text(place.address, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "${place.category.label} · ${if (place.isProviderVerified) "provider record" else "unverified"}",
                style = MaterialTheme.typography.labelSmall,
            )
            place.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            OutlinedButton(onClick = onView) { Text("View on map") }
        }
    }
}

@Composable
private fun DiscoveryCard(
    discovery: SavedDiscovery,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    CollectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    discovery.title.ifBlank { discovery.kind.label },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete discovery")
                }
            }
            Text(discovery.kind.label, style = MaterialTheme.typography.labelSmall)
            // The provenance marker is always shown: an opinion is not a mapped place.
            Text(
                discovery.provenance.label +
                    (discovery.uncertainty?.let { " · confidence $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                discovery.body,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
            discovery.notes?.let { Text("Note: $it", style = MaterialTheme.typography.bodySmall) }
            OutlinedButton(onClick = onOpen) { Text("Open") }
        }
    }
}

@Composable
private fun JournalCard(
    entry: JournalEntry,
    onEdit: () -> Unit,
    onSummarise: () -> Unit,
    isSummarising: Boolean,
    onDelete: () -> Unit,
) {
    CollectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.title.ifBlank { "Untitled entry" },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete entry")
                }
            }
            Text(formatDate(entry.createdAtMillis), style = MaterialTheme.typography.labelSmall)
            Text(
                entry.body,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            entry.aiSummary?.let { summary ->
                Text("AI summary", style = MaterialTheme.typography.labelSmall)
                Text(summary, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Written by AI from your own entry. Your text above is unchanged.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onEdit) { Text("Edit") }
                // Opening this shows a consent dialog; it sends nothing by itself.
                OutlinedButton(
                    onClick = onSummarise,
                    enabled = !isSummarising && entry.body.isNotBlank(),
                ) {
                    Text(if (entry.hasAiSummary) "Re-summarise" else "Summarise with AI")
                }
            }
        }
    }
}

@Composable
private fun AdventureSummaryCard(state: TripsUiState) {
    val completed = state.quests.count { it.status == com.deradoesstuff.wanderlens.domain.model.QuestStatus.COMPLETED }
    val active = state.quests.count { it.status == com.deradoesstuff.wanderlens.domain.model.QuestStatus.ACTIVE }
    CollectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Star, contentDescription = null)
                Text(
                    "Adventure history",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text("$completed completed · $active active", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Open the Quest tab for levels, XP and achievements.",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun JournalEditorDialog(
    entry: JournalEntry?,
    onDismiss: () -> Unit,
    onSave: (title: String, body: String) -> Unit,
) {
    var title by remember { mutableStateOf(entry?.title.orEmpty()) }
    var body by remember { mutableStateOf(entry?.body.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry == null) "New journal entry" else "Edit entry") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text("Title") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(4000) },
                    label = { Text("What happened?") },
                    minLines = 4,
                )
                Text(
                    "Your own words are saved as written. Any AI summary is stored separately.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, body) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun formatDate(millis: Long): String {
    if (millis <= 0) return "just now"
    return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(millis))
}
