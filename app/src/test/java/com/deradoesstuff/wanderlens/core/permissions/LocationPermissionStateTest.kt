package com.deradoesstuff.wanderlens.core.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPermissionStateTest {

    @Test
    fun preciseGrantEnablesTracking() {
        val state = LocationPermissionState.fromPermissions(
            fineGranted = true,
            coarseGranted = true,
            rationaleRequired = false,
        )

        assertEquals(LocationPermissionState.GrantedPrecise, state)
        assertTrue(state.canTrack)
        assertFalse(state.isDenied)
    }

    @Test
    fun approximateGrantStillEnablesTracking() {
        val state = LocationPermissionState.fromPermissions(
            fineGranted = false,
            coarseGranted = true,
            rationaleRequired = false,
        )

        assertEquals(LocationPermissionState.GrantedApproximate, state)
        assertTrue(state.canTrack)
        assertFalse(state.isDenied)
    }

    @Test
    fun denialWithRationaleIsRecoverable() {
        val state = LocationPermissionState.fromPermissions(
            fineGranted = false,
            coarseGranted = false,
            rationaleRequired = true,
        )

        assertEquals(LocationPermissionState.Denied, state)
        assertFalse(state.canTrack)
        assertTrue(state.isDenied)
    }

    @Test
    fun denialWithoutRationaleIsPermanent() {
        val state = LocationPermissionState.fromPermissions(
            fineGranted = false,
            coarseGranted = false,
            rationaleRequired = false,
        )

        assertEquals(LocationPermissionState.DeniedPermanently, state)
        assertFalse(state.canTrack)
        assertTrue(state.isDenied)
    }

    @Test
    fun unknownIsNeitherGrantedNorDenied() {
        assertFalse(LocationPermissionState.Unknown.canTrack)
        assertFalse(LocationPermissionState.Unknown.isDenied)
    }

    @Test
    fun permissionStringsMatchThePlatformValues() {
        assertEquals(
            "android.permission.ACCESS_FINE_LOCATION",
            LocationPermissionState.PERMISSION_FINE_LOCATION,
        )
        assertEquals(
            "android.permission.ACCESS_COARSE_LOCATION",
            LocationPermissionState.PERMISSION_COARSE_LOCATION,
        )
    }
}
