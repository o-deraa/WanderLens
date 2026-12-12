package com.deradoesstuff.wanderlens.core.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Clean boot / loading screen rendered while checking storage and workspace credentials.
 *
 * Colours come from the theme, so the screen follows light/dark instead of forcing a light
 * background under a dark UI. Scout fronts it, and a travelling three-dot wave shows progress.
 */
@Composable
fun BootLoadingScreen(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // The mascot thinks while the session settles.
                ScoutMascot(
                    modifier = Modifier
                        .size(132.dp)
                        .semantics { contentDescription = "WanderLens loading" },
                    mood = ScoutMood.Thinking,
                    interactive = false,
                )

                Text(
                    text = "WanderLens",
                    style = TextStyle(
                        fontFamily = Figtree,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onBackground,
                    ),
                )

                ThreeDotIndicator()

                Text(
                    text = "Loading",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Three dots with one highlight travelling left to right.
 *
 * All dots sample a single linear phase at staggered offsets. The earlier version gave each
 * dot its own delayed Reverse animation, so they all peaked at the same moment and the row
 * read as static. A phase-driven triangle wave keeps the wave moving continuously.
 */
@Composable
private fun ThreeDotIndicator() {
    val transition = rememberInfiniteTransition(label = "boot-dots")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dot-phase",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { index ->
            // Triangle wave 0..1..0, one third of the cycle apart per dot.
            val t = (phase + (index / 3f)) % 1f
            val wave = if (t < 0.5f) t * 2f else (1f - t) * 2f
            val alpha = 0.25f + 0.75f * wave
            val scale = 0.75f + 0.35f * wave
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .graphicsLayer {
                        this.alpha = alpha
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}
