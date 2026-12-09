package com.deradoesstuff.wanderlens.feature.quest

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.deradoesstuff.wanderlens.core.designsystem.ScoutAvatar
import com.deradoesstuff.wanderlens.core.designsystem.ScoutEmptyState
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMascot
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.core.designsystem.ScoutTipCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deradoesstuff.wanderlens.domain.model.Achievement
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestObjective
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.model.QuestValidationType
import com.deradoesstuff.wanderlens.feature.lens.ImageProcessing
import com.deradoesstuff.wanderlens.feature.lens.LensCameraController
import com.deradoesstuff.wanderlens.feature.lens.LensImageStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Adventure dashboard (P8.6).
 *
 * Every number on this screen comes from [QuestUiState] or the local repository: nothing here
 * estimates XP, level progress or achievements. Provider-backed destinations are the only ones
 * that offer Map / Trip / Guide actions, because those are the only coordinates that exist.
 */
@Composable
fun QuestScreen(
    viewModel: QuestViewModel,
    modifier: Modifier = Modifier,
    /** Focus a quest's provider-backed destination on the Explore map. */
    onViewOnMap: (Place) -> Unit = {},
    /** Append a provider-backed quest destination to the active trip. */
    onAddToTrip: (PlaceRecommendation) -> Unit = {},
    /** Open the Tour Guide for a provider-backed quest destination. */
    onOpenGuide: (Place) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Transient UI selection: which quest is expanded, and which objective wants a photo.
    var openQuestId by remember { mutableStateOf<String?>(null) }
    var photoObjective by remember { mutableStateOf<Pair<String, QuestObjective>?>(null) }

    val openQuest = state.quests.firstOrNull { it.id == openQuestId }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ProfileCard(state) }

        if ((state.error != null) || (state.notice != null) || (state.rewardMessage != null)) {
            item {
                FeedbackCard(
                    error = state.error,
                    notice = state.notice,
                    reward = state.rewardMessage,
                    onDismiss = viewModel::dismissFeedback,
                )
            }
        }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuestTab.entries.forEach { tab ->
                    FilterChip(
                        selected = state.tab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        label = { Text(tab.label) },
                    )
                }
            }
        }

        if (state.tab != QuestTab.ACHIEVEMENTS) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuestCategory.entries.forEach { category ->
                        FilterChip(
                            selected = state.categoryFilter == category,
                            onClick = {
                                viewModel.setCategoryFilter(
                                    if (state.categoryFilter == category) null else category,
                                )
                            },
                            label = { Text(category.label) },
                        )
                    }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuestDifficulty.entries.forEach { difficulty ->
                        FilterChip(
                            selected = state.difficultyFilter == difficulty,
                            onClick = {
                                viewModel.setDifficultyFilter(
                                    if (state.difficultyFilter == difficulty) null else difficulty,
                                )
                            },
                            label = { Text("${difficulty.label} · ${difficulty.xpReward} XP") },
                        )
                    }
                }
            }
        }

        if (state.tab == QuestTab.AVAILABLE) {
            item {
                DiscoverCard(state, viewModel)
            }
            if (state.activeCount == 0 && state.available.isNotEmpty() && !state.isBusy) {
                item {
                    ScoutTipCard(
                        text = "Accept a quest below to start earning XP — check in on location or snap a photo to finish.",
                        mood = ScoutMood.Happy,
                    )
                }
            }
        }

        if (state.isBusy) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScoutAvatar(size = 36.dp, mood = ScoutMood.Thinking, animated = true)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.isGenerating) "Generating quests…" else "Checking your photo…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (state.isGenerating) {
                        TextButton(onClick = viewModel::cancelGeneration) { Text("Cancel") }
                    }
                }
            }
        }

        if (state.tab == QuestTab.ACHIEVEMENTS) {
            items(state.profile.unlockedAchievements.size) { index ->
                AchievementRow(state.profile.unlockedAchievements[index])
            }
        } else {
            state.emptyMessage?.let { message ->
                item {
                    ScoutEmptyState(
                        title = "Nothing here yet",
                        body = message,
                        mood = ScoutMood.Sleepy,
                        scoutSize = 120.dp,
                    )
                }
            }
            items(state.visibleQuests, key = { it.id }) { quest ->
                QuestCard(
                    quest = quest,
                    canAccept = state.canAccept,
                    onOpen = { openQuestId = quest.id },

                )
            }
        }

        // The last check-in/photo result belongs to the quest the user was just acting on.
        state.checkInMessage?.let { message ->
            item { InfoCard(message) }
        }
    }

    openQuest?.let { quest ->
        QuestDetailDialog(
            quest = quest,
            canAccept = state.canAccept,
            isSubmittingPhoto = state.isSubmittingPhoto,
            onDismiss = { openQuestId = null },
            onAccept = {
                viewModel.acceptQuest(quest.id)
                openQuestId = null
            },
            onAbandon = { viewModel.abandonQuest(quest.id) },
            onCheckIn = { objectiveId -> viewModel.checkIn(quest.id, objectiveId) },
            onPreviewCheckIn = { objectiveId -> viewModel.previewCheckIn(quest.id, objectiveId) },
            onSelfReport = { objectiveId -> viewModel.completeSelfReported(quest.id, objectiveId) },
            onPhoto = { objective -> photoObjective = quest.id to objective },
            onViewOnMap = quest.providerDestination?.let { place -> { onViewOnMap(place) } },
            onAddToTrip = quest.providerDestination?.let { place ->
                {
                    onAddToTrip(
                        PlaceRecommendation(
                            placeId = place.id,
                            name = place.displayTitle,
                            point = place.point,
                        ),
                    )
                }
            },
            onOpenGuide = quest.providerDestination?.let { place -> { onOpenGuide(place) } },
        )
    }

    photoObjective?.let { (questId, objective) ->
        PhotoEvidenceDialog(
            objective = objective,
            onDismiss = { photoObjective = null },
            onSubmit = { file ->
                viewModel.submitPhoto(file, questId, objective.id, objective.description)
                photoObjective = null
            },
        )
    }
}

