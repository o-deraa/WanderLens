package com.deradoesstuff.wanderlens.core.designsystem

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What Scout is feeling. Each mood maps to a [Pose]; switching moods animates between poses. */
enum class ScoutMood { Idle, Happy, Thinking, Celebrate, Oops, Sleepy }

private enum class Reaction { NONE, POKE, CELEBRATE }

/**
 * Target values for one mood. Lid offsets are in the 400-unit drawing space, measured from the
 * eye centre (very negative = lid fully open).
 */
private class Pose(
    val upperL: Float = -90f,
    val upperR: Float = -90f,
    val upperBow: Float = 0f,
    val lowerD: Float = 90f,
    val lowerBow: Float = 0f,
    val pupilX: Float = 3f,
    val pupilY: Float = 3f,
    val pupilR: Float = 13f,
    val armUp: Float = 0f,
    val tailRot: Float = 0f,
    val amp: Float = 4f,
    val sweat: Float = 0f,
    val blush: Float = 1f,
    val lean: Float = 0f,
    val zzz: Float = 0f,
    val thinking: Float = 0f,
    val shiver: Float = 0f,
    val look: Float = 1f,
)

private fun poseOf(mood: ScoutMood): Pose = when (mood) {
    ScoutMood.Idle -> Pose()
    ScoutMood.Happy -> Pose(
        lowerD = 24f, lowerBow = -34f, pupilX = 0f, pupilY = 0f,
        armUp = 0.5f, tailRot = -10f, amp = 7f, look = 0f,
    )
    ScoutMood.Thinking -> Pose(
        upperL = 4f, upperR = -30f, upperBow = -6f, pupilX = 14f, pupilY = -12f,
        tailRot = -22f, amp = 3f, thinking = 1f, look = 0.25f,
    )
    ScoutMood.Celebrate -> Pose(
        lowerD = 24f, lowerBow = -34f, pupilX = 0f, pupilY = 0f,
        armUp = 1f, tailRot = -8f, amp = 22f, look = 0f,
    )
    ScoutMood.Oops -> Pose(
        pupilX = 0f, pupilY = 2f, pupilR = 6f, armUp = 0.5f, tailRot = 100f, amp = 2f,
        sweat = 1f, blush = 0f, shiver = 1f, look = 0f,
    )
    ScoutMood.Sleepy -> Pose(
        upperL = -6f, upperR = -6f, upperBow = 28f, pupilX = 0f, pupilY = 8f, pupilR = 11f,
        tailRot = 100f, amp = 2f, lean = 5f, zzz = 1f, look = 0f,
    )
}

// Palette from the Figma character sheet (02 · Mascot — Scout).
private val Body = Color(0xFF444444)
private val BodyLight = Color(0xFF505050)
private val Limb = Color(0xFF363636)
private val Belly = Color(0xFFDEDEDB)
private val LensRing = Color(0xFF101010)
private val LensBarrel = Color(0xFF2B2B2B)
private val LensGlass = Color(0xFF0A0A0A)
private val LensIris = Color(0xFF17202A)
private val FlagRed = Color(0xFFD8402B)
private val FlagShade = Color(0xFFB22E1B)
private val Cheek = Color(0xFFD2695C)
private val Sweat = Color(0xFFC9D3DA)
private val Zzz = Color(0xFF8A8A8A)

private const val EX = 160f
private const val EY = 150f
private const val ER = 72f
private const val TWO_PI = (2.0 * PI).toFloat()

