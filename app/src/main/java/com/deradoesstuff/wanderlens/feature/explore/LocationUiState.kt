package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.location.LocationAvailability
import com.deradoesstuff.wanderlens.core.permissions.LocationPermissionState
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import kotlin.math.roundToInt

/**
 * Everything the Explore screen needs to know about the device position.
 *
 * Kept separate from the camera and the selected coordinate on purpose: none of these values may
 * ever stand in for another (see the P2 plan, section 3).
 */
data class LocationUiState(
    val permission: LocationPermissionState = LocationPermissionState.Unknown,
    val availability: LocationAvailability = LocationAvailability.Available,
    val fix: UserLocation? = null,
    val isStale: Boolean = false,
    val isTracking: Boolean = false,
    val message: String? = null,
) {

    /** The fix that may be drawn as "you are here". A stale fix or disabled service is never used as current. */
    val activeFix: UserLocation? get() = fix?.takeIf { !isStale && availability == LocationAvailability.Available }

    /** Locate Me requires permission *and* a real, non-stale fix — never the fallback region. */
    val canLocate: Boolean get() = permission.canTrack && activeFix != null

    /** One-line status used by the Explore bottom panel. */
    fun summaryText(): String {
        if (!permission.canTrack) return "Location not shared · map stays fully usable"
        if (availability is LocationAvailability.ServicesDisabled) return "Location services are off"
        val current = fix ?: return "Waiting for a location fix"
        return when {
            isStale -> "Last known position · ${current.accuracyLabel()}"
            else -> "Your position · ${current.accuracyLabel()}"
        }
    }
}

/** Banner shown above the map when location needs the user's attention. */
data class LocationBanner(
    val title: String,
    val body: String,
    val action: LocationBannerAction = LocationBannerAction.NONE,
    val actionLabel: String? = null,
)

enum class LocationBannerAction { NONE, REQUEST_PERMISSION, OPEN_APP_SETTINGS, OPEN_LOCATION_SETTINGS }

/**
 * Decides which (if any) location banner is relevant.
 *
 * Permission problems win over availability problems, which win over provider failures, which
 * win over staleness: the user should be told the *most actionable* thing first.
 */
fun LocationUiState.banner(): LocationBanner? = when {
    permission is LocationPermissionState.DeniedPermanently -> LocationBanner(
        title = "Location is blocked",
        body = "Allow location for WanderLens in system settings to see your position.",
        action = LocationBannerAction.OPEN_APP_SETTINGS,
        actionLabel = "Open settings",
    )

    permission.isDenied -> LocationBanner(
        title = "Location is off",
        body = "The map works without it, but your position cannot be shown.",
        action = LocationBannerAction.REQUEST_PERMISSION,
        actionLabel = "Allow location",
    )

    permission is LocationPermissionState.Unknown -> LocationBanner(
        title = "Show your position",
        body = "WanderLens uses your location only while Explore is open. Nothing is stored.",
        action = LocationBannerAction.REQUEST_PERMISSION,
        actionLabel = "Allow location",
    )

    availability is LocationAvailability.ServicesDisabled -> LocationBanner(
        title = "Location services are off",
        body = "Turn on device location to see where you are on the map.",
        action = LocationBannerAction.OPEN_LOCATION_SETTINGS,
        actionLabel = "Location settings",
    )

    availability is LocationAvailability.PlayServicesUnavailable -> LocationBanner(
        title = "Location unavailable",
        body = "Google Play Services is missing or out of date on this device.",
    )

    message != null -> LocationBanner(
        title = "Location problem",
        body = message,
    )

    isStale -> LocationBanner(
        title = "Showing last known position",
        body = "The most recent fix is out of date. Move to an open area to refresh it.",
    )

    else -> null
}

/** Accuracy rendered for humans; never claims precision the provider did not report. */
fun UserLocation.accuracyLabel(): String = "±${accuracyMeters.roundToInt()} m"
