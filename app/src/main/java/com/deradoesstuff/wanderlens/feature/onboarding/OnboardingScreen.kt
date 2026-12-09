package com.deradoesstuff.wanderlens.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.R
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMascot
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.feature.quest.QuestViewModel

private const val STEPS = 3

private val InterestSetSaver: Saver<Set<QuestCategory>, List<String>> = Saver(
    save = { set -> set.map { it.name } },
    restore = { names ->
        names.mapNotNull { name -> QuestCategory.entries.firstOrNull { it.name == name } }.toSet()
    },
)

/**
 * First-run flow from Figma: Welcome (photo), Interests, Privacy. It asks for no permission, since
 * location and camera are requested at the moment a feature needs them. Interests are limited to
 * the real quest categories, because those are the only preferences the app consumes.
 */
@Composable
fun OnboardingScreen(
    onFinish: (Set<QuestCategory>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var interests by rememberSaveable(stateSaver = InterestSetSaver) {
        mutableStateOf(emptySet<QuestCategory>())
    }

    BackHandler(enabled = step > 0) {
        step = (step - 1).coerceAtLeast(0)
    }

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(tween(320)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(320))) togetherWith
                    (slideOutHorizontally(tween(320)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(200)))
            },
            label = "onboarding-step",
        ) { current ->
            when (current) {
                0 -> Welcome(onNext = { step = 1 })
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
                    onBack = { step = 0 },
                )
                else -> PrivacyStep(onDone = { onFinish(interests) }, onBack = { step = 1 })
            }
        }
        Dots(
            step = step,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp),
            onPhoto = step == 0,
        )
    }
}

@Composable
private fun Dots(step: Int, modifier: Modifier, onPhoto: Boolean) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(STEPS) { i ->
            val tint = if (onPhoto) Color.White else MaterialTheme.colorScheme.primary
            Box(
                Modifier
                    .size(width = if (i == step) 22.dp else 8.dp, height = 8.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = if (i == step) 1f else 0.35f)),
            )
        }
    }
}

@Composable
private fun Welcome(onNext: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.welcome_kampung),
            contentDescription = "A narrow lane in Kampung Lawas Maspati, Surabaya",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.35f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.85f),
                    ),
                ),
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScoutMascot(mood = ScoutMood.Happy, modifier = Modifier.size(88.dp))
            Text(
                "Find the way, find the story.",
                style = MaterialTheme.typography.displaySmall,
                color = Color.White,
            )
            Text(
                "Scout helps you explore, plan and remember places, with real map data behind every stop.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onNext,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF121212),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Get started") }
            Text(
                "Photo: Bahnfrend, CC BY-SA 4.0, via Wikimedia Commons",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.alpha(0.9f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterestsStep(
    selected: Set<QuestCategory>,
    onToggle: (QuestCategory) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 56.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("What do you like finding?", style = MaterialTheme.typography.displaySmall)
            Text(
                "Pick up to 3. Quests start from these. You can change them later in Profile.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuestCategory.entries.forEach { c ->
                    WanderLensChip(
                        selected = c in selected,
                        onClick = { onToggle(c) },
                        label = c.label,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onBack) { Text("Back") }
            Button(onClick = onNext, modifier = Modifier.weight(1f)) {
                Text(if (selected.isEmpty()) "Skip" else "Continue")
            }
        }
    }
}

@Composable
private fun PrivacyStep(onDone: () -> Unit, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScoutMascot(mood = ScoutMood.Thinking, modifier = Modifier.size(180.dp))
            Text(
                "You decide what is shared",
                style = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Center,
            )
            Text(
                "Location stays off until you switch it on for a feature, and photos are only sent when you tap Analyze. Nothing runs in the background.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onBack) { Text("Back") }
            Button(onClick = onDone, modifier = Modifier.weight(1f)) { Text("Start exploring") }
        }
    }
}
