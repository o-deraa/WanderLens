package com.deradoesstuff.wanderlens.core.permissions

/**
 * Foreground location permission state.
 *
 * `ACCESS_BACKGROUND_LOCATION` is intentionally absent: P2 is foreground-only.
 *
 * [Unknown] means "not granted and not yet asked" so the UI can show a rationale *before* the
 * system dialog. After a denial the state becomes [Denied] or [DeniedPermanently].
 */
sealed interface LocationPermissionState {

    /** True when fixes may be requested. Both precise and approximate grants qualify. */
    val canTrack: Boolean

    /** True for both denial states, i.e. the user has to be told why there is no blue dot. */
    val isDenied: Boolean

    data object Unknown : LocationPermissionState {
        override val canTrack: Boolean get() = false
        override val isDenied: Boolean get() = false
    }

    data object GrantedPrecise : LocationPermissionState {
        override val canTrack: Boolean get() = true
        override val isDenied: Boolean get() = false
    }

    data object GrantedApproximate : LocationPermissionState {
        override val canTrack: Boolean get() = true
        override val isDenied: Boolean get() = false
    }

    data object Denied : LocationPermissionState {
        override val canTrack: Boolean get() = false
        override val isDenied: Boolean get() = true
    }

    /** Denied with "don't ask again" (or denied twice): only the system settings screen can help. */
    data object DeniedPermanently : LocationPermissionState {
        override val canTrack: Boolean get() = false
        override val isDenied: Boolean get() = true
    }

    companion object {
        /**
         * Same values as `Manifest.permission.*`. Duplicated as plain strings so this mapping
         * stays a pure function that JVM unit tests can exercise.
         */
        const val PERMISSION_FINE_LOCATION: String = "android.permission.ACCESS_FINE_LOCATION"
        const val PERMISSION_COARSE_LOCATION: String = "android.permission.ACCESS_COARSE_LOCATION"

        /**
         * Maps a permission result to a state.
         *
         * @param rationaleRequired `shouldShowRequestPermissionRationale` after the request.
         *        `false` after a denial means the system will no longer show the dialog.
         */
        fun fromPermissions(
            fineGranted: Boolean,
            coarseGranted: Boolean,
            rationaleRequired: Boolean,
        ): LocationPermissionState = when {
            fineGranted -> GrantedPrecise
            coarseGranted -> GrantedApproximate
            rationaleRequired -> Denied
            else -> DeniedPermanently
        }
    }
}