private class ScoutPaths {
    val body = Path().apply {
        moveTo(200f, 38f)
        cubicTo(282f, 38f, 334f, 104f, 334f, 182f)
        cubicTo(334f, 252f, 306f, 304f, 268f, 316f)
        lineTo(132f, 316f)
        cubicTo(94f, 304f, 66f, 252f, 66f, 182f)
        cubicTo(66f, 104f, 118f, 38f, 200f, 38f)
        close()
    }
    val light = Path().apply {
        moveTo(262f, 58f)
        cubicTo(306f, 84f, 326f, 130f, 324f, 180f)
        cubicTo(308f, 134f, 288f, 100f, 250f, 76f)
        close()
    }
    val tail = Path().apply {
        moveTo(318f, 262f)
        cubicTo(374f, 262f, 388f, 200f, 362f, 152f)
    }
    val flagLeft = Path().apply {
        moveTo(0f, -34f); lineTo(-17f, -4f); lineTo(0f, 24f); close()
    }
    val flagRight = Path().apply {
        moveTo(0f, -34f); lineTo(17f, -4f); lineTo(0f, 24f); close()
    }
    val sweat = Path().apply {
        moveTo(296f, 64f)
        cubicTo(288f, 80f, 284f, 88f, 290f, 96f)
        cubicTo(296f, 104f, 308f, 100f, 308f, 90f)
        cubicTo(308f, 82f, 302f, 74f, 296f, 64f)
        close()
    }
    val eyeClip = Path().apply { addOval(Rect(Offset(EX, EY), ER + 1f)) }
    val upperLid = Path()
    val upperLash = Path()
    val lowerLid = Path()
    val lowerLash = Path()
    val zSmall = zPath(12f)
    val zBig = zPath(18f)

    private fun zPath(s: Float) = Path().apply {
        moveTo(0f, 0f); lineTo(s, 0f); lineTo(0f, s); lineTo(s, s)
    }
}

/** Everything the draw pass needs, resolved from the animated values for one frame. */
private class Frame(
    val pose: Pose,
    val phase: Float,
    val blink: Float,
    val lookX: Float,
    val lookY: Float,
    val celebrate: Boolean,
    val pressSquish: Float,
    val hopY: Float,
    val dragTilt: Float,
    val sparkle: Float,
    val wagBoost: Float,
)

/**
 * Scout, the WanderLens mascot, drawn from the same geometry as the Figma character sheet.
 *
 * Everything is vector, so it stays crisp at any size and needs no image assets. It is alive by
 * default: it bobs, blinks, glances around and wags its compass-flag tail, and each [mood] adds
 * its own movement (celebrate jumps, oops shivers, sleepy breathes and floats a Z, thinking floats
 * thought dots).
 *
 * When [interactive] is true (default for full-body instances), Scout also responds to touch:
 * holding down squishes Scout, a tap triggers a playful hop + happy squint + tail wag toward the
 * tap, a double-tap sets off a celebration jump + sparkle burst, and dragging makes Scout's lens
 * pupil and lean track the finger. Animation and touch reactions stop cleanly when the system
 * animator scale is 0 (reduce motion) or when [animated] is false.
 */