// ------------------------------------------------------------------------------- profile

@Composable
private fun ProfileCard(state: QuestUiState) {
    val profile = state.profile
    val animatedProgress by animateFloatAsState(
        targetValue = profile.levelProgressFraction,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "quest-xp-progress",
    )
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Adventure Mode", style = MaterialTheme.typography.titleLarge)
            Text(
                "Level ${profile.level} · ${profile.totalXp} XP",
                style = MaterialTheme.typography.titleMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
            )
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
            )
            Text(
                "${profile.xpInCurrentLevel} / ${profile.xpForNextLevel} XP to level ${profile.level + 1}",
                style = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "${state.activeCount} active · ${profile.questsCompletedCount} completed · " +
                    "${profile.unlockedAchievements.count { it.isUnlocked }} achievements",
                style = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFeatureSettings = "tnum")),
            )
            Text(
                "Local rewards only. Nothing here is a verified or competitive score.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DiscoverCard(state: QuestUiState, viewModel: QuestViewModel) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Discover new quests", style = MaterialTheme.typography.titleMedium)
            Text("Interests (up to 3)", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuestCategory.entries.forEach { category ->
                    FilterChip(
                        selected = category in state.interests,
                        onClick = { viewModel.toggleInterest(category) },
                        label = { Text(category.label) },
                    )
                }
            }
            Text("Difficulty", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuestDifficulty.entries.forEach { difficulty ->
                    FilterChip(
                        selected = state.difficulty == difficulty,
                        onClick = { viewModel.setDifficulty(difficulty) },
                        label = { Text(difficulty.label) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Use my location", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Sends coordinates with this request only. Off by default.",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Switch(
                    checked = state.shareLocation,
                    onCheckedChange = viewModel::setShareLocation,
                )
            }
            Button(
                onClick = viewModel::generateQuests,
                enabled = !state.isGenerating,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Text("  Discover New Quests")
            }
            if (state.activeCount >= QuestUiState.MAX_ACTIVE_QUESTS) {
                Text(
                    "You have ${QuestUiState.MAX_ACTIVE_QUESTS} active quests. Complete or " +
                        "abandon one before accepting another.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            state.disclosures.forEach { line ->
                Text("• $line", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// ---------------------------------------------------------------------------------- quests

@Composable
private fun QuestCard(quest: Quest, canAccept: Boolean, onOpen: () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(quest.title, style = MaterialTheme.typography.titleMedium)
            Text(quest.description, style = MaterialTheme.typography.bodySmall)
            Text(
                "${quest.category.label} · ${quest.difficulty.label} · ${quest.xpReward} XP · " +
                    "about ${quest.estimatedMinutes} min",
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                "Objectives: ${quest.completedObjectivesCount}/${quest.objectives.size}",
                style = MaterialTheme.typography.labelSmall,
            )
            quest.providerDestination?.let { place ->
                Text("At ${place.displayTitle}", style = MaterialTheme.typography.labelSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpen) { Text("Details") }
                if (quest.status == QuestStatus.AVAILABLE) {
                    Button(onClick = onOpen, enabled = canAccept) { Text("Accept") }
                }
            }
        }
    }
}

@Composable
private fun AchievementRow(achievement: Achievement) {
    OutlinedCard(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (achievement.isUnlocked) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (achievement.isUnlocked) Icons.Default.Star else Icons.Default.Warning,
                contentDescription = null,
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(achievement.title, style = MaterialTheme.typography.titleSmall)
                Text(achievement.description, style = MaterialTheme.typography.bodySmall)
                Text(
                    if (achievement.isUnlocked) "Unlocked" else "Locked",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun QuestDetailDialog(
    quest: Quest,
    canAccept: Boolean,
    isSubmittingPhoto: Boolean,
    onDismiss: () -> Unit,
    onAccept: () -> Unit,
    onAbandon: () -> Unit,
    onCheckIn: (String) -> Unit,
    onPreviewCheckIn: (String) -> Unit,
    onSelfReport: (String) -> Unit,
    onPhoto: (QuestObjective) -> Unit,
    onViewOnMap: (() -> Unit)?,
    onAddToTrip: (() -> Unit)?,
    onOpenGuide: (() -> Unit)?,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card {
            LazyColumn(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Text(quest.title, style = MaterialTheme.typography.titleLarge) }
                item { Text(quest.description, style = MaterialTheme.typography.bodyMedium) }
                item {
                    Text(
                        "${quest.category.label} · ${quest.difficulty.label} · " +
                            "${quest.xpReward} XP · about ${quest.estimatedMinutes} min",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                // Requirements are visible before accepting, never after.
                item { Text("Objectives", style = MaterialTheme.typography.titleSmall) }
                items(quest.objectives) { objective ->
                    ObjectiveRow(
                        objective = objective,
                        questActive = quest.status == QuestStatus.ACTIVE,
                        isSubmittingPhoto = isSubmittingPhoto,
                        onCheckIn = { onCheckIn(objective.id) },
                        onPreviewCheckIn = { onPreviewCheckIn(objective.id) },
                        onSelfReport = { onSelfReport(objective.id) },
                        onPhoto = { onPhoto(objective) },
                    )
                }
                quest.providerDestination?.let { place ->
                    item {
                        Text(
                            "Destination: ${place.displayTitle}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                (quest.assumptions + quest.warnings + quest.limitations).distinct()
                    .forEach { line ->
                        item { Text("• $line", style = MaterialTheme.typography.labelSmall) }
                    }
                item {
                    Text(
                        "GPS check-in and photo evidence are best-effort: neither proves " +
                            "physical presence, and neither is tamper-proof.",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        onViewOnMap?.let { OutlinedButton(onClick = it) { Text("Map") } }
                        onAddToTrip?.let { OutlinedButton(onClick = it) { Text("Add to trip") } }
                        onOpenGuide?.let { OutlinedButton(onClick = it) { Text("Guide") } }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (quest.status == QuestStatus.AVAILABLE) {
                            Button(onClick = onAccept, enabled = canAccept) { Text("Accept") }
                        }
                        if (quest.status == QuestStatus.ACTIVE) {
                            OutlinedButton(onClick = onAbandon) { Text("Abandon") }
                        }
                        TextButton(onClick = onDismiss) { Text("Close") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ObjectiveRow(
    objective: QuestObjective,
    questActive: Boolean,
    isSubmittingPhoto: Boolean,
    onCheckIn: () -> Unit,
    onPreviewCheckIn: () -> Unit,
    onSelfReport: () -> Unit,
    onPhoto: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (objective.isCompleted) Icons.Default.Check else Icons.Default.Place,
                contentDescription = null,
            )
            Column(Modifier.padding(start = 8.dp)) {
                Text(objective.description, style = MaterialTheme.typography.bodyMedium)
                Text(
                    // The evidence kind is always named: a self-report never reads as verified.
                    objective.validationType.label +
                        if (objective.isCompleted) " · done" else "",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        if (questActive && !objective.isCompleted) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (objective.validationType) {
                    QuestValidationType.GPS_CHECK_IN -> {
                        OutlinedButton(onClick = onPreviewCheckIn) {
                            Icon(Icons.Default.LocationOn, contentDescription = null)
                            Text(" Distance")
                        }
                        Button(onClick = onCheckIn) { Text("Check in") }
                    }
                    QuestValidationType.PHOTO_EVIDENCE -> {
                        Button(onClick = onPhoto, enabled = !isSubmittingPhoto) {
                            Text("Submit photo")
                        }
                    }
                    QuestValidationType.SELF_REPORTED -> {
                        OutlinedButton(onClick = onSelfReport) { Text("Mark done (self-reported)") }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------- photo evidence

/**
 * Capture or pick one image for an objective (P8.3).
 *
 * The image is processed by the same sanitiser Travel Lens uses, submitted only on an explicit
 * tap, and deleted afterwards. Camera and gallery evidence are labelled separately because
 * neither is tamper-proof and they are not equally strong.
 */
@Composable
private fun PhotoEvidenceDialog(
    objective: QuestObjective,
    onDismiss: () -> Unit,
    onSubmit: (File) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val store = remember { LensImageStore.forContext(context.applicationContext) }
    val camera = remember { LensCameraController(context.applicationContext) }

    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var pending by remember { mutableStateOf<File?>(null) }
    var useCamera by remember { mutableStateOf(value = false) }
    var cameraBound by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }

    val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok -> if (ok) useCamera = true else failure = "Camera permission was denied." }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                pending = store.process(uri)
                if (pending == null) failure = "The image could not be read."
            }
        }
    }

    DisposableEffect(Unit) { onDispose { camera.release() } }

    LaunchedEffect(previewView, useCamera, cameraBound) {
        val view = previewView ?: return@LaunchedEffect
        if (!useCamera) return@LaunchedEffect
        camera.bind(lifecycleOwner, view, CameraSelector.LENS_FACING_BACK)
            .onFailure { failure = "The camera could not start. Use the gallery instead." }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Photo evidence", style = MaterialTheme.typography.titleMedium)
                Text(objective.description, style = MaterialTheme.typography.bodySmall)
                Text(
                    "The photo is re-encoded on this device before upload, and is not stored " +
                        "after validation. Camera and gallery images are both editable — this " +
                        "is evidence for a personal challenge, not proof.",
                    style = MaterialTheme.typography.labelSmall,
                )

                if (useCamera) {
                    // Keyed on cameraBound so Capture can force a fresh surface to rebind onto.
                    androidx.compose.runtime.key(cameraBound) {
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).also {
                                    it.scaleType = PreviewView.ScaleType.FILL_CENTER
                                    previewView = it
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(220.dp),
                        )
                    }
                }

                pending?.let { Text("An image is ready.", style = MaterialTheme.typography.labelMedium) }
                failure?.let { Text(it, style = MaterialTheme.typography.labelSmall) }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            pending?.let { store.delete(it) }
                            pending = null
                            useCamera = true
                            if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                    ) { Text("Camera") }
                    OutlinedButton(
                        onClick = {
                            useCamera = false
                            camera.release()
                            pickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    ) { Text("Gallery") }
                    if (useCamera) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val raw = File(context.cacheDir, LensImageStore.DIRECTORY)
                                        .apply { mkdirs() }
                                        .let { File.createTempFile("quest_", ".jpg", it) }
                                    // Same sanitiser as Travel Lens: re-encoded, no EXIF/GPS.
                                    val processed = camera.capture(raw).fold(
                                        onSuccess = { file ->
                                            withContext(Dispatchers.IO) {
                                                File.createTempFile("quest_", ".jpg", raw.parentFile)
                                                    .also { ImageProcessing.process(file, it) }
                                            }
                                        },
                                        onFailure = { null },
                                    )
                                    raw.delete()
                                    if (processed == null || !processed.exists()) {
                                        processed?.delete()
                                        failure = "The photo could not be captured."
                                    } else {
                                        pending?.let { store.delete(it) }
                                        pending = processed
                                        cameraBound++
                                    }
                                }
                            },
                        ) { Text("Capture") }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val file = pending ?: return@Button
                            // Explicit submission: nothing was uploaded before this tap.
                            onSubmit(file)
                        },
                        enabled = pending != null,
                    ) { Text("Submit for validation") }
                    TextButton(onClick = {
                        pending?.let { store.delete(it) }
                        onDismiss()
                    }) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun FeedbackCard(error: String?, notice: String?, reward: String?, onDismiss: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (error != null) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
        ),
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Scout jumps for a reward and winces on an error; a plain notice stays text-only.
            if (reward != null || error != null) {
                ScoutMascot(
                    mood = if (error != null) ScoutMood.Oops else ScoutMood.Celebrate,
                    modifier = Modifier.size(72.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                reward?.let { Text(it, fontWeight = FontWeight.Bold) }
                error?.let { Text(it) }
                notice?.let { Text(it) }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun InfoCard(message: String) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text(message, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
