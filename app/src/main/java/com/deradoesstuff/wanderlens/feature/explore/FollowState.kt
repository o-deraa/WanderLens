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
 * - [isFollowing] — new fixes should move the camera.
 * - [hasAutoCentered] — the automatic one-off centring already happened; it must never repeat.
 * - [userHasExplored] — the user has deliberately moved the map, so automatic centring is off
 *   for the rest of the session unless they explicitly ask for it again.
 *
 * Pure data + pure functions, so every transition is unit-tested without a `MapView`.
 */
data class FollowState(
    val isFollowing: Boolean = false,
    val hasAutoCentered: Boolean = false,
    val userHasExplored: Boolean = false,
) {

    /**
     * Applies a location fix.
     *
     * - Unsuitable fixes (stale or too imprecise) never move the camera.
     * - While following, every suitable fix recentres.
     * - Otherwise the camera centres **once**, and only if the user has not taken over.
     */
    fun onLocationFix(location: UserLocation, nowMillis: Long): FollowOutcome {
        if (!LocationPolicy.isSuitableForCentering(location, nowMillis)) return FollowOutcome(this)
        return when {
            isFollowing -> FollowOutcome(this, location.point)
            !hasAutoCentered && !userHasExplored ->
                FollowOutcome(copy(isFollowing = true, hasAutoCentered = true), location.point)

            else -> FollowOutcome(this)
        }
    }

    /** A gesture on the map: follow mode stops immediately and never resumes on its own. */
    fun onUserMapInteraction(): FollowState = copy(isFollowing = false, userHasExplored = true)

    /**
     * The "Locate Me" control: follow mode is re-enabled explicitly and the camera moves to the
     * current fix. Returns no recentre target when there is no usable fix, which is also how the
     * UI decides to disable the control.
     */
    fun onLocateMe(location: UserLocation?, nowMillis: Long): FollowOutcome {
        val usable = location?.takeIf { !LocationPolicy.isStale(it, nowMillis) }
            ?: return FollowOutcome(this)
        return FollowOutcome(copy(isFollowing = true, hasAutoCentered = true), usable.point)
    }

    /** Returning to the Surabaya fallback viewport is a deliberate exploration: follow mode ends. */
    fun onCameraResetToFallback(): FollowState = copy(isFollowing = false, userHasExplored = true)
}

/**
 * Result of a transition: the new state plus, optionally, the coordinate the camera should move
 * to. Keeping the "should the camera move" decision here makes it testable without the SDK.
 */
data class FollowOutcome(
    val state: FollowState,
    val recenterOn: GeoPoint? = null,
)
