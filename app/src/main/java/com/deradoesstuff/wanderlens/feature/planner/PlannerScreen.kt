package com.deradoesstuff.wanderlens.feature.planner

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.deradoesstuff.wanderlens.core.designsystem.LocationSharePill
import com.deradoesstuff.wanderlens.core.designsystem.ScoutAvatar
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMascot
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.core.designsystem.TactileMotion
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import com.deradoesstuff.wanderlens.core.designsystem.rememberTactileFeedback
import com.deradoesstuff.wanderlens.core.designsystem.tactilePress
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deradoesstuff.wanderlens.BuildConfig
import com.deradoesstuff.wanderlens.core.location.LocationUpdate
import com.deradoesstuff.wanderlens.core.permissions.LocationPermissionState
import com.deradoesstuff.wanderlens.data.location.FusedLocationProviderImpl
import com.deradoesstuff.wanderlens.data.repository.BackendAiRepository
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AiMessage
import com.deradoesstuff.wanderlens.domain.model.AiRole
import com.deradoesstuff.wanderlens.domain.model.AiRoute
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.VerifiedPlace
import com.deradoesstuff.wanderlens.domain.model.isRetryable
import com.deradoesstuff.wanderlens.domain.model.userFacingMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Minimal AI travel assistant inside the Planner tab.
 *
 * This is intentionally not the P5 itinerary planner: it is a reusable grounded chat surface with
 * explicit provenance (provider, model, fallback, grounding), verified place cards and honest
 * uncertainty indicators.
 */
