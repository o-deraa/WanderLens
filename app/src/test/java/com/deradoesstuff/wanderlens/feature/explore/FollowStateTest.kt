package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.location.LocationPolicy
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowStateTest {

    private val now = 1_700_000_000_000L
    private val here = GeoPoint(-7.2575, 112.7521)
    private val elsewhere = GeoPoint(-7.26, 112.76)

    private fun fix(
        point: GeoPoint = here,
        ageMillis: Long = 0L,
        accuracyMeters: Float = 15f,
    ) = UserLocation(
        point = point,
        accuracyMeters = accuracyMeters,
        timestampMillis = now - ageMillis,
    )

    @Test
    fun firstSuitableFixCentresTheCameraOnceAndStartsFollowing() {
        val outcome = FollowState().onLocationFix(fix(), now)

        assertEquals(here, outcome.recenterOn)
        assertTrue(outcome.state.isFollowing)
        assertTrue(outcome.state.hasAutoCentered)
    }

    @Test
    fun autoCentringNeverRepeatsAfterTheUserTookOver() {
        val explored = FollowState().onUserMapInteraction()

        val outcome = explored.onLocationFix(fix(), now)

        assertNull(outcome.recenterOn)
        assertFalse(outcome.state.isFollowing)
        assertFalse(outcome.state.hasAutoCentered)
    }

    @Test
    fun followingTracksEverySuitableFix() {
        val following = FollowState().onLocationFix(fix(), now).state

        val outcome = following.onLocationFix(fix(point = elsewhere), now)

        assertEquals(elsewhere, outcome.recenterOn)
        assertTrue(outcome.state.isFollowing)
    }

    @Test
    fun aStaleFixNeverMovesTheCamera() {
        val stale = fix(ageMillis = LocationPolicy.STALE_AFTER_MILLIS + 1)

        val outcome = FollowState().onLocationFix(stale, now)

        assertNull(outcome.recenterOn)
        assertFalse(outcome.state.isFollowing)
    }

    @Test
    fun aCoarseFixNeverAutoCentres() {
        val coarse = fix(accuracyMeters = LocationPolicy.SUITABLE_ACCURACY_METERS + 1f)

        val outcome = FollowState().onLocationFix(coarse, now)

        assertNull(outcome.recenterOn)
        assertFalse(outcome.state.isFollowing)
    }

    @Test
    fun userGestureStopsFollowingAndBlocksAutoCentring() {
        val following = FollowState().onLocationFix(fix(), now).state

        val stopped = following.onUserMapInteraction()

        assertFalse(stopped.isFollowing)
        assertTrue(stopped.userHasExplored)
        assertTrue(stopped.hasAutoCentered)
    }

    @Test
    fun locateMeReenablesFollowingAndRecentres() {
        val explored = FollowState().onUserMapInteraction()

        val outcome = explored.onLocateMe(fix(point = elsewhere), now)

        assertEquals(elsewhere, outcome.recenterOn)
        assertTrue(outcome.state.isFollowing)
    }

    @Test
    fun locateMeIsANoOpWithoutAUsableFix() {
        val state = FollowState().onUserMapInteraction()

        assertNull(state.onLocateMe(null, now).recenterOn)
        assertFalse(state.onLocateMe(null, now).state.isFollowing)

        val stale = fix(ageMillis = LocationPolicy.STALE_AFTER_MILLIS + 1)
        assertNull(state.onLocateMe(stale, now).recenterOn)
        assertFalse(state.onLocateMe(stale, now).state.isFollowing)
    }

    @Test
    fun returningToTheFallbackRegionEndsFollowing() {
        val following = FollowState().onLocationFix(fix(), now).state

        val stopped = following.onCameraResetToFallback()

        assertFalse(stopped.isFollowing)
        assertTrue(stopped.userHasExplored)
    }

    @Test
    fun defaultStateDoesNotFollow() {
        val initial = FollowState()

        assertFalse(initial.isFollowing)
        assertFalse(initial.hasAutoCentered)
        assertFalse(initial.userHasExplored)
    }
}
