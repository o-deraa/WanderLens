package com.deradoesstuff.wanderlens.feature.quest

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton
import com.deradoesstuff.wanderlens.core.designsystem.SectionLabel
import com.deradoesstuff.wanderlens.core.designsystem.SegmentedTabs
import com.deradoesstuff.wanderlens.core.designsystem.WanderChip
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import com.deradoesstuff.wanderlens.core.designsystem.XpBar
import com.deradoesstuff.wanderlens.core.designsystem.pressScale
import com.deradoesstuff.wanderlens.domain.model.Achievements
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.deradoesstuff.wanderlens.core.designsystem.LocationSharePill
import com.deradoesstuff.wanderlens.core.designsystem.ScoutAvatar
import com.deradoesstuff.wanderlens.core.designsystem.ScoutEmptyState
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMascot
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.core.designsystem.ScoutTipCard
import androidx.compose.material3.FilterChip
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deradoesstuff.wanderlens.core.designsystem.PlaceImageBox
import com.deradoesstuff.wanderlens.data.image.PlaceImages
import com.deradoesstuff.wanderlens.domain.model.Achievement
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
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

    // Destination photos for the quest rows. Only quests whose place the provider actually
    // resolved get one: an unresolved destination has no place record, so no photo is claimed.
    val context = LocalContext.current
    val images = remember { PlaceImages(context.applicationContext) }
    val questImages = remember { androidx.compose.runtime.mutableStateMapOf<String, PlaceImage>() }
    LaunchedEffect(state.quests.map { it.id }) {
        state.quests.forEach { quest ->
            val place = quest.providerDestination ?: return@forEach
            if (questImages.containsKey(quest.id)) return@forEach
            images.imageFor(place.id, place.displayTitle, place.city)
                ?.let { questImages[quest.id] = it }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item { XpHero(state) }

        if ((state.error != null) || (state.notice != null)) {
            item {
                FeedbackCard(
                    error = state.error,
                    notice = state.notice,
                    reward = null,
                    onDismiss = viewModel::dismissFeedback,
                )
                Spacer(Modifier.height(16.dp))
            }
        }

        item {
            SegmentedTabs(
                options = QuestTab.entries,
                selected = state.tab,
                onSelect = viewModel::selectTab,
                label = { it.label },
            )
            Spacer(Modifier.height(12.dp))
        }

        if (state.tab != QuestTab.ACHIEVEMENTS) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestCategory.entries.forEach { category ->
                        WanderChip(
                            label = category.label,
                            icon = WanderLensIcons.forCategory(category),
                            selected = state.categoryFilter == category,
                            onClick = {
                                viewModel.setCategoryFilter(if (state.categoryFilter == category) null else category)
                            },
                        )
                    }
                    QuestDifficulty.entries.forEach { difficulty ->
                        WanderChip(
                            label = "${difficulty.label} · ${difficulty.xpReward} XP",
                            selected = state.difficultyFilter == difficulty,
                            onClick = {
                                viewModel.setDifficultyFilter(if (state.difficultyFilter == difficulty) null else difficulty)
                            },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        if (state.tab == QuestTab.AVAILABLE) {
            item {
                Spacer(Modifier.height(8.dp))
                DiscoverCard(state, viewModel)
            }
            if (state.activeCount == 0 && state.available.isNotEmpty() && !state.isBusy) {
                item {
                    Spacer(Modifier.height(12.dp))
                    ScoutTipCard(
                        text = "Accept a quest below to start earning XP — check in on location or snap a photo to finish.",
                        mood = ScoutMood.Happy,
                    )
                }
            }
        }

        if (state.isBusy) {
            item {
                Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ScoutAvatar(size = 36.dp, mood = ScoutMood.Thinking, animated = true)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (state.isGenerating) "Generating quests…" else "Checking your photo…",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.isGenerating) {
                        TextButton(onClick = viewModel::cancelGeneration) { Text("Cancel") }
                    }
                }
            }
        }

        if (state.tab == QuestTab.ACHIEVEMENTS) {
            item {
                Spacer(Modifier.height(8.dp))
                SectionLabel("Badges")
                Spacer(Modifier.height(12.dp))
                AchievementGrid(state.profile.unlockedAchievements)
            }
            //
            // Destination stamps are *derived*: one per completed quest whose destination the
            // provider actually resolved. Nothing is granted here and no stamp exists for a
            // quest that was never completed — the list is a view of the same records.
            val stamps = state.completed.filter { it.providerDestination != null }
            if (stamps.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(24.dp))
                    SectionLabel("Destination stamps")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "One stamp per completed quest destination.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    DestinationStamps(
                        stamps = stamps,
                        imageOf = { quest -> questImages[quest.id] },
                    )
                }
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
            if (state.visibleQuests.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    SectionLabel(
                        when (state.tab) {
                            QuestTab.AVAILABLE -> "Near you today"
                            QuestTab.ACTIVE -> "In progress"
                            else -> "Done"
                        },
                    )
                }
            }
            itemsIndexed(state.visibleQuests, key = { _, quest -> quest.id }) { index, quest ->
                QuestRow(
                    quest = quest,
                    index = index,
                    onOpen = { openQuestId = quest.id },
                    modifier = Modifier.animateItem(),
                    image = questImages[quest.id],
                )
            }
        }

        // The last check-in/photo result belongs to the quest the user was just acting on.
        state.checkInMessage?.let { message ->
            item { InfoCard(message) }
        }
    }

    // Figma frame 10: the reward moment covers the board until dismissed.
    AnimatedVisibility(
        visible = state.completedQuest != null,
        enter = fadeIn(tween(250)) + scaleIn(tween(350, easing = FastOutSlowInEasing), initialScale = 0.92f),
        exit = fadeOut(tween(200)),
    ) {
        val quest = state.completedQuest
        if (quest != null) {
            QuestCompleteScreen(
                quest = quest,
                level = state.profile.level,
                onDone = viewModel::dismissFeedback,
                onViewOnMap = quest.providerDestination?.let { place ->
                    {
                        viewModel.dismissFeedback()
                        onViewOnMap(place)
                    }
                },
            )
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

// ------------------------------------------------------------------------------- XP hero

/** Figma frame 09 header: level caption, big XP figure counting up, thin bar, next-level line. */
@Composable
private fun XpHero(state: QuestUiState) {
    val profile = state.profile
    val shownXp by animateIntAsState(
        targetValue = profile.totalXp,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "xp-count",
    )
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
        SectionLabel("Level ${profile.level} · ${profile.unlockedAchievements.count { it.isUnlocked }} badges")
        Spacer(Modifier.height(4.dp))
        Text(
            "%,d XP".format(shownXp),
            style = MaterialTheme.typography.displayMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
        )
        Spacer(Modifier.height(8.dp))
        XpBar(profile.levelProgressFraction, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(WanderLensIcons.Flame, contentDescription = null, modifier = Modifier.size(14.dp))
                Text(
                    "${state.activeCount} active",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "${profile.xpForNextLevel - profile.xpInCurrentLevel} XP to level ${profile.level + 1}",
                style = MaterialTheme.typography.labelMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Local rewards only — not a verified or competitive score.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoverCard(state: QuestUiState, viewModel: QuestViewModel) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Find new quests", style = MaterialTheme.typography.titleMedium)
            SectionLabel("Interests (up to ${QuestViewModel.MAX_INTERESTS})")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuestCategory.entries.forEach { category ->
                    WanderChip(
                        label = category.label,
                        icon = WanderLensIcons.forCategory(category),
                        selected = category in state.interests,
                        onClick = { viewModel.toggleInterest(category) },
                    )
                }
            }
            SectionLabel("Difficulty")
            SegmentedTabs(
                options = QuestDifficulty.entries,
                selected = state.difficulty,
                onSelect = viewModel::setDifficulty,
                label = { it.label },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LocationSharePill(
                    enabled = state.shareLocation,
                    onToggle = viewModel::setShareLocation,
                    activeLabel = "Location on",
                    inactiveLabel = "Location off",
                )
                Text(
                    "Sends coordinates with this request only. Off by default.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            PrimaryButton(
                text = "Discover quests",
                icon = WanderLensIcons.Sparkle,
                onClick = viewModel::generateQuests,
                enabled = !state.isGenerating,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.activeCount >= QuestUiState.MAX_ACTIVE_QUESTS) {
                Text(
                    "You have ${QuestUiState.MAX_ACTIVE_QUESTS} active quests. Complete or abandon one before accepting another.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.disclosures.forEach { line ->
                Text(
                    "• $line",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------- quests

/**
 * Figma quest row: tile, title, one-line description, +XP, objective progress bar.
 *
 * [image] is the destination photo when the quest has a provider-resolved destination. Without
 * one the category glyph stays — a generic picture would read as evidence of a place the user
 * has not visited, which quests must never imply.
 */
@Composable
private fun QuestRow(
    quest: Quest,
    index: Int,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    image: PlaceImage? = null,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50L * index.coerceAtMost(8))
        shown = true
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(260), label = "row-alpha")
    val shift by animateFloatAsState(if (shown) 0f else 24f, tween(260, easing = FastOutSlowInEasing), label = "row-shift")
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha
                translationY = shift
            }
            .pressScale(interaction, 0.98f)
            .clickable(interactionSource = interaction, indication = ripple(), onClick = onOpen),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier
                    .size(60.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                PlaceImageBox(
                    image = image,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    fallback = {
                        Icon(
                            WanderLensIcons.forCategory(quest.category),
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                    },
                )
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        quest.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "+${quest.xpReward} XP",
                        style = MaterialTheme.typography.labelMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    quest.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val total = quest.objectives.size.coerceAtLeast(1)
                    XpBar(
                        progress = quest.completedObjectivesCount / total.toFloat(),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${quest.completedObjectivesCount}/${quest.objectives.size}",
                        style = MaterialTheme.typography.labelMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${quest.category.label} · ${quest.difficulty.label} · about ${quest.estimatedMinutes} min" +
                        (quest.providerDestination?.let { " · ${it.displayTitle}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/**
 * Destination stamps: the completed quest's own destination photo, in a round frame.
 *
 * A stamp exists only for a real completion record. When no photo resolved, the stamp falls back
 * to the category glyph rather than a generic picture of somewhere the user never went.
 */
@Composable
private fun DestinationStamps(
    stamps: List<Quest>,
    imageOf: (Quest) -> PlaceImage?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        stamps.chunked(4).forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEach { quest ->
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        ) {
                            PlaceImageBox(
                                image = imageOf(quest),
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                                contentScale = ContentScale.Crop,
                                fallback = {
                                    Icon(
                                        WanderLensIcons.forCategory(quest.category),
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            quest.providerDestination?.displayTitle ?: quest.title,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Badges as round stamps: unlocked are solid ink with a glyph, locked are dashed with a lock. */
@Composable
private fun AchievementGrid(achievements: List<Achievement>) {
    val byId = achievements.associateBy { it.id }
    val all = Achievements.ALL.map { byId[it.id] ?: it }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        all.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { a ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Stamp(
                            unlocked = a.isUnlocked,
                            icon = a.category?.let { WanderLensIcons.forCategory(it) } ?: WanderLensIcons.Quests,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(a.title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                        Text(
                            a.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Stamp(unlocked: Boolean, icon: ImageVector) {
    val outline = MaterialTheme.colorScheme.outline
    if (unlocked) {
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = "Unlocked", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(26.dp))
        }
    } else {
        Box(
            Modifier
                .size(64.dp)
                .drawBehind {
                    drawCircle(
                        outline,
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(WanderLensIcons.Lock, contentDescription = "Locked", tint = outline, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Figma frame 10, "Quest complete". The Figma hero is a photo; quests carry no photo, so Scout
 * celebrates in that space instead. Every figure is the quest's own: XP from difficulty,
 * objectives completed, the current level.
 */
@Composable
private fun QuestCompleteScreen(
    quest: Quest,
    level: Int,
    onDone: () -> Unit,
    onViewOnMap: (() -> Unit)?,
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Confetti(Modifier.fillMaxSize())
                ScoutMascot(mood = ScoutMood.Celebrate, modifier = Modifier.size(220.dp))
            }
            Spacer(Modifier.height(24.dp))
            Text("${quest.title}, done", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                quest.description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                CompleteStat("+${quest.xpReward}", "XP")
                CompleteStat("${quest.completedObjectivesCount}/${quest.objectives.size}", "objectives")
                CompleteStat("$level", "level")
            }
            Spacer(Modifier.height(24.dp))
            PrimaryButton(text = "Back to quests", icon = WanderLensIcons.Quests, onClick = onDone, modifier = Modifier.fillMaxWidth())
            if (onViewOnMap != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onViewOnMap, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("See it on the map")
                }
            }
        }
    }
}

@Composable
private fun CompleteStat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineSmall.merge(TextStyle(fontFeatureSettings = "tnum")))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Ink-and-red paper bits falling once behind Scout. Deterministic, so it never flickers. */
@Composable
private fun Confetti(modifier: Modifier) {
    val fall = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fall.animateTo(1f, tween(2600, easing = LinearOutSlowInEasing)) }
    val ink = MaterialTheme.colorScheme.onSurface
    val red = Color(0xFFD8402B)
    Canvas(modifier) {
        val t = fall.value
        repeat(36) { i ->
            val seed = (i * 7919) % 1000 / 1000f
            val x = size.width * ((i * 0.618f) % 1f)
            val y = -40f + (size.height + 80f) * t * (0.55f + seed * 0.6f)
            val angle = 360f * t * (if (i % 2 == 0) 1.5f else -1.2f) + seed * 180f
            rotate(angle, Offset(x, y)) {
                drawRect(
                    color = (if (i % 3 == 0) red else ink).copy(alpha = (1f - t * 0.6f).coerceIn(0f, 1f)),
                    topLeft = Offset(x - 5f, y - 3f),
                    size = Size(10f + seed * 8f, 6f),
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
                    var confirmAbandon by remember { mutableStateOf(false) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (quest.status == QuestStatus.AVAILABLE) {
                            Button(onClick = onAccept, enabled = canAccept) { Text("Accept") }
                        }
                        if (quest.status == QuestStatus.ACTIVE) {
                            OutlinedButton(onClick = { confirmAbandon = true }) { Text("Abandon") }
                        }
                        TextButton(onClick = onDismiss) { Text("Close") }
                    }
                    if (confirmAbandon) {
                        AlertDialog(
                            onDismissRequest = { confirmAbandon = false },
                            title = { Text("Abandon this quest?") },
                            text = { Text("Your progress on this quest will be lost and no XP will be awarded.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmAbandon = false
                                    onAbandon()
                                }) { Text("Abandon") }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmAbandon = false }) { Text("Keep quest") }
                            },
                        )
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
                val processed = store.process(uri)
                if (processed == null) {
                    failure = "The image could not be read."
                } else {
                    pending?.let { store.delete(it) }
                    pending = processed
                    failure = null
                }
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

    Dialog(onDismissRequest = {
        pending?.let { store.delete(it) }
        onDismiss()
    }) {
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
                                                val out = File.createTempFile("quest_", ".jpg", raw.parentFile)
                                                if (ImageProcessing.process(file, out) != null) {
                                                    out
                                                } else {
                                                    out.delete()
                                                    null
                                                }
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
