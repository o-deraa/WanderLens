package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.sensor.HeadingMath
import kotlin.math.abs

/**
 * How the map camera relates to the device.
 *
 * - [FREE_EXPLORE] — the user owns the camera. Nothing moves or rotates it automatically.
 * - [FOLLOW_LOCATION] — new fixes recentre the camera; bearing stays wherever the user put it.
 * - [FOLLOW_HEADING] — new fixes recentre **and** the camera bearing tracks the compass, so
 *   "up" on screen is where the device points.
 *
 * Kept separate from [FollowState]'s one-off centring bookkeeping: the mode is the user's
 * intent, the flags are the safety rails that stop the camera fighting a gesture.
 */
enum class CameraMode {
    FREE_EXPLORE,
    FOLLOW_LOCATION,
    FOLLOW_HEADING,
    ;

    val isFollowing: Boolean get() = this != FREE_EXPLORE
}

/**
 * Pure rules binding device heading to map bearing.
 *
 * The map bearing is the direction the camera faces, clockwise from north. When following the
 * heading it must equal the device heading; in every other mode the bearing is left alone.
 * This is deliberately *not* `UserLocation.bearingDegrees`, which is movement direction.
 */
object CameraHeadingPolicy {

    /** True only in [CameraMode.FOLLOW_HEADING]; free exploration must never rotate on its own. */
    fun shouldRotate(mode: CameraMode): Boolean = mode == CameraMode.FOLLOW_HEADING

    /** Camera bearing for a heading, leaving [currentBearing] untouched outside heading-follow. */
    fun cameraBearingFor(
        mode: CameraMode,
        headingDegrees: Float,
        currentBearing: Double,
    ): Double = if (shouldRotate(mode)) {
        HeadingMath.normalizeDegrees(headingDegrees).toDouble()
    } else {
        currentBearing
    }

    /**
     * Whether a heading sample is worth applying: only in heading-follow, and only when it moves
     * the bearing by at least [minDeltaDegrees]. Prevents a stream of sub-degree sensor samples
     * from animating the camera continuously.
     */
    fun shouldApply(
        mode: CameraMode,
        currentBearing: Double,
        headingDegrees: Float,
        minDeltaDegrees: Float,
    ): Boolean = shouldRotate(mode) &&
        (abs(HeadingMath.shortestDeltaDegrees(currentBearing.toFloat(), headingDegrees)) >= minDeltaDegrees)
}
