package com.deradoesstuff.wanderlens.feature.onboarding

import androidx.activity.compose.BackHandler
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.R
import com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton
import com.deradoesstuff.wanderlens.core.designsystem.WanderChip
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.feature.quest.QuestViewModel
import kotlinx.coroutines.delay

private val InterestSetSaver: Saver<Set<QuestCategory>, List<String>> = Saver(
    save = { set -> set.map { it.name } },
    restore = { names ->
        names.mapNotNull { name -> QuestCategory.entries.firstOrNull { it.name == name } }.toSet()
    },
)

/**
 * First-run flow from Figma frames 01–03: Welcome (photo), Interests, Location priming.
 *
 * Interests are the real quest categories, because those are the only preferences the app
 * consumes; the Figma pace and budget controls are left out until something reads them. The
 * location step is a priming screen: the system dialog only appears when the user taps
 * "Allow location", and any answer (or "Not now") finishes onboarding just the same.
 */
@Composable
fun OnboardingScreen(
    onFinish: (Set<QuestCategory>) -> Unit,
    modifier: Modifier = Modifier,
    /** Shown as "I already have an account" on Welcome; null hides the link. */
    onSignIn: (() -> Unit)? = null,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var interests by rememberSaveable(stateSaver = InterestSetSaver) {
        mutableStateOf(emptySet<QuestCategory>())
    }

    BackHandler(enabled = step > 0) {
        step = (step - 1).coerceAtLeast(0)
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(tween(360, easing = FastOutSlowInEasing)) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(360, easing = FastOutSlowInEasing)) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(200)))
            },
            label = "onboarding-step",
        ) { current ->
            when (current) {
                0 -> Welcome(onNext = { step = 1 }, onSignIn = onSignIn)
                1 -> InterestsStep(
                    selected = interests,
                    onToggle = { c ->
                        interests = when {
                            c in interests -> interests - c
                            interests.size < QuestViewModel.MAX_INTERESTS -> interests + c
                            else -> interests
                        }
                    },
                    onNext = { step = 2 },
                )
                else -> LocationStep(onDone = { onFinish(interests) })
            }
        }
        }
    }
}

// ------------------------------------------------------------------------------- 01 Welcome

@Composable
private fun Welcome(onNext: () -> Unit, onSignIn: (() -> Unit)?) {
    // The photo drifts slowly (Ken Burns) so the first frame feels alive.
    val drift = rememberInfiniteTransition(label = "welcome-drift")
    val zoom by drift.animateFloat(
        initialValue = 1.04f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse),
        label = "welcome-zoom",
    )
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    Box(Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.welcome_kampung),
            contentDescription = "A narrow lane in Kampung Lawas Maspati, Surabaya",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(620.dp)
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                },
        )
        // Top scrim keeps the status bar legible over the photo.
        Box(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent))),
        )
        AnimatedVisibility(
            visible = shown,
            enter = slideInVertically(tween(520, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(400)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier
                        .navigationBarsPadding()
                        .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 16.dp),
                ) {
                    Text(
                        "Don’t just navigate.\nExperience the world.",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Say what you’re after. Get a day route, menu translations and the story behind each building.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(24.dp))
                    PrimaryButton(
                        text = "Start exploring",
                        icon = WanderLensIcons.ArrowRight,
                        onClick = onNext,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (onSignIn != null) {
                        Spacer(Modifier.height(12.dp))
                        LinkText("I already have an account", onSignIn, Modifier.align(Alignment.CenterHorizontally))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Photo: Bahnfrend, CC BY-SA 4.0, via Wikimedia Commons",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }
    }
}

// ----------------------------------------------------------------------------- 02 Interests

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterestsStep(
    selected: Set<QuestCategory>,
    onToggle: (QuestCategory) -> Unit,
    onNext: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            StepDots(step = 1)
            Spacer(Modifier.height(16.dp))
            Text("What makes a perfect travel day for you?", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(12.dp))
            Text(
                "Pick up to ${QuestViewModel.MAX_INTERESTS}. We use this to pick quests — change it anytime in Profile.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuestCategory.entries.forEachIndexed { index, c ->
                    StaggeredIn(index) {
                        WanderChip(
                            label = c.label,
                            icon = WanderLensIcons.forCategory(c),
                            selected = c in selected,
                            onClick = { onToggle(c) },
                        )
                    }
                }
            }
        }
        PrimaryButton(
            text = if (selected.isEmpty()) "Skip for now" else "Continue · ${selected.size} picked",
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 24.dp),
        )
    }
}

// ---------------------------------------------------------------------- 03 Location priming