@Composable
fun PlannerScreen(
    modifier: Modifier = Modifier,
    onViewPlaceOnMap: (VerifiedPlace) -> Unit = {},
    /** Show a generated itinerary's route on the Explore map. */
    onViewRoute: (ItineraryOverlay) -> Unit = {},
    /** Open the Tour Guide for one of the trip's destinations. */
    onOpenGuide: (PlaceRecommendation) -> Unit = {},
    viewModel: PlannerViewModel = defaultPlannerViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val explore by viewModel.explore.collectAsStateWithLifecycle()
    val trip by viewModel.trip.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current

    // Switching "Share location" on must ask the system first: without this request the switch
    // flipped on but every fix was refused, so the Planner reported "no fix available".
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        viewModel.onShareLocationChange(
            results[LocationPermissionState.PERMISSION_FINE_LOCATION] == true ||
                results[LocationPermissionState.PERMISSION_COARSE_LOCATION] == true,
        )
    }

    // Keep the newest message visible without hijacking manual scrolling.
    LaunchedEffect(state.messages.size, state.isSending) {
        val target = state.messages.size + if (state.isSending) 1 else 0
        if (target > 0) listState.animateScrollToItem(target - 1)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        StatusBar(
            state = state,
            mode = explore.mode,
            onModeChange = { viewModel.setMode(it) },
            onNewConversation = viewModel::newConversation,
            onRefresh = viewModel::refresh,
        )
        HorizontalDivider()

        if (explore.mode == PlannerMode.EXPLORE) {
            SmartExploreContent(
                state = explore,
                onQueryChange = { viewModel.onExploreQueryChange(it) },
                onSearch = {
                    keyboard?.hide()
                    viewModel.search()
                },
                onCancel = { viewModel.cancelSearch() },
                onRetry = { viewModel.retrySearch() },
                onDismissError = { viewModel.dismissExploreError() },
                onTransportChange = { viewModel.onTransportFilterChange(it) },
                onViewOnMap = { place ->
                    // Reuse the existing place-card → map contract.
                    onViewPlaceOnMap(
                        VerifiedPlace(
                            placeId = place.placeId,
                            name = place.displayTitle,
                            formattedAddress = place.verified.formattedAddress,
                            point = place.point,
                            city = place.verified.city,
                            district = place.verified.district,
                            country = place.verified.country,
                            openingHours = place.verified.openingHours,
                            attribution = place.attribution,
                        ),
                    )
                },
                onAddToTrip = { viewModel.addToTrip(it) },
                onRemoveFromTrip = { viewModel.removeFromTrip(it) },
                onMoveInTrip = { id, offset -> viewModel.moveInTrip(id, offset) },
                onClearTrip = { viewModel.clearTrip() },
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        if (explore.mode == PlannerMode.TRIP) {
            TripContent(
                state = trip,
                onPromptChange = { viewModel.onTripPromptChange(it) },
                onGenerate = {
                    keyboard?.hide()
                    viewModel.generateTrip()
                },
                onRecalculate = { viewModel.recalculateTripRoute() },
                onCancel = { viewModel.cancelTripGeneration() },
                onRetry = { viewModel.retryTrip() },
                onDismiss = { viewModel.dismissTripNotice() },
                onSetTransport = { viewModel.setTripTransport(it) },
                onSetDepartureTime = { viewModel.setDepartureTime(it) },
                onSetAvailableMinutes = { viewModel.setAvailableMinutes(it) },
                onSetVisitMinutes = { id, minutes -> viewModel.setVisitMinutes(id, minutes) },
                onRemoveStop = { viewModel.removeFromTrip(it) },
                onMoveStop = { id, offset -> viewModel.moveInTrip(id, offset) },
                onViewRoute = { itinerary -> onViewRoute(itinerary.toOverlay()) },
                onUseMyLocation = { viewModel.useMyLocationAsTripOrigin() },
                onClearOrigin = { viewModel.setOrigin(null) },
                // Adding stops reuses the Discover surface rather than duplicating search.
                onAddStops = { viewModel.setMode(PlannerMode.EXPLORE) },
                onNewTrip = { viewModel.newTrip() },
                onClearStops = { viewModel.clearTrip() },
                onOpenGuide = onOpenGuide,
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        if (state.isEmpty && !state.isSending) {
            EmptyState(
                connection = state.connection,
                onRefresh = viewModel::refresh,
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 16.dp,
                    vertical = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.messages, key = { it.id }) { message ->
                    MessageBlock(message)
                }
                if (state.isSending) {
                    item(key = "pending") { PendingRow() }
                }
            }
        }

        state.notice?.let { notice ->
            NoticeRow(notice, onDismiss = viewModel::dismissError)
        }

        state.error?.let { error ->
            ErrorBanner(
                error = error,
                canRetry = state.canRetry && error.isRetryable,
                onRetry = viewModel::retry,
                onDismiss = viewModel::dismissError,
            )
        }

        InputBar(
            state = state,
            onInputChange = viewModel::onInputChange,
            onSend = {
                keyboard?.hide()
                viewModel.send()
            },
            onCancel = viewModel::cancel,
            onShareLocationChange = { enabled ->
                if (!enabled) {
                    viewModel.onShareLocationChange(false)
                } else if (context.hasLocationPermission()) {
                    viewModel.onShareLocationChange(true)
                } else {
                    permissionLauncher.launch(
                        arrayOf(
                            LocationPermissionState.PERMISSION_FINE_LOCATION,
                            LocationPermissionState.PERMISSION_COARSE_LOCATION,
                        ),
                    )
                }
            },
        )
    }
}

// ------------------------------------------------------------------------------- status bar
@Composable
private fun StatusBar(
    state: PlannerUiState,
    mode: PlannerMode,
    onModeChange: (PlannerMode) -> Unit,
    onNewConversation: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ConnectionDot(state.connection)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = when (state.connection) {
                        BackendConnection.CHECKING -> "Checking backend…"
                        BackendConnection.ONLINE -> "Backend online"
                        BackendConnection.OFFLINE -> "Backend offline"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                ProviderLine(state)
            }
            if (state.connection == BackendConnection.OFFLINE) {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reconnect to backend")
                }
            }
            if (!state.isEmpty && mode == PlannerMode.CHAT) {
                IconButton(onClick = onNewConversation) {
                    Icon(Icons.Default.Add, contentDescription = "New conversation")
                }
            }
        }
        // Mode switcher: chat stays available alongside Smart Explore and the Trip surface.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WanderLensChip(
                selected = mode == PlannerMode.CHAT,
                onClick = { onModeChange(PlannerMode.CHAT) },
                label = "Ask",
            )
            WanderLensChip(
                selected = mode == PlannerMode.EXPLORE,
                onClick = { onModeChange(PlannerMode.EXPLORE) },
                label = "Discover",
            )
            WanderLensChip(
                selected = mode == PlannerMode.TRIP,
                onClick = { onModeChange(PlannerMode.TRIP) },
                label = "Trip",
            )
        }
    }
}