@Composable
fun ScoutMascot(
    modifier: Modifier = Modifier,
    mood: ScoutMood = ScoutMood.Idle,
    animated: Boolean = true,
    portrait: Boolean = false,
    interactive: Boolean = !portrait,
    contentDescription: String? = null,
    onPoke: (() -> Unit)? = null,
) {
    val motion = animated && rememberMotionEnabled()
    val canInteract = interactive && motion
    val paths = remember { ScoutPaths() }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var reaction by remember { mutableStateOf(Reaction.NONE) }
    var reactionSeq by remember { mutableIntStateOf(0) }
    var isPressed by remember { mutableStateOf(false) }
    var gazeTarget by remember { mutableStateOf(Offset.Zero) }
    var isDragging by remember { mutableStateOf(false) }

    val hop = remember { Animatable(0f) }
    val sparkle = remember { Animatable(0f) }

    LaunchedEffect(reactionSeq) {
        if (reaction == Reaction.NONE) return@LaunchedEffect
        val durationMs = if (reaction == Reaction.CELEBRATE) 1300L else 900L
        delay(durationMs)
        reaction = Reaction.NONE
        if (!isDragging) gazeTarget = Offset.Zero
    }

    val effectiveMood = when (reaction) {
        Reaction.NONE -> mood
        Reaction.POKE -> if (mood == ScoutMood.Oops) ScoutMood.Happy else ScoutMood.Happy
        Reaction.CELEBRATE -> ScoutMood.Celebrate
    }

    val tr = updateTransition(effectiveMood, label = "scout-mood")
    val upperL = tr.pose("upperL") { it.upperL }
    val upperR = tr.pose("upperR") { it.upperR }
    val upperBow = tr.pose("upperBow") { it.upperBow }
    val lowerD = tr.pose("lowerD") { it.lowerD }
    val lowerBow = tr.pose("lowerBow") { it.lowerBow }
    val pupilX = tr.pose("pupilX") { it.pupilX }
    val pupilY = tr.pose("pupilY") { it.pupilY }
    val pupilR = tr.pose("pupilR") { it.pupilR }
    val armUp = tr.pose("armUp") { it.armUp }
    val tailRot = tr.pose("tailRot") { it.tailRot }
    val amp = tr.pose("amp") { it.amp }
    val sweat = tr.pose("sweat") { it.sweat }
    val blush = tr.pose("blush") { it.blush }
    val lean = tr.pose("lean") { it.lean }
    val zzz = tr.pose("zzz") { it.zzz }
    val thinking = tr.pose("thinking") { it.thinking }
    val shiver = tr.pose("shiver") { it.shiver }
    val look = tr.pose("look") { it.look }

    val pressSquish by animateFloatAsState(
        targetValue = if (canInteract && isPressed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "scout-squish",
    )
    val gazeX by animateFloatAsState(
        targetValue = if (canInteract) gazeTarget.x else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "scout-gaze-x",
    )
    val gazeY by animateFloatAsState(
        targetValue = if (canInteract) gazeTarget.y else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "scout-gaze-y",
    )
    val dragTilt by animateFloatAsState(
        targetValue = if (canInteract && isDragging) (gazeTarget.x / 16f) * 8f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "scout-drag-tilt",
    )
    val wagBoost by animateFloatAsState(
        targetValue = if (reaction != Reaction.NONE) 1f else 0f,
        animationSpec = tween(260),
        label = "scout-wag-boost",
    )

    val loop = rememberLoopValues(motion)

    fun triggerHop(peak: Float, withSparkle: Boolean) {
        scope.launch {
            hop.snapTo(0f)
            hop.animateTo(
                targetValue = peak,
                animationSpec = tween(140, easing = FastOutSlowInEasing),
            )
            hop.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        }
        if (withSparkle) {
            scope.launch {
                sparkle.snapTo(0.01f)
                sparkle.animateTo(1f, tween(780, easing = FastOutSlowInEasing))
                sparkle.snapTo(0f)
            }
        }
    }

    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }

    val tapModifier = if (canInteract) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { offset ->
                        isPressed = true
                        val nx = ((offset.x / size.width.coerceAtLeast(1)) - 0.5f) * 2f
                        val ny = ((offset.y / size.height.coerceAtLeast(1)) - 0.5f) * 2f
                        gazeTarget = Offset(
                            (nx * 14f).coerceIn(-16f, 16f),
                            (ny * 12f).coerceIn(-14f, 14f),
                        )
                        tryAwaitRelease()
                        isPressed = false
                    },
                    onTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        reaction = Reaction.POKE
                        reactionSeq++
                        triggerHop(peak = -26f, withSparkle = false)
                        onPoke?.invoke()
                    },
                    onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        reaction = Reaction.CELEBRATE
                        reactionSeq++
                        triggerHop(peak = -36f, withSparkle = true)
                        onPoke?.invoke()
                    },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        isPressed = false
                        val nx = ((offset.x / size.width.coerceAtLeast(1)) - 0.5f) * 2f
                        val ny = ((offset.y / size.height.coerceAtLeast(1)) - 0.5f) * 2f
                        gazeTarget = Offset(
                            (nx * 16f).coerceIn(-16f, 16f),
                            (ny * 14f).coerceIn(-14f, 14f),
                        )
                    },
                    onDrag = { change, _ ->
                        val nx = ((change.position.x / size.width.coerceAtLeast(1)) - 0.5f) * 2f
                        val ny = ((change.position.y / size.height.coerceAtLeast(1)) - 0.5f) * 2f
                        gazeTarget = Offset(
                            (nx * 16f).coerceIn(-16f, 16f),
                            (ny * 14f).coerceIn(-14f, 14f),
                        )
                    },
                    onDragEnd = {
                        isDragging = false
                        gazeTarget = Offset.Zero
                    },
                    onDragCancel = {
                        isDragging = false
                        gazeTarget = Offset.Zero
                    },
                )
            }
    } else {
        Modifier
    }

    Canvas(
        modifier = modifier
            .then(semanticsModifier)
            .then(tapModifier)
            .let { if (portrait) it.clipToBounds() else it },
    ) {
        val frame = Frame(
            pose = Pose(
                upperL = upperL.value, upperR = upperR.value, upperBow = upperBow.value,
                lowerD = lowerD.value, lowerBow = lowerBow.value,
                pupilX = pupilX.value, pupilY = pupilY.value, pupilR = pupilR.value,
                armUp = armUp.value, tailRot = tailRot.value, amp = amp.value,
                sweat = sweat.value, blush = blush.value, lean = lean.value,
                zzz = zzz.value, thinking = thinking.value, shiver = shiver.value, look = look.value,
            ),
            phase = if (motion) loop.phase.value else 0f,
            blink = if (motion) loop.blink.value else 0f,
            lookX = if (motion) loop.lookX.value * look.value + gazeX else 0f,
            lookY = if (motion) loop.lookY.value * look.value + gazeY else 0f,
            celebrate = effectiveMood == ScoutMood.Celebrate,
            pressSquish = if (motion) pressSquish else 0f,
            hopY = if (motion) hop.value else 0f,
            dragTilt = if (motion) dragTilt else 0f,
            sparkle = if (motion) sparkle.value else 0f,
            wagBoost = if (motion) wagBoost else 0f,
        )
        val unit = if (portrait) 310f else 400f
        val k = size.minDimension / unit
        withTransform({
            scale(k, k, Offset.Zero)
            if (portrait) translate(-40f, -10f)
        }) { drawScout(frame, paths, portrait, motion) }
    }
}

