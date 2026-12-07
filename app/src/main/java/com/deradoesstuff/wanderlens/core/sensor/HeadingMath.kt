package com.deradoesstuff.wanderlens.core.sensor

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure angle maths for headings.
 *
 * Angles wrap at 360°, so ordinary averaging and linear interpolation are wrong: `350°` and
 * `10°` average to `0°`, not `180°`. Everything here is unit-tested without a sensor.
 */
object HeadingMath {

    const val FULL_CIRCLE_DEGREES: Float = 360f

    /** Normalises any finite angle to `[0, 360)`. */
    fun normalizeDegrees(degrees: Float): Float {
        require(degrees.isFinite()) { "Angle must be finite: $degrees" }
        val wrapped = degrees % FULL_CIRCLE_DEGREES
        return if (wrapped < 0f) wrapped + FULL_CIRCLE_DEGREES else wrapped
    }

    /**
     * Shortest signed rotation from [from] to [to], in `[-180, 180]`.
     *
     * Used for smoothing and for deciding whether the compass has moved enough to redraw.
     */
    fun shortestDeltaDegrees(from: Float, to: Float): Float {
        val delta = normalizeDegrees(to) - normalizeDegrees(from)
        return when {
            delta > HALF_CIRCLE_DEGREES -> delta - FULL_CIRCLE_DEGREES
            delta < -HALF_CIRCLE_DEGREES -> delta + FULL_CIRCLE_DEGREES
            else -> delta
        }
    }

    /** True when a reading is trustworthy enough to drive a heading-follow camera. */
    fun isReliable(accuracy: HeadingAccuracy): Boolean =
        (accuracy == HeadingAccuracy.HIGH) || (accuracy == HeadingAccuracy.MEDIUM)

    /**
     * Circular mean of [angles], or `null` for an empty list or a perfectly cancelling set
     * (e.g. `0°` and `180°`), where no meaningful average exists.
     */
    fun circularMeanDegrees(angles: List<Float>): Float? {
        if (angles.isEmpty()) return null
        var sumSin = 0.0
        var sumCos = 0.0
        angles.forEach { angle ->
            val radians = Math.toRadians(normalizeDegrees(angle).toDouble())
            sumSin += sin(radians)
            sumCos += cos(radians)
        }
        if (abs(sumSin) < DEGENERATE_EPSILON && abs(sumCos) < DEGENERATE_EPSILON) return null
        return normalizeDegrees(Math.toDegrees(atan2(sumSin, sumCos)).toFloat())
    }

    private const val HALF_CIRCLE_DEGREES: Float = 180f
    private const val DEGENERATE_EPSILON: Double = 1e-9
}

/**
 * Low-pass filter that works on the unit circle, so a reading crossing north (`350° → 10°`)
 * moves 20° through north instead of 340° through south.
 *
 * [smoothingFactor] is the share of the newest reading that is taken: `1.0` means no smoothing,
 * small values mean a steadier needle. The caller decides when a smoothed value is different
 * enough to publish; [update] always returns the current smoothed angle.
 */
class CircularHeadingSmoother(
    private val smoothingFactor: Float = DEFAULT_SMOOTHING_FACTOR,
) {

    init {
        require(smoothingFactor > 0f && smoothingFactor <= 1f) {
            "Smoothing factor must be in (0, 1]: $smoothingFactor"
        }
    }

    private var smoothed: Float? = null

    fun update(rawDegrees: Float): Float {
        val normalized = HeadingMath.normalizeDegrees(rawDegrees)
        val previous = smoothed
        if (previous == null) {
            smoothed = normalized
            return normalized
        }
        val delta = HeadingMath.shortestDeltaDegrees(previous, normalized)
        val next = HeadingMath.normalizeDegrees(previous + delta * smoothingFactor)
        smoothed = next
        return next
    }

    fun reset() {
        smoothed = null
    }

    companion object {
        /**
         * 0.18 keeps a walking compass responsive while damping magnetometer jitter; verified
         * only by reasoning and unit tests, not by a physical-device tuning session.
         */
        const val DEFAULT_SMOOTHING_FACTOR: Float = 0.18f
    }
}
