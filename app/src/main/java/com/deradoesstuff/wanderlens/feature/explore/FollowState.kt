package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.location.LocationPolicy
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.UserLocation

/**
 * Follow-mode state machine for the Explore map.
 *
 * Three independent facts are tracked here, and mixing them up is what makes follow mode
 * "fight" the user:
 *
 * - [mode] — the user's intent: free exploration, location following, or heading following.
 * - [hasAutoCentered] — the automatic one-off centring already happened; it must never repeat.
 * - [userHasExplored] — the user has deliberately moved the map, so automatic centring is off
 *   for the rest of the session unless they explicitly ask for it again.
 *
 * Pure data + pure functions, so every transition is unit-tested without a `MapView` or a
 * sensor.
 */
data class FollowState(
    val mode: CameraMode = CameraMode.FREE_EXPLORE,
    val hasAutoCentered: Boolean = false,
    val userHasExplored: Boolean = false,
) {

    /** Retained for callers that only care whether the camera is tracking the user at all. */
    val isFollowing: Boolean get() = mode.isFollowing

    val isFollowingHeading: Boolean get() = mode == CameraMode.FOLLOW_HEADING

    /**
     * Applies a location fix.
     *
     * - Unsuitable fixes (stale or too imprecise) never move the camera.
     * - While following (either mode), every suitable fix recentres.
     * - Otherwise the camera centres **once**, and only if the user has not taken over.
     */
    fun onLocationFix(location: UserLocation, nowMillis: Long): FollowOutcome {
        if (!LocationPolicy.isSuitableForCentering(location, nowMillis)) return FollowOutcome(this)
        return when (mode) {
            CameraMode.FREE_EXPLORE ->
                if (!hasAutoCentered && !userHasExplored) {
                    FollowOutcome(
                        state = copy(mode = CameraMode.FOLLOW_LOCATION, hasAutoCentered = true),
                        recenterOn = location.point,
                    )
                } else {
                    FollowOutcome(this)
                }

            CameraMode.FOLLOW_LOCATION,
            CameraMode.FOLLOW_HEADING,
            -> FollowOutcome(this, location.point)
        }
    }

    /** A gesture on the map: following stops immediately and never resumes on its own. */
    fun onUserMapInteraction(): FollowState =
        copy(mode = CameraMode.FREE_EXPLORE, userHasExplored = true)

    /**
     * The "Locate Me" control: location following is re-enabled explicitly and the camera moves
     * to the current fix. Returns no recentre target when there is no usable fix, which is also
     * how the UI decides to disable the control.
     */
    fun onLocateMe(location: UserLocation?, nowMillis: Long): FollowOutcome {
        val usable = location?.takeIf { !LocationPolicy.isStale(it, nowMillis) }
            ?: return FollowOutcome(this)
        return FollowOutcome(
            state = copy(mode = CameraMode.FOLLOW_LOCATION, hasAutoCentered = true),
            recenterOn = usable.point,
        )
    }

    /**
     * Explicit heading-follow request.
     *
     * Entering the mode must never be a silent no-op: the compass can rotate the map as soon as
     * there is a heading, whether or not a position is available. When there *is* a usable fix the
     * camera also recentres on it; when there is not, the camera keeps its target and only rotates.
     */
    fun onHeadingFollowEnabled(location: UserLocation?, nowMillis: Long): FollowOutcome {
        val usable = location?.takeIf { !LocationPolicy.isStale(it, nowMillis) }
        return FollowOutcome(
            state = copy(
                mode = CameraMode.FOLLOW_HEADING,
                hasAutoCentered = hasAutoCentered || (usable != null),
            ),
            recenterOn = usable?.point,
        )
    }

    /**
     * Leaving heading-follow returns to location following, not free exploration: the user asked
     * to stop rotating the map, not to stop tracking their position.
     */
    fun onHeadingFollowDisabled(): FollowState =
        if (mode == CameraMode.FOLLOW_HEADING) copy(mode = CameraMode.FOLLOW_LOCATION) else this

    /** Sensor loss must degrade to location following instead of leaving a frozen bearing. */
    fun onHeadingUnavailable(): FollowState = onHeadingFollowDisabled()

    /** Returning to the Surabaya fallback viewport is a deliberate exploration: following ends. */
    fun onCameraResetToFallback(): FollowState =
        copy(mode = CameraMode.FREE_EXPLORE, userHasExplored = true)
}

/**
 * Result of a transition: the new state plus, optionally, the coordinate the camera should move
 * to. Keeping the "should the camera move" decision here makes it testable without the SDK.
 */
data class FollowOutcome(
    val state: FollowState,
    val recenterOn: GeoPoint? = null,
)