/** Round avatar showing Scout's head, for chat bubbles and list rows. */
@Composable
fun ScoutAvatar(
    size: Dp,
    modifier: Modifier = Modifier,
    mood: ScoutMood = ScoutMood.Idle,
    animated: Boolean = false,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        ScoutMascot(
            mood = mood,
            animated = animated,
            portrait = true,
            interactive = false,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun Transition<ScoutMood>.pose(label: String, pick: (Pose) -> Float): State<Float> =
    animateFloat(
        transitionSpec = { tween(450, easing = FastOutSlowInEasing) },
        label = label,
    ) { pick(poseOf(it)) }

private class LoopValues(
    val phase: State<Float>,
    val blink: State<Float>,
    val lookX: State<Float>,
    val lookY: State<Float>,
) {
    companion object {
        private val ZeroState = object : State<Float> {
            override val value: Float get() = 0f
        }
        val STILL = LoopValues(ZeroState, ZeroState, ZeroState, ZeroState)
    }
}

@Composable
private fun rememberLoopValues(motion: Boolean): LoopValues {
    if (!motion) return LoopValues.STILL
    val inf = rememberInfiniteTransition(label = "scout-loop")
    val phase = inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "phase",
    )
    val blink = inf.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 4200
                0f at 0
                0f at 3800 using LinearEasing
                1f at 3890 using FastOutSlowInEasing
                0f at 4040 using FastOutSlowInEasing
                0f at 4200
            },
        ),
        label = "blink",
    )
    val lookX = inf.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 7000
                0f at 0
                -6f at 1800 using FastOutSlowInEasing
                7f at 3800 using FastOutSlowInEasing
                2f at 5600 using FastOutSlowInEasing
                0f at 7000 using FastOutSlowInEasing
            },
        ),
        label = "lookX",
    )
    val lookY = inf.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 7000
                0f at 0
                2f at 1800 using FastOutSlowInEasing
                -4f at 3800 using FastOutSlowInEasing
                3f at 5600 using FastOutSlowInEasing
                0f at 7000 using FastOutSlowInEasing
            },
        ),
        label = "lookY",
    )
    return remember(phase, blink, lookX, lookY) { LoopValues(phase, blink, lookX, lookY) }
}

