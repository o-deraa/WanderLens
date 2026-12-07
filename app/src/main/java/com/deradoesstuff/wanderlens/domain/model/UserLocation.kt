package com.deradoesstuff.wanderlens.domain.model

/**
 * A single device location fix, expressed without any framework type.
 *
 * Nothing in this type references `android.location.Location` or the Play Services client, so
 * the ViewModel and the UI can hold it safely across configuration changes and unit tests can
 * construct it directly.
 *
 * This is a *real* fix from a location provider. It is never synthesised: if the device has no
 * position, the app has no [UserLocation].
 */
data class UserLocation(
    val point: GeoPoint,
    /** Reported horizontal accuracy in metres. `UNKNOWN_ACCURACY_METERS` when the provider omits it. */
    val accuracyMeters: Float,
    /** Time of the fix, in milliseconds since the Unix epoch, as reported by the provider. */
    val timestampMillis: Long,
    /** Movement bearing in degrees (`0..360`), or `null` when the device is not moving. */
    val bearingDegrees: Float? = null,
    /** Movement speed in metres per second, or `null` when the provider has no speed estimate. */
    val speedMetersPerSecond: Float? = null,
) {

    init {
        require(accuracyMeters >= 0f) { "Accuracy must not be negative: $accuracyMeters" }
        require(accuracyMeters.isFinite()) { "Accuracy must be finite: $accuracyMeters" }
    }

    /** True when the provider reported a movement bearing rather than "unknown". */
    val hasBearing: Boolean get() = bearingDegrees != null

    /** True when the provider reported a movement speed rather than "unknown". */
    val hasSpeed: Boolean get() = speedMetersPerSecond != null

    companion object {
        /**
         * Conservative stand-in used when a provider returns a fix without an accuracy radius.
         * Chosen so such a fix is never treated as precise and never auto-centres the camera.
         */
        const val UNKNOWN_ACCURACY_METERS: Float = 2_000f
    }
}
