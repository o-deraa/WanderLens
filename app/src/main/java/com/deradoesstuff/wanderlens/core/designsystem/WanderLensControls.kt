package com.deradoesstuff.wanderlens.core.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * High-contrast pill chip matching the Figma design system (02 Onboarding / Interests &
 * 04 Explore / Home). Selected state uses inverted primary ink with a springy pop and crisp
 * haptic click so every tap feels physical and unmistakable.
 */
@Composable
fun WanderLensChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    elevated: Boolean = false,
) {
    val haptics = rememberTactileFeedback()
    val interactionSource = remember { MutableInteractionSource() }
    val selectPop = remember { Animatable(1f) }

    LaunchedEffect(selected) {
        if (selected) {
            selectPop.snapTo(0.92f)
            selectPop.animateTo(1f, animationSpec = TactileMotion.popSpring())
        } else {
            selectPop.snapTo(1f)
        }
    }

    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(160),
        label = "chip-container",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(160),
        label = "chip-content",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(160),
        label = "chip-border",
    )

    Surface(
        onClick = {
            haptics.tick()
            onClick()
        },
        interactionSource = interactionSource,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (elevated) 3.dp else 0.dp,
        modifier = modifier
            .heightIn(min = 38.dp)
            .tactilePress(interactionSource, pressedScale = 0.92f)
            .graphicsLayer {
                scaleX = selectPop.value
                scaleY = selectPop.value
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/**
 * Compact, explicit opt-in location toggle pill with springy pin bounce, animated label flip,
 * and a crisp haptic clack. Replaces cramped inline switches above inputs.
 */
@Composable
fun LocationSharePill(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    activeLabel: String = "Location on",
    inactiveLabel: String = "Share location",
) {
    val haptics = rememberTactileFeedback()
    val interactionSource = remember { MutableInteractionSource() }

    val containerColor by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(180),
        label = "loc-container",
    )
    val contentColor by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(180),
        label = "loc-content",
    )
    val borderColor by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(180),
        label = "loc-border",
    )
    val pinScale by animateFloatAsState(
        targetValue = if (enabled) 1.15f else 1f,
        animationSpec = TactileMotion.popSpring(),
        label = "loc-pin-scale",
    )
    val pinTilt by animateFloatAsState(
        targetValue = if (enabled) 0f else -14f,
        animationSpec = TactileMotion.popSpring(),
        label = "loc-pin-tilt",
    )

    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .heightIn(min = 34.dp)
            .tactilePress(interactionSource, pressedScale = 0.93f)
            .clip(CircleShape)
            .toggleable(
                value = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onValueChange = { next ->
                    haptics.clack()
                    onToggle(next)
                },
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Default.LocationOn,
                contentDescription = null,
                modifier = Modifier
                    .size(15.dp)
                    .graphicsLayer {
                        scaleX = pinScale
                        scaleY = pinScale
                        rotationZ = pinTilt
                    },
            )
            AnimatedContent(
                targetState = enabled,
                transitionSpec = {
                    val dir = if (targetState) -1 else 1
                    (slideInVertically(tween(180)) { dir * it / 2 } + fadeIn(tween(150))) togetherWith
                        (slideOutVertically(tween(140)) { -dir * it / 2 } + fadeOut(tween(120)))
                },
                label = "loc-label",
            ) { isOn ->
                Text(
                    text = if (isOn) activeLabel else inactiveLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}