@Composable
private fun ConnectionDot(connection: BackendConnection) {
    val color = when (connection) {
        BackendConnection.ONLINE -> MaterialTheme.colorScheme.primary
        BackendConnection.OFFLINE -> MaterialTheme.colorScheme.error
        BackendConnection.CHECKING -> MaterialTheme.colorScheme.outline
    }
    Box(
        Modifier
            .size(10.dp)
            .background(color, CircleShape),
    )
}

/**
 * Neutral availability line.
 *
 * Model and provider names are deliberately hidden: the backend may route to any
 * approved model, and users should not have to reason about which one answered.
 */
@Composable
private fun ProviderLine(state: PlannerUiState) {
    val label = when {
        state.status != null -> "AI assistant ready"
        state.connection == BackendConnection.ONLINE -> "AI status unavailable"
        else -> "Local AI assistant"
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

// ----------------------------------------------------------------------------- empty / states
@Composable
private fun EmptyState(
    connection: BackendConnection,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Scout waves when connected and looks worried when the backend is unreachable.
        ScoutMascot(
            mood = if (connection == BackendConnection.OFFLINE) ScoutMood.Oops else ScoutMood.Happy,
            modifier = Modifier.size(132.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text("Ask about a place", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (connection) {
                BackendConnection.OFFLINE ->
                    "The WanderLens backend is not reachable. Start it locally, then reconnect. " +
                        "Emulators use 10.0.2.2; physical devices need `adb reverse tcp:8000 tcp:8000`."
                else ->
                    "Answers about places and routes come from verified map data. " +
                        "If data cannot be verified, the assistant says so instead of guessing."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (connection == BackendConnection.OFFLINE) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onRefresh) { Text("Reconnect") }
        }
    }
}

@Composable
private fun PendingRow() {
    // Figma frame 14: thinking Scout, status line, shimmering skeleton where the reply will land.
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        ScoutAvatar(size = 32.dp, mood = ScoutMood.Thinking, animated = true)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Consulting verified map data…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            com.deradoesstuff.wanderlens.core.designsystem.SkeletonLines(Modifier.fillMaxWidth())
        }
    }
}

// ------------------------------------------------------------------------------ message block
@Composable
private fun MessageBlock(message: AiMessage) {
    val isUser = message.role == AiRole.USER
    // New messages rise and fade in from their own side.
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.tween(280)) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = enter.value
                translationY = (1f - enter.value) * 24f
                translationX = (1f - enter.value) * (if (isUser) 24f else -24f)
            },
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // Scout speaks for the assistant, as in the Figma chat.
            if (!isUser) ScoutAvatar(size = 32.dp)
            Surface(
                color = if (isUser) {
                    MaterialTheme.colorScheme.primary
                } else {
                    // Figma: Scout's replies sit on the page, no bubble.
                    androidx.compose.ui.graphics.Color.Transparent
                },
                contentColor = if (isUser) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = null,
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = if (isUser) 16.dp else 4.dp,
                    bottomEnd = if (isUser) 4.dp else 16.dp,
                ),
                modifier = if (isUser) Modifier.fillMaxWidth(0.85f) else Modifier.weight(1f),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                    if (!isUser) {
                        Spacer(Modifier.height(8.dp))
                        GroundingChip(message.grounding)
                    }
                }
            }
        }

        if (message.places.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            message.places.forEach { place ->
                PlaceCard(place)
                Spacer(Modifier.height(8.dp))
            }
        }

        message.route?.let { route ->
            Spacer(Modifier.height(4.dp))
            RouteCard(route)
        }

        if (message.warnings.isNotEmpty() || message.limitations.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Caveats(message.warnings + message.limitations)
        }

        if (message.sources.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = message.sources.joinToString(" · ") { source ->
                    source.attribution ?: source.detail
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

    }
}