/** Honours the system "remove animations" / animator-scale-0 setting. */
@Composable
private fun rememberMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var resumeTick = remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick.intValue++ }
    return remember(resolver, resumeTick.intValue) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

private fun DrawScope.drawScout(f: Frame, p: ScoutPaths, portrait: Boolean, motion: Boolean) {
    val pose = f.pose
    val ph = f.phase

    // Bounce: celebrate lands in arcs, everything else rocks smoothly.
    val cycles = if (f.celebrate) 3f else 1f
    val frac = (ph * cycles) % 1f
    val rise = if (f.celebrate) sin(PI.toFloat() * frac) else (1f - cos(TWO_PI * ph)) / 2f
    val jump = -pose.amp * rise + f.hopY
    val breath = if (motion) 1f + 0.012f * sin(TWO_PI * ph) else 1f
    val scaleX = 1f + 0.09f * f.pressSquish
    val scaleY = breath * (1f - 0.11f * f.pressSquish)
    val shiverX = pose.shiver * 1.6f * sin(TWO_PI * ph * 12f)
    val shadowScale = (1f - 0.22f * ((-jump) / 36f)).coerceIn(0.65f, 1.08f)

    if (!portrait) {
        drawOval(
            Color.Black.copy(alpha = 0.12f),
            topLeft = Offset(200f - 112f * shadowScale, 357f - 13f * shadowScale),
            size = Size(224f * shadowScale, 26f * shadowScale),
        )
    }

    withTransform({
        translate(shiverX, jump)
        rotate(pose.lean + f.dragTilt, Offset(200f, 350f))
        scale(scaleX, scaleY, Offset(200f, 356f))
    }) {
        if (!portrait) {
            // Tail and flag pivot on the root where the tail leaves the body.
            val wagFreq = if (f.wagBoost > 0.1f) 6f else 3f
            val wagAmp = (6f + 9f * f.wagBoost) * (1f - pose.zzz)
            val wag = wagAmp * sin(TWO_PI * ph * wagFreq)
            withTransform({ rotate(pose.tailRot + wag, Offset(318f, 262f)) }) {
                drawPath(p.tail, Limb, style = Stroke(width = 20f, cap = StrokeCap.Round))
                withTransform({
                    translate(367.8f, 128.7f)
                    rotate(14f, Offset.Zero)
                }) {
                    val join = Stroke(width = 5f, join = StrokeJoin.Round)
                    drawPath(p.flagLeft, FlagShade)
                    drawPath(p.flagLeft, FlagShade, style = join)
                    drawPath(p.flagRight, FlagRed)
                    drawPath(p.flagRight, FlagRed, style = join)
                }
            }
            drawRoundRect(Limb, Offset(100f, 296f), Size(64f, 58f), CornerRadius(28f))
            drawRoundRect(Limb, Offset(232f, 296f), Size(64f, 58f), CornerRadius(28f))
        }

        drawPath(p.body, Body)
        drawPath(p.light, BodyLight)
        drawOval(Belly, Offset(140f, 216f), Size(144f, 96f))
        if (pose.blush > 0.01f) {
            drawOval(Cheek.copy(alpha = 0.4f * pose.blush), Offset(257f, 168f), Size(34f, 20f))
        }

        // Arms lift as armUp rises, and wave while raised.
        val waveRate = if (f.celebrate || f.wagBoost > 0.1f) 6f else 2f
        val wave = if (motion) 10f * max(pose.armUp, f.wagBoost * 0.6f) * sin(TWO_PI * ph * waveRate) else 0f
        drawArm(
            cx = lerp(64f, 48f, pose.armUp), cy = lerp(232f, 166f, pose.armUp),
            rot = lerp(14f, -30f, pose.armUp) + wave,
        )
        if (!portrait) {
            drawArm(
                cx = lerp(336f, 342f, pose.armUp), cy = lerp(236f, 170f, pose.armUp),
                rot = lerp(-14f, 28f, pose.armUp) - wave,
            )
        }

        drawEye(f, p)

        if (pose.sweat > 0.01f) {
            val drip = if (motion) ((ph * 2f) % 1f) * 6f else 0f
            withTransform({ translate(0f, drip) }) {
                drawPath(p.sweat, Sweat.copy(alpha = pose.sweat))
            }
        }
        if (pose.thinking > 0.01f && !portrait && motion) {
            drawThinkingDots(ph, pose.thinking)
        }
        if (pose.zzz > 0.01f && !portrait) {
            drawZ(p.zBig, 296f, 66f, ph % 1f, pose.zzz)
            drawZ(p.zSmall, 326f, 40f, (ph + 0.5f) % 1f, pose.zzz)
        }
    }

    if (f.sparkle > 0.01f && !portrait) {
        drawSparkles(f.sparkle)
    }
}

