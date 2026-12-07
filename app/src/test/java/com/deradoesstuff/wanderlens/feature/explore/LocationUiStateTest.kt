package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.location.LocationAvailability
import com.deradoesstuff.wanderlens.core.permissions.LocationPermissionState
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationUiStateTest {

    private val fix = UserLocation(
        point = GeoPoint(-7.2575, 112.7521),
        accuracyMeters = 12f,
        timestampMillis = 1_700_000_000_000L,
    )

    private fun healthy(fix: UserLocation? = null, isStale: Boolean = false) = LocationUiState(
        permission = LocationPermissionState.GrantedPrecise,
        availability = LocationAvailability.Available,
        fix = fix,
        isStale = isStale,
        isTracking = true,
    )

    @Test
    fun activeFixIsHiddenWhileStale() {
        assertNull(healthy(fix = fix, isStale = true).activeFix)
        assertEquals(fix, healthy(fix = fix).activeFix)
    }

    @Test
    fun locateMeNeedsPermissionAndAFreshFix() {
        assertFalse(healthy().canLocate)
        assertFalse(healthy(fix = fix, isStale = true).canLocate)
        assertFalse(
            healthy(fix = fix).copy(permission = LocationPermissionState.Denied).canLocate,
        )
        assertTrue(healthy(fix = fix).canLocate)
    }

    @Test
    fun summaryTextNeverClaimsAPositionWithoutPermission() {
        assertEquals(
            "Location not shared · map stays fully usable",
            LocationUiState(permission = LocationPermissionState.Denied).summaryText(),
        )
        assertEquals("Waiting for a location fix", healthy().summaryText())
        assertEquals("Your position · ±12 m", healthy(fix = fix).summaryText())
        assertEquals("Last known position · ±12 m", healthy(fix = fix, isStale = true).summaryText())
    }

    @Test
    fun firstRunAsksForPermission() {
        val banner = LocationUiState().banner()

        assertNotNull(banner)
        assertEquals(LocationBannerAction.REQUEST_PERMISSION, banner!!.action)
    }

    @Test
    fun deniedPermissionOffersAnotherRequest() {
        val banner = LocationUiState(permission = LocationPermissionState.Denied).banner()

        assertEquals(LocationBannerAction.REQUEST_PERMISSION, banner!!.action)
    }

    @Test
    fun permanentlyDeniedPermissionPointsAtSettings() {
        val banner = LocationUiState(permission = LocationPermissionState.DeniedPermanently).banner()

        assertEquals(LocationBannerAction.OPEN_APP_SETTINGS, banner!!.action)
    }

    @Test
    fun disabledLocationServicesPointAtSystemLocationSettings() {
        val banner = healthy(fix = fix)
            .copy(availability = LocationAvailability.ServicesDisabled)
            .banner()

        assertEquals(LocationBannerAction.OPEN_LOCATION_SETTINGS, banner!!.action)
    }

    @Test
    fun missingPlayServicesIsExplainedWithoutAnAction() {
        val banner = healthy(fix = fix)
            .copy(availability = LocationAvailability.PlayServicesUnavailable)
            .banner()

        assertEquals(LocationBannerAction.NONE, banner!!.action)
    }

    @Test
    fun providerFailureIsSurfaced() {
        val banner = healthy(fix = fix).copy(message = "The location provider is unavailable.").banner()

        assertEquals("The location provider is unavailable.", banner!!.body)
    }

    @Test
    fun staleFixIsExplained() {
        val banner = healthy(fix = fix, isStale = true).banner()

        assertNotNull(banner)
        assertEquals(LocationBannerAction.NONE, banner!!.action)
    }

    @Test
    fun healthyStateShowsNoBanner() {
        assertNull(healthy(fix = fix).banner())
    }

    @Test
    fun permissionProblemsWinOverAvailabilityProblems() {
        val banner = LocationUiState(
            permission = LocationPermissionState.Denied,
            availability = LocationAvailability.ServicesDisabled,
        ).banner()

        assertEquals(LocationBannerAction.REQUEST_PERMISSION, banner!!.action)
    }
}
