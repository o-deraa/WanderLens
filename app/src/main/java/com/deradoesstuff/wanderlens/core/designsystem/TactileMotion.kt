package com.deradoesstuff.wanderlens.core.designsystem

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView

/**
 * Shared spring physics and tactile haptic primitives for WanderLens.
 *
 * Keeps interactive controls snappy, bouncy, and clicky without adding boilerplate per screen.
 */
object TactileMotion {
    /** Fast, crisp press-and-release spring for chips, pills, and buttons. */
    fun <T> snappySpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    /** Slightly livelier overshoot spring for selection pops, tab icons, and pager pills. */
    fun <T> popSpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
}

/** Lightweight wrapper over Android's native View haptic constants for mechanical clicks/clacks. */
class TactileFeedback(private val view: View) {
    /** Crisp mechanical tick for chip selections and tab switches. */
    fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Deeper clack for toggles and primary actions. */
    fun clack() {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Satisfying confirmation thump for sending a prompt or completing onboarding. */
    fun confirm() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(constant)
    }
}

@Composable
fun rememberTactileFeedback(): TactileFeedback {
    val view = LocalView.current
    return remember(view) { TactileFeedback(view) }
}

/**
 * Tactile press squish-and-rebound: scales down smoothly while held and snaps back with spring
 * overshoot on release.
 */
@Composable
fun Modifier.tactilePress(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.93f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = TactileMotion.snappySpring(),
        label = "tactile-press-scale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
