package com.deradoesstuff.wanderlens.feature.explore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The map bearing is where the camera faces, clockwise from north. These tests pin down the
 * three-mode rule and, in particular, that free exploration never rotates on its own.
 */
class CameraHeadingPolicyTest {

    private val tolerance = 1e-4

    @Test
    fun onlyHeadingFollowRotatesTheMap() {
        assertFalse(CameraHeadingPolicy.shouldRotate(CameraMode.FREE_EXPLORE))
        assertFalse(CameraHeadingPolicy.shouldRotate(CameraMode.FOLLOW_LOCATION))
        assertTrue(CameraHeadingPolicy.shouldRotate(CameraMode.FOLLOW_HEADING))
    }

    @Test
    fun freeExploreKeepsWhateverBearingTheUserChose() {
        val bearing = CameraHeadingPolicy.cameraBearingFor(
            mode = CameraMode.FREE_EXPLORE,
            headingDegrees = 90f,
            currentBearing = 33.0,
        )

        assertEquals(33.0, bearing, tolerance)
    }

    @Test
    fun locationFollowKeepsTheBearingButStillRecentres() {
        val bearing = CameraHeadingPolicy.cameraBearingFor(
            mode = CameraMode.FOLLOW_LOCATION,
            headingDegrees = 200f,
            currentBearing = 0.0,
        )

        assertEquals(0.0, bearing, tolerance)
    }

    @Test
    fun headingFollowUsesTheDeviceHeadingAsMapBearing() {
        val bearing = CameraHeadingPolicy.cameraBearingFor(
            mode = CameraMode.FOLLOW_HEADING,
            headingDegrees = 270f,
            currentBearing = 0.0,
        )

        assertEquals(270.0, bearing, tolerance)
    }

    @Test
    fun headingFollowNormalisesTheHeading() {
        val bearing = CameraHeadingPolicy.cameraBearingFor(
            mode = CameraMode.FOLLOW_HEADING,
            headingDegrees = 450f,
            currentBearing = 0.0,
        )

        assertEquals(90.0, bearing, tolerance)
    }

    @Test
    fun headingFollowIgnoresSubDegreeNoise() {
        assertFalse(
            CameraHeadingPolicy.shouldApply(
                mode = CameraMode.FOLLOW_HEADING,
                currentBearing = 10.0,
                headingDegrees = 10.4f,
                minDeltaDegrees = 1f,
            ),
        )
        assertTrue(
            CameraHeadingPolicy.shouldApply(
                mode = CameraMode.FOLLOW_HEADING,
                currentBearing = 10.0,
                headingDegrees = 12f,
                minDeltaDegrees = 1f,
            ),
        )
    }

    @Test
    fun headingFollowUsesTheShortWayAcrossNorth() {
        // 350° -> 5° is a 15° move through north, not a 345° move through south.
        assertTrue(
            CameraHeadingPolicy.shouldApply(
                mode = CameraMode.FOLLOW_HEADING,
                currentBearing = 350.0,
                headingDegrees = 5f,
                minDeltaDegrees = 10f,
            ),
        )
    }

    @Test
    fun freeExploreNeverAppliesAHeading() {
        assertFalse(
            CameraHeadingPolicy.shouldApply(
                mode = CameraMode.FREE_EXPLORE,
                currentBearing = 0.0,
                headingDegrees = 180f,
                minDeltaDegrees = 1f,
            ),
        )
    }
}