private fun DrawScope.drawArm(cx: Float, cy: Float, rot: Float) {
    rotate(rot, Offset(cx, cy)) {
        drawOval(Limb, Offset(cx - 24f, cy - 36f), Size(48f, 72f))
    }
}

private fun DrawScope.drawThinkingDots(ph: Float, strength: Float) {
    val centers = listOf(Offset(286f, 46f), Offset(312f, 32f), Offset(336f, 20f))
    centers.forEachIndexed { idx, base ->
        val bob = sin(TWO_PI * ((ph + idx * 0.25f) % 1f)) * 4f
        val alpha = (0.35f + 0.45f * ((sin(TWO_PI * ((ph + idx * 0.2f) % 1f)) + 1f) / 2f)) * strength
        drawCircle(
            color = Zzz.copy(alpha = alpha.coerceIn(0f, 1f)),
            radius = 4f + idx * 1.4f,
            center = Offset(base.x, base.y + bob),
        )
    }
}

private fun DrawScope.drawSparkles(progress: Float) {
    val alpha = sin(PI.toFloat() * progress).coerceIn(0f, 1f)
    val spread = progress * 44f
    val spots = listOf(
        Triple(Offset(90f - spread, 72f - spread * 0.6f), 11f, FlagRed),
        Triple(Offset(312f + spread, 68f - spread * 0.5f), 12f, FlagRed),
        Triple(Offset(200f, 24f - spread * 0.7f), 10f, BodyLight),
        Triple(Offset(64f - spread * 0.8f, 150f - spread * 0.2f), 8f, Zzz),
        Triple(Offset(340f + spread * 0.8f, 140f - spread * 0.2f), 8f, Zzz),
    )
    spots.forEach { (center, radius, color) ->
        val star = Path().apply {
            moveTo(center.x, center.y - radius)
            lineTo(center.x + radius * 0.35f, center.y - radius * 0.35f)
            lineTo(center.x + radius, center.y)
            lineTo(center.x + radius * 0.35f, center.y + radius * 0.35f)
            lineTo(center.x, center.y + radius)
            lineTo(center.x - radius * 0.35f, center.y + radius * 0.35f)
            lineTo(center.x - radius, center.y)
            lineTo(center.x - radius * 0.35f, center.y - radius * 0.35f)
            close()
        }
        drawPath(star, color.copy(alpha = alpha))
    }
}

