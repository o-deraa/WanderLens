package com.deradoesstuff.wanderlens.feature.guide

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton
import com.deradoesstuff.wanderlens.core.designsystem.SegmentedTabs
import com.deradoesstuff.wanderlens.core.designsystem.WanderChip
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import com.deradoesstuff.wanderlens.core.designsystem.LocationSharePill
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deradoesstuff.wanderlens.core.designsystem.ImagePlaceholderIcon
import com.deradoesstuff.wanderlens.core.designsystem.PlaceImageBox
import com.deradoesstuff.wanderlens.data.image.PlaceImages
import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
import com.deradoesstuff.wanderlens.domain.model.AnalysisConfidence
import com.deradoesstuff.wanderlens.domain.model.GuideDepth
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuideInterest
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.isRetryable
import kotlinx.coroutines.launch

/**
 * Personal tour guide (P7.7).
 *
 * One destination per visit. The screen composes three things that must not be confused:
 * provider facts about the place, AI explanation of it (clearly labelled), and the reader
 * that turns that explanation into speech. Audio never regenerates content.
 */
@Composable
fun TourGuideScreen(
    destination: GuideDestination,
    itineraryStops: List<GuideDestination> = emptyList(),
    visitMinutes: Int? = null,
    onBack: () -> Unit,
    viewModel: TourGuideViewModel,
    /** Open a discovered nearby place on the Explore map. */
    onViewOnMap: (PlaceRecommendation) -> Unit = {},
    /** Append a discovered nearby place to the trip draft. */
    onAddToTrip: (PlaceRecommendation) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Start (or restart) the session when the destination changes. Keyed on the id so a
    // recomposition cannot reset a guide the user just generated.
    LaunchedEffect(destination.placeId) {
        viewModel.start(destination, itineraryStops, visitMinutes)
    }

    // Leaving the foreground stops speech: narration is not a background service.
    LifecycleStartEffect(destination.placeId) {
        onStopOrDispose { viewModel.onScreenHidden() }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stop() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        GuideHeader(
            state = state,
            onBack = onBack,
            onPreviousStop = viewModel::previousStop,
            onNextStop = viewModel::nextStop,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { DestinationCard(state) }

            item { ControlsCard(state, viewModel) }

            state.error?.let { error ->
                item { ErrorCard(error, onRetry = viewModel::generate, onDismiss = viewModel::dismissError) }
            }

            if (state.isLoading) {
                item { LoadingRow("Writing your guide…", onCancel = viewModel::cancelGeneration) }
            }

            state.guide?.let { guide ->
                if (guide.body.isEmpty) {
                    item { Notice("The guide came back empty. Try regenerating or a different depth.") }
                } else {
                    item { AudioBar(state, viewModel) }
                    item { GuideSection("Introduction", guide.body.introduction) }
                    item { GuideSection("History and culture", guide.body.historyAndCulture) }
                    item { GuideBullets("Characteristics", guide.body.characteristics) }
                    item { GuideBullets("What to look for", guide.body.thingsToObserve) }
                    item { GuideBullets("Practical tips", guide.body.practicalTips) }
                    items(guide.body.narration, key = { it.title + it.text.take(12) }) { section ->
                        GuideSection(section.title.ifBlank { "Story" }, section.text)
                    }
                    if (guide.limitations.isNotEmpty() || guide.warnings.isNotEmpty()) {
                        item { HonestyCard(guide.warnings, guide.limitations, guide.assumptions) }
                    }
                }
            }

            item { AskSection(state, viewModel) }

            item { NearbySection(state, viewModel, onViewOnMap, onAddToTrip) }
        }
    }
}

@Composable
private fun GuideHeader(
    state: TourGuideUiState,
    onBack: () -> Unit,
    onPreviousStop: () -> Unit,
    onNextStop: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    text = state.destination.name.ifBlank { "Tour guide" },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                state.itineraryPositionLabel?.let { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Previous/Next stop are explicit actions; proximity never advances the trip.
            IconButton(onClick = onPreviousStop, enabled = state.hasPreviousStop) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous stop")
            }
            IconButton(onClick = onNextStop, enabled = state.hasNextStop) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next stop")
            }
        }
    }
}

