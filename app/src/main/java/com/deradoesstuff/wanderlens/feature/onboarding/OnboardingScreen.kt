package com.deradoesstuff.wanderlens.feature.onboarding

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.R
import com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton
import com.deradoesstuff.wanderlens.core.designsystem.SecondaryButton
import com.deradoesstuff.wanderlens.core.designsystem.WanderChip
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import com.deradoesstuff.wanderlens.core.prefs.HomeCity
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.feature.explore.openAppSettings
import com.deradoesstuff.wanderlens.feature.quest.QuestViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
 *
 * The location step can also hand back a city the user picked by hand. That is not a location
 * fix: it only decides where the map opens, which is why it is a separate value and never
 * written into the location plumbing.
 */
@Composable
fun OnboardingScreen(
    onFinish: (Set<QuestCategory>) -> Unit,
    modifier: Modifier = Modifier,
    /** City chosen by hand; null when the user skipped the step. */
    onFinishWithCity: ((Set<QuestCategory>, HomeCity?) -> Unit)? = null,
    /** Look up a city name through the geocoder; returns null when nothing matched. */
    searchCity: (suspend (String) -> HomeCity?)? = null,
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
                else -> LocationStep(
                    onDone = { city ->
                        // The city only sets the opening viewport; the chosen categories are
                        // what the quest board actually reads.
                        if (onFinishWithCity != null) {
                            onFinishWithCity(interests, city)
                        } else {
                            onFinish(interests)
                        }
                    },
                    searchCity = searchCity,
                )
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
private fun LocationStep(
    onDone: (HomeCity?) -> Unit,
    searchCity: (suspend (String) -> HomeCity?)? = null,
) {
    LocationPermissionGate(
        onAllow = { onDone(null) },
        onNotNow = { onDone(null) },
        onCityChosen = { city -> onDone(city) },
        searchCity = searchCity,
    )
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
            // 12 dp vertical padding keeps the touch target at 44 dp.
            .padding(horizontal = 8.dp, vertical = 12.dp),
    )
}