private fun DrawScope.drawZ(path: Path, x: Float, y: Float, frac: Float, strength: Float) {
    val alpha = sin(PI.toFloat() * frac) * strength
    withTransform({ translate(x, y - frac * 26f) }) {
        drawPath(
            path,
            Zzz.copy(alpha = alpha.coerceIn(0f, 1f)),
            style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

private fun DrawScope.drawEye(f: Frame, p: ScoutPaths) {
    val pose = f.pose
    val px = (EX + pose.pupilX + f.lookX).coerceIn(EX - 20f, EX + 20f)
    val py = (EY + pose.pupilY + f.lookY).coerceIn(EY - 18f, EY + 18f)

    drawCircle(LensRing, 72f, Offset(EX, EY))
    drawCircle(LensBarrel, 60f, Offset(EX, EY))
    drawCircle(LensGlass, 50f, Offset(EX, EY))
    val ringAlpha = 0.16f + 0.06f * sin(TWO_PI * f.phase)
    drawCircle(Color.White.copy(alpha = ringAlpha), 62f, Offset(EX, EY), style = Stroke(width = 3f))
    drawCircle(Color(0xFF3A3A3A), 34f, Offset(px, py), style = Stroke(width = 3f))
    drawCircle(LensIris, 26f, Offset(px, py))
    drawCircle(Color.Black, pose.pupilR, Offset(px, py))
    rotate(-35f, Offset(px - 16f, py - 19f)) {
        drawOval(
            Color.White.copy(alpha = 0.95f),
            Offset(px - 31f, py - 29f),
            Size(30f, 20f),
        )
    }
    drawCircle(Color.White.copy(alpha = 0.75f), 5f, Offset(px + 15f, py + 17f))

    // Lids are body-coloured shapes clipped to the lens, so they read as skin over the glass.
    val blinkD = lerp(-90f, 14f, f.blink)
    val dl = max(pose.upperL, blinkD)
    val dr = max(pose.upperR, blinkD)
    val lash = Color(0xFF1E1E1E)
    clipPath(p.eyeClip) {
        if (dl > -78f || dr > -78f) {
            val mid = EY + (dl + dr) / 2f + pose.upperBow + 10f * f.blink
            p.upperLid.apply {
                reset()
                moveTo(EX - 90f, EY - 100f)
                lineTo(EX + 90f, EY - 100f)
                lineTo(EX + 90f, EY + dr)
                quadraticTo(EX, mid, EX - 90f, EY + dl)
                close()
            }
            drawPath(p.upperLid, Body)
            p.upperLash.apply {
                reset()
                moveTo(EX - 90f, EY + dl)
                quadraticTo(EX, mid, EX + 90f, EY + dr)
            }
            drawPath(p.upperLash, lash, style = Stroke(width = 4f, cap = StrokeCap.Round))
        }
        if (pose.lowerD < 78f) {
            val mid = EY + pose.lowerD + pose.lowerBow
            p.lowerLid.apply {
                reset()
                moveTo(EX - 90f, EY + 100f)
                lineTo(EX + 90f, EY + 100f)
                lineTo(EX + 90f, EY + pose.lowerD)
                quadraticTo(EX, mid, EX - 90f, EY + pose.lowerD)
                close()
            }
            drawPath(p.lowerLid, Body)
            p.lowerLash.apply {
                reset()
                moveTo(EX - 90f, EY + pose.lowerD)
                quadraticTo(EX, mid, EX + 90f, EY + pose.lowerD)
            }
            drawPath(p.lowerLash, lash, style = Stroke(width = 4f, cap = StrokeCap.Round))
        }
    }
}