/** Grounding badge: makes the difference between verified data and a model suggestion obvious. */
@Composable
private fun GroundingChip(grounding: AiGrounding) {
    val (label, color) = when (grounding) {
        AiGrounding.VERIFIED -> "Verified with map data" to MaterialTheme.colorScheme.primary
        AiGrounding.PARTIAL -> "Partly verified" to MaterialTheme.colorScheme.tertiary
        AiGrounding.UNVERIFIED -> "Unverified — no map data" to MaterialTheme.colorScheme.error
        AiGrounding.UNKNOWN -> "Grounding unknown" to MaterialTheme.colorScheme.outline
    }
    Surface(color = color.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

@Composable
private fun PlaceCard(place: VerifiedPlace) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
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
                    place.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (place.displaySubtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    place.displaySubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = buildString {
                    append("Verified place · ${place.category.label}")
                    place.openingHours?.let { append(" · $it") }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            place.attribution?.let { attribution ->
                Text(
                    attribution,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RouteCard(route: AiRoute) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Route · ${route.modeLabel}", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${formatDistance(route.distanceMeters)} routed · " +
                    formatDuration(route.durationSeconds),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "Straight-line: ${formatDistance(route.straightLineDistanceMeters)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            route.attribution?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Caveats(items: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEach { item ->
            Text(
                "• $item",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoticeRow(notice: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            notice,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss notice")
        }
    }
}

@Composable
private fun ErrorBanner(
    error: AiError,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                error.userFacingMessage(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRetry) {
                    TextButton(onClick = onRetry) { Text("Retry") }
                }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

// --------------------------------------------------------------------------------- input bar
@Composable
private fun InputBar(
    state: PlannerUiState,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onShareLocationChange: (Boolean) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LocationSharePill(
                        enabled = state.shareLocation,
                        onToggle = onShareLocationChange,
                        activeLabel = "Location on",
                        inactiveLabel = "Location off",
                    )
                    Text(
                        text = if (state.shareLocation) {
                            "GPS sent with this request only"
                        } else {
                            "Tap to share GPS with this request"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextField(
                            value = state.input,
                            onValueChange = onInputChange,
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text(
                                    "Tweak the plan…",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            maxLines = 4,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSend() }),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                        )
                        val haptics = rememberTactileFeedback()
                        val actionInteraction = remember { MutableInteractionSource() }
                        val actionReadyScale by animateFloatAsState(
                            targetValue = if (state.canSend || state.isSending) 1f else 0.86f,
                            animationSpec = TactileMotion.popSpring(),
                            label = "send-ready-scale",
                        )
                        if (state.isSending) {
                            FilledIconButton(
                                onClick = {
                                    haptics.tick()
                                    onCancel()
                                },
                                interactionSource = actionInteraction,
                                modifier = Modifier
                                    .size(40.dp)
                                    .tactilePress(actionInteraction, pressedScale = 0.88f)
                                    .graphicsLayer {
                                        scaleX = actionReadyScale
                                        scaleY = actionReadyScale
                                    },
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel request")
                            }
                        } else {
                            FilledIconButton(
                                onClick = {
                                    haptics.confirm()
                                    onSend()
                                },
                                enabled = state.canSend,
                                interactionSource = actionInteraction,
                                modifier = Modifier
                                    .size(40.dp)
                                    .tactilePress(actionInteraction, pressedScale = 0.88f)
                                    .graphicsLayer {
                                        scaleX = actionReadyScale
                                        scaleY = actionReadyScale
                                    },
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send message",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ helpers
internal fun formatDistance(meters: Double): String =
    if (meters >= 1000) "%.1f km".format(meters / 1000) else "${meters.toInt()} m"

internal fun formatDuration(seconds: Double): String {
    val minutes = (seconds / 60).toInt()
    return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
}

/**
 * Default ViewModel wiring. The base URL comes from BuildConfig (blank = auto-probe) and the
 * location source is only collected when the user enables sharing.
 */
@Composable
private fun defaultPlannerViewModel(): PlannerViewModel {
    val context = LocalContext.current
    return viewModel(
        factory = PlannerViewModel.factory(
            repository = BackendAiRepository(configuredBaseUrl = BuildConfig.AI_BACKEND_BASE_URL),
            locationSource = {
                val provider = FusedLocationProviderImpl(context.applicationContext)
                withTimeoutOrNull(5.seconds) {
                    provider.locationUpdates()
                        .first { it is LocationUpdate.Fix }
                        .let { (it as LocationUpdate.Fix).location.point }
                }
            },
        ),
    )
}

/** True when either foreground location permission is already granted. */
private fun Context.hasLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(
        this,
        LocationPermissionState.PERMISSION_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            this,
            LocationPermissionState.PERMISSION_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