@Composable
private fun DestinationCard(state: TourGuideUiState) {
    val destination = state.destination
    // Figma frame 05: provider tags, large title, then the facts line. No card chrome.
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (destination.categories.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    destination.categories.take(3).forEach { tag ->
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Text(
                                tag.substringAfterLast('.').replace('_', ' ').replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = destination.name.ifBlank { "This place" },
                style = MaterialTheme.typography.headlineMedium,
            )
            if (destination.formattedAddress.isNotBlank()) {
                Text(
                    text = destination.formattedAddress,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = if (destination.isProviderVerified) {
                    "Location from the map provider"
                } else {
                    "Location supplied by the app, not re-verified by the map provider"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Only when the provider returned hours; never invented.
            destination.openingHours?.let { hours ->
                Text("Hours (provider): $hours", style = MaterialTheme.typography.bodySmall)
            }
            state.visitMinutes?.let { minutes ->
                Text("Planned visit: $minutes min", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ControlsCard(state: TourGuideUiState, viewModel: TourGuideViewModel) {
    var languageOpen by remember { mutableStateOf(value = false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Guide settings", style = MaterialTheme.typography.labelLarge)

            // Language: a fixed list keeps the choice supported by an installed voice.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Language", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { languageOpen = !languageOpen }) {
                    Text(state.language)
                }
            }
            if (languageOpen) {
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    TourGuideViewModel.LANGUAGES.forEach { option ->
                        TextButton(
                            onClick = { viewModel.setLanguage(option); languageOpen = false },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(option) }
                    }
                }
            }

            Text("Depth", style = MaterialTheme.typography.bodyMedium)
            SegmentedTabs(
                options = GuideDepth.entries,
                selected = state.depth,
                onSelect = viewModel::setDepth,
                label = { it.label },
            )

            Text("Interests", style = MaterialTheme.typography.bodyMedium)
            // A plain Row cannot wrap, so the last chip was squeezed to zero width and its
            // label stacked one character per line. FlowRow lets the chips wrap instead.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GuideInterest.entries.forEach { interest ->
                    WanderChip(
                        label = interest.label,
                        selected = interest in state.interests,
                        onClick = { viewModel.toggleInterest(interest) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LocationSharePill(
                    enabled = state.locationShared,
                    onToggle = viewModel::setLocationShared,
                    activeLabel = "Location on",
                    inactiveLabel = "Location off",
                )
                Text(
                    "Off by default. Used only while this screen is open.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }

            PrimaryButton(
                text = if (state.hasGuide) "Regenerate guide" else "Generate guide",
                icon = WanderLensIcons.Sparkle,
                onClick = viewModel::generate,
                enabled = state.canGenerate,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Your destination and request are sent to the WanderLens backend, which " +
                    "uses Google or Groq to write the guide.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AudioBar(state: TourGuideUiState, viewModel: TourGuideViewModel) {
    // Figma "The story" card: ink surface, big round play button, waveform that moves while speaking.
    val playing = state.narrationStatus == NarrationStatus.PLAYING
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    onClick = { if (playing) viewModel.pause() else viewModel.play() },
                    enabled = state.canNarrate,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onPrimary,
                    contentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (playing) Icons.Default.Close else Icons.Default.PlayArrow,
                            contentDescription = if (playing) "Pause" else "Play",
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("The story", style = MaterialTheme.typography.titleMedium)
                    Waveform(playing, Modifier.fillMaxWidth().height(24.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = viewModel::previousSection) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous section")
                }
                IconButton(onClick = viewModel::nextSection) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next section")
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { viewModel.setSpeed(if (state.narrationSpeed >= 1.2f) 1.0f else state.narrationSpeed + 0.25f) },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary),
                ) {
                    Text("${state.narrationSpeed}×", style = MaterialTheme.typography.labelMedium)
                }
            }
            state.narrationMessage?.let { message ->
                Text(text = message, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = "Uses your device's text-to-speech voice. The written guide stays available if audio is not.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
            )
        }
    }
}

/** Bars that breathe while narration plays and rest flat when paused. Decorative only. */
@Composable
private fun Waveform(active: Boolean, modifier: Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing),
        ),
        label = "wave-phase",
    )
    val level by androidx.compose.animation.core.animateFloatAsState(if (active) 1f else 0.25f, label = "wave-level")
    val color = MaterialTheme.colorScheme.onPrimary
    androidx.compose.foundation.Canvas(modifier) {
        val bars = 32
        val gap = size.width / bars
        repeat(bars) { i ->
            val wave = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin(phase + i * 0.55f) * kotlin.math.cos(i * 0.9f))
            val h = size.height * (0.15f + 0.85f * wave * level)
            drawLine(
                color.copy(alpha = 0.85f),
                androidx.compose.ui.geometry.Offset(i * gap + gap / 2, (size.height - h) / 2),
                androidx.compose.ui.geometry.Offset(i * gap + gap / 2, (size.height + h) / 2),
                strokeWidth = gap * 0.45f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun GuideSection(title: String, text: String) {
    if (text.isBlank()) return
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun GuideBullets(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        items.forEach { item ->
            Row(Modifier.padding(top = 2.dp)) {
                Text("• ", style = MaterialTheme.typography.bodyMedium)
                Text(item, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun HonestyCard(
    warnings: List<String>,
    limitations: List<String>,
    assumptions: List<String>,
) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Good to know", style = MaterialTheme.typography.labelLarge)
            assumptions.forEach { Notice(it) }
            warnings.forEach { Notice(it) }
            limitations.forEach { Notice(it) }
        }
    }
}

@Composable
private fun AskSection(state: TourGuideUiState, viewModel: TourGuideViewModel) {
    var input by remember(state.destination.placeId) { mutableStateOf("") }
    LaunchedEffect(state.askInput) { input = state.askInput }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text("Ask your guide", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            "Questions stay about this destination. Starting a different guide clears them.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        state.history.forEach { turn ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Same black user bubble as the Plan chat.
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(turn.question, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                }
                when {
                    turn.isError -> Notice("That answer failed. You can retry it.")
                    turn.answer != null -> {
                        Text(turn.answer.answer, style = MaterialTheme.typography.bodyMedium)
                        if (turn.answer.uncertainty == AnalysisConfidence.LOW) {
                            Text(
                                "Low certainty",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> LoadingRow("Thinking…", onCancel = viewModel::cancelAnswer)
                }
            }
        }

        state.answerError?.let { error ->
            ErrorCard(error, onRetry = viewModel::retryAnswer) { viewModel.setAskInput("") }
        }

        // Figma suggestion chips: prompts only; they fill the box and send nothing by themselves.
        if (state.history.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("Why is it famous?", "What should I look for?", "Best time to visit?").forEach { q ->
                    WanderChip(label = q, selected = false, onClick = {
                        input = q
                        viewModel.setAskInput(q)
                    })
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(TourGuideUiState.MAX_QUESTION_CHARS); viewModel.setAskInput(input) },
                placeholder = { Text("Ask about this place") },
                modifier = Modifier.weight(1f),
                maxLines = 3,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
            )
            IconButton(
                onClick = {
                    viewModel.setAskInput(input)
                    viewModel.ask()
                    input = ""
                },
                enabled = input.isNotBlank() && !state.isAnswering,
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send question")
            }
        }
    }
}

@Composable
private fun NearbySection(
    state: TourGuideUiState,
    viewModel: TourGuideViewModel,
    onViewOnMap: (PlaceRecommendation) -> Unit,
    onAddToTrip: (PlaceRecommendation) -> Unit,
) {
    // Photos for the discovered rows, resolved once per place id from the provider record. A
    // place with no article photo simply keeps the placeholder; nothing is invented.
    val context = LocalContext.current
    val images = remember { PlaceImages(context.applicationContext) }
    val nearbyImages = remember { androidx.compose.runtime.mutableStateMapOf<String, PlaceImage>() }
    val nearbyTargets = remember(state.nearby) {
        state.nearby?.recommendations?.map { it.placeId to it.displayTitle }.orEmpty()
    }
    LaunchedEffect(nearbyTargets) {
        nearbyTargets.forEach { (id, title) ->
            if (nearbyImages.containsKey(id)) return@forEach
            images.imageFor(id, title)?.let { nearbyImages[id] = it }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text("Discover nearby", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        // The backend cannot invent a category; a query with no kind of place in it returns
        // nothing by design. So the user types what they want and that exact text is sent.
        OutlinedTextField(
            value = state.nearbyPrompt,
            onValueChange = viewModel::setNearbyPrompt,
            placeholder = { Text("What are you looking for? e.g. temples, coffee") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = viewModel::discoverNearby,
            enabled = !state.isLoadingNearby && state.nearbyPrompt.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Find places near ${state.destination.name.ifBlank { "here" }}")
        }
        if (state.isLoadingNearby) {
            LoadingRow("Searching nearby…", onCancel = null)
        }

        state.nearby?.let { result ->
            if (result.isEmpty) {
                Notice("No provider-backed places were found nearby.")
            } else {
                Text(
                    "Matches what you asked for · provider places only",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                result.recommendations.forEach { place ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(place.displayTitle, style = MaterialTheme.typography.bodyLarge)
                                if (place.verified.subtitle.isNotBlank()) {
                                    Text(
                                        place.verified.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                place.verified.openingHours?.let { hours ->
                                    Text("Hours (provider): $hours", style = MaterialTheme.typography.labelSmall)
                                }
                                // Reuses the same contracts Lens and the Planner already drive, so a
                                // discovered place behaves like any other provider place.
                                Row {
                                    TextButton(onClick = { onViewOnMap(place) }) { Text("View on map") }
                                    TextButton(onClick = { onAddToTrip(place) }) { Text("Add to trip") }
                                }
                            }
                            // Photo resolved the same way as Explore/Quests. A place with no
                            // article photo keeps its row: the placeholder is drawn, not a gap.
                            Box(
                                Modifier
                                    .padding(start = 8.dp)
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                            ) {
                                PlaceImageBox(
                                    image = nearbyImages[place.placeId],
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                    fallback = { ImagePlaceholderIcon() },
                                )
                            }
                        }
                    }
                }
            }
            result.limitations.forEach { Notice(it) }
        }
    }
}

@Composable
private fun LoadingRow(message: String, onCancel: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp))
        Text(message, modifier = Modifier.padding(start = 10.dp).weight(1f), style = MaterialTheme.typography.bodyMedium)
        // A short call has nothing to cancel; only long generations offer it.
        onCancel?.let { TextButton(onClick = it) { Text("Cancel") } }
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ErrorCard(error: AiError, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = error.userMessage(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Row {
                if (error.isRetryable) TextButton(onClick = onRetry) { Text("Retry") }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

/** Human-readable failure text. Raw provider text is never shown. */
internal fun AiError.userMessage(): String = when (this) {
    is AiError.Unavailable -> "The guide service is unavailable right now. Try again shortly."
    is AiError.QuotaExhausted ->
        retryAfterSeconds?.let { "The guide service is busy. Try again in about ${it}s." }
            ?: "The daily free AI limit is used up. Try again later."
    is AiError.Timeout -> "The guide took too long. Try again."
    is AiError.NetworkUnavailable -> "Could not reach the WanderLens backend. Check that it is running."
    is AiError.InvalidRequest -> message
    is AiError.SessionRejected -> "Your session has ended. Sign in again."
    is AiError.ProviderError -> "The guide service had a problem. Try again."
    is AiError.MalformedResponse -> "The guide could not be read. Try generating it again."
    AiError.Cancelled -> "Cancelled."
    is AiError.Unknown -> "The guide failed. Try again."
}