@Composable
private fun LocationStep(onDone: () -> Unit) {
    // The system dialog appears only after this explicit tap; any answer finishes onboarding.
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { onDone() }

    Box(Modifier.fillMaxSize()) {
        MapIllustration(Modifier.fillMaxWidth().height(520.dp))
        // Fade the map into the page background.
        Box(
            Modifier
                .fillMaxWidth()
                .height(520.dp)
                .background(
                    Brush.verticalGradient(
                        0.55f to Color.Transparent,
                        1f to MaterialTheme.colorScheme.background,
                    ),
                ),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 20.dp),
        ) {
            Text("See what’s around you", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(16.dp))
            PrimingRow(WanderLensIcons.Gem, "Find hidden gems within walking distance")
            PrimingRow(WanderLensIcons.Quests, "Check in to side quests when you arrive")
            PrimingRow(WanderLensIcons.Lock, "Only while the app is open. Never sold, never in the background.")
            Spacer(Modifier.height(20.dp))
            PrimaryButton(
                text = "Allow location",
                icon = WanderLensIcons.Navigate,
                onClick = {
                    launcher.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            LinkText("Not now", onDone, Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(4.dp))
            Text(
                "Photos: christian r, consigliere ivan (CC BY-SA 2.0), Bahnfrend (CC BY-SA 4.0), via Wikimedia Commons",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PrimingRow(icon: ImageVector, text: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * A stylised map (blocks, river, park) with photo pins and a pulsing "you" dot, drawn locally:
 * it illustrates the feature and makes no claim about where the user is.
 */
@Composable
private fun MapIllustration(modifier: Modifier) {
    val pulse = rememberInfiniteTransition(label = "you-pulse")
    val ring by pulse.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ring",
    )
    val land = MaterialTheme.colorScheme.surfaceContainer
    val block = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.background(land)) {
        Canvas(Modifier.fillMaxSize()) {
            val cell = 74.dp.toPx()
            val gap = 10.dp.toPx()
            var y = -cell / 2
            var row = 0
            while (y < size.height) {
                var x = if (row % 2 == 0) -20f else -60f
                while (x < size.width) {
                    drawRoundRect(block, Offset(x, y), Size(cell, cell * 0.8f), CornerRadius(6f))
                    x += cell + gap
                }
                y += cell * 0.8f + gap
                row++
            }
            drawRoundRect(
                Color(0xFFDCEBD5),
                Offset(size.width * 0.72f, size.height * 0.62f),
                Size(cell * 1.4f, cell),
                CornerRadius(8f),
            )
            val river = Path().apply {
                moveTo(size.width * 0.42f, -10f)
                cubicTo(size.width * 0.25f, size.height * 0.25f, size.width * 0.75f, size.height * 0.45f, size.width * 0.5f, size.height * 0.7f)
                cubicTo(size.width * 0.35f, size.height * 0.85f, size.width * 0.6f, size.height, size.width * 0.55f, size.height + 10f)
            }
            drawPath(river, Color(0xFFB9D7EF), style = Stroke(width = 34.dp.toPx(), cap = StrokeCap.Round))
        }
        // Accuracy halo + "you" dot.
        Box(
            Modifier
                .align(Alignment.Center)
                .offset(y = (-20).dp)
                .size(220.dp)
                .graphicsLayer {
                    scaleX = ring
                    scaleY = ring
                }
                .clip(CircleShape)
                .background(Color(0xFF2F7BEF).copy(alpha = 0.14f)),
        )
        Box(
            Modifier
                .align(Alignment.Center)
                .offset(y = (-20).dp)
                .size(28.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
                .padding(4.dp)
                .clip(CircleShape)
                .background(Color(0xFF2F7BEF)),
        )
        PhotoPin(R.drawable.photo_rawon, 56.dp, Modifier.align(Alignment.TopStart).offset(80.dp, 130.dp), 0)
        PhotoPin(R.drawable.welcome_kampung, 56.dp, Modifier.align(Alignment.TopEnd).offset((-80).dp, 175.dp), 1)
        PhotoPin(R.drawable.photo_sampoerna, 56.dp, Modifier.align(Alignment.TopEnd).offset((-110).dp, 310.dp), 2)
    }
}

/** Round photo pin with a white ring that pops in one after another. */
@Composable
private fun PhotoPin(res: Int, size: Dp, modifier: Modifier, order: Int) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(250L + order * 160L)
        shown = true
    }
    AnimatedVisibility(
        visible = shown,
        enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
        modifier = modifier,
    ) {
        Image(
            painter = painterResource(res),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .border(3.dp, Color.White, CircleShape),
        )
    }
}

// --------------------------------------------------------------------------------- shared

@Composable
private fun StepDots(step: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { i ->
            val width by animateDpAsState(
                targetValue = if (i == step) 24.dp else 8.dp,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                label = "dot-$i",
            )
            Box(
                Modifier
                    .size(width = width, height = 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (i == step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
            )
        }
    }
}

/** Children fade and rise in one after another. */
@Composable
private fun StaggeredIn(index: Int, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(60L * index)
        shown = true
    }
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 2 },
    ) { content() }
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(textDecoration = TextDecoration.Underline),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}
