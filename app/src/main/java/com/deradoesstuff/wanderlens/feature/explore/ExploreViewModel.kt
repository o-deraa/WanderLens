package com.deradoesstuff.wanderlens.feature.explore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deradoesstuff.wanderlens.core.common.UiState
import com.deradoesstuff.wanderlens.core.location.LocationAvailability
import com.deradoesstuff.wanderlens.core.location.LocationPolicy
import com.deradoesstuff.wanderlens.core.location.LocationProvider
import com.deradoesstuff.wanderlens.core.location.LocationUpdate
import com.deradoesstuff.wanderlens.core.map.MapCameraState
import com.deradoesstuff.wanderlens.core.map.MapLayerState
import com.deradoesstuff.wanderlens.core.map.MapStyle
import com.deradoesstuff.wanderlens.core.permissions.LocationPermissionState
import com.deradoesstuff.wanderlens.core.sensor.CircularHeadingSmoother
import com.deradoesstuff.wanderlens.core.sensor.HeadingAvailability
import com.deradoesstuff.wanderlens.core.sensor.HeadingMath
import com.deradoesstuff.wanderlens.core.sensor.HeadingProvider
import com.deradoesstuff.wanderlens.core.sensor.MagneticDeclinationProvider
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Heading
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns the Explore screen state.
 *
 * Deliberately free of `MapView`, `LatLng`, `Location`, `Sensor` and any other SDK type: the map
 * is a rendering detail of `WanderLensMap`, the position is a detail of [LocationProvider], and
 * the orientation is a detail of [HeadingProvider]. This ViewModel survives configuration changes
 * without holding on to a destroyed view or a callback.
 *
 * Five things are tracked separately and never substituted for one another: the map camera, the
 * selected coordinate, the real device fix, the Surabaya fallback region, and the device heading.
 */
class ExploreViewModel(
    private val locationProvider: LocationProvider,
    /** MapTiler key from the build config; `null`/blank leaves only the Default layer usable. */
    private val satelliteApiKey: String? = null,
    /** Device orientation source; `null` leaves the compass unavailable, which is a valid state. */
    private val headingProvider: HeadingProvider? = null,
    /** Magnetic declination source; without it the compass honestly reports magnetic north. */
    private val declinationProvider: MagneticDeclinationProvider? = null,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Viewport shown by the map. Starts at the fallback region, never at a "user" position. */
    private val _camera = MutableStateFlow(MapCameraState.DEFAULT)
    val camera: StateFlow<MapCameraState> = _camera.asStateFlow()

    /** Coordinate dropped by the user, if any. Independent from the camera and from location. */
    private val _selectedPoint = MutableStateFlow<GeoPoint?>(null)
    val selectedPoint: StateFlow<GeoPoint?> = _selectedPoint.asStateFlow()

    private val _mapLoadState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val mapLoadState: StateFlow<UiState<Unit>> = _mapLoadState.asStateFlow()

    /** Incremented by [retryMapLoad] so the map host re-applies the style. */
    private val _retryToken = MutableStateFlow(0)
    val retryToken: StateFlow<Int> = _retryToken.asStateFlow()

    private val _location = MutableStateFlow(LocationUiState())
    val location: StateFlow<LocationUiState> = _location.asStateFlow()

    private val _follow = MutableStateFlow(FollowState())
    val follow: StateFlow<FollowState> = _follow.asStateFlow()

    private val _heading = MutableStateFlow(HeadingUiState())
    val heading: StateFlow<HeadingUiState> = _heading.asStateFlow()

    /** Which base layer is active and which ones are selectable. */
    private val _mapLayer = MutableStateFlow(MapLayerState.forApiKey(satelliteApiKey))
    val mapLayer: StateFlow<MapLayerState> = _mapLayer.asStateFlow()

    /** Style URL the map host should apply. Derived from [mapLayer] so the two never disagree. */
    private val _styleUrl = MutableStateFlow(MapStyle.DEFAULT.urlOrDefault(satelliteApiKey))
    val styleUrl: StateFlow<String> = _styleUrl.asStateFlow()

    private var trackingJob: Job? = null
    private var headingJob: Job? = null
    private var screenActive = false

    private val headingSmoother = CircularHeadingSmoother()
    private var lastHeadingCameraUpdateAt = 0L

    // --- Screen lifecycle -------------------------------------------------------------------

    /** Called when the Explore destination enters composition; tracking only runs while it is active. */
    fun onScreenStarted() {
        screenActive = true
        startTrackingIfPossible()
        startHeadingIfPossible()
    }

    /** Called when the Explore destination leaves composition. No background updates. */
    fun onScreenStopped() {
        screenActive = false
        stopTracking()
        stopHeading()
    }

    /** Re-checks permission and system location settings, e.g. after returning from settings. */
    fun refreshLocation() {
        startTrackingIfPossible(forceRestart = true)
    }

    fun onPermissionChanged(state: LocationPermissionState) {
        _location.update { it.copy(permission = state) }
        startTrackingIfPossible()
    }

    // --- Map --------------------------------------------------------------------------------

    fun updateQuery(value: String) {
        _query.value = value
    }

    /** Called when the map settles; keeps gestures (pan/zoom/rotate/tilt) as the source of truth. */
    fun onMapCameraIdle(camera: MapCameraState) {
        _camera.value = if (_follow.value.mode == CameraMode.FOLLOW_HEADING) {
            // The compass owns the bearing in this mode. An idle callback from an in-flight
            // animation must not pull it back to an older value.
            _camera.value.copy(target = camera.target, zoom = camera.zoom, tilt = camera.tilt)
        } else {
            camera
        }
    }

    fun onMapTap(point: GeoPoint) {
        _selectedPoint.value = point
    }

    fun clearSelectedPoint() {
        _selectedPoint.value = null
    }

    fun zoomBy(delta: Double) {
        _camera.value = _camera.value.zoomedBy(delta)
    }

    /**
     * Resets the map bearing to north. In heading-follow this also stops the automatic rotation,
     * otherwise the next sensor sample would immediately undo the reset; the user returns to
     * location following rather than losing position tracking.
     */
    fun resetNorth() {
        if (_follow.value.mode == CameraMode.FOLLOW_HEADING) {
            _follow.value = _follow.value.onHeadingFollowDisabled()
        }
        _camera.value = _camera.value.facingNorth()
    }

    /** Returns to the Surabaya fallback viewport. Does not claim to be the user's position. */
    fun resetToFallbackRegion() {
        _follow.value = _follow.value.onCameraResetToFallback()
        _camera.value = MapCameraState.DEFAULT
    }

    fun onMapLoadStateChange(state: UiState<Unit>) {
        _mapLoadState.value = state
    }

    fun retryMapLoad() {
        _mapLoadState.value = UiState.Loading
        _retryToken.value += 1
    }

    /**
     * Switches the base layer.
     *
     * Only the style URL changes: the map host re-applies the style on the existing `MapView`, and
     * camera, selection pin, user dot, heading cone and follow mode are preserved because they
     * live in this ViewModel rather than in the style. Selecting a layer that needs a key that was
     * not configured is a no-op, so the Default map always stays usable.
     */
    fun selectMapStyle(style: MapStyle) {
        val next = _mapLayer.value.select(style)
        if (next.selected == _mapLayer.value.selected) return
        _mapLayer.value = next
        _styleUrl.value = next.selected.urlOrDefault(satelliteApiKey)
    }

    // --- Location & follow mode -------------------------------------------------------------

    /** Any deliberate gesture on the map ends follow mode until the user asks for it again. */
    fun onMapUserInteraction() {
        _follow.value = _follow.value.onUserMapInteraction()
    }

    /** Explicit "Locate Me": re-enables location following and recentres once. */
    fun locateMe() {
        val outcome = _follow.value.onLocateMe(_location.value.activeFix, System.currentTimeMillis())
        _follow.value = outcome.state
        outcome.recenterOn?.let { point -> _camera.value = _camera.value.centeredOn(point, FOLLOW_ZOOM) }
    }

    /**
     * Explicit heading-follow toggle. The map starts tracking the compass immediately; the camera
     * is recentred while a usable fix exists (outside the permission/GPS problem where the compass
     * still works, the map simply rotates in place). Leaving returns to location following so the
     * map keeps tracking the user's position.
     */
    fun toggleHeadingFollow() {
        val current = _follow.value
        if (current.mode == CameraMode.FOLLOW_HEADING) {
            _follow.value = current.onHeadingFollowDisabled()
            return
        }

        val outcome = current.onHeadingFollowEnabled(
            location = _location.value.activeFix,
            nowMillis = System.currentTimeMillis(),
        )
        _follow.value = outcome.state
        outcome.recenterOn?.let { point -> _camera.value = _camera.value.centeredOn(point, FOLLOW_ZOOM) }

        // Align to the current reading right away, so the map does not wait for the next sample.
        lastHeadingCameraUpdateAt = 0L
        _heading.value.heading?.let { alignCameraToHeading(it.degreesFromNorth) }
    }

    private fun startTrackingIfPossible(forceRestart: Boolean = false) {
        val permission = _location.value.permission
        if (!screenActive || !permission.canTrack) {
            stopTracking()
            return
        }

        val availability = locationProvider.availability()
        if (availability != LocationAvailability.Available) {
            stopTracking()
            _location.update {
                it.copy(availability = availability, isTracking = false)
            }
            return
        }

        if (forceRestart) stopTracking()
        if (trackingJob?.isActive == true) {
            _location.update { it.copy(availability = availability) }
            return
        }

        _location.update { it.copy(availability = availability, isTracking = true, message = null) }
        trackingJob = viewModelScope.launch {
            locationProvider.locationUpdates().collect { update ->
                when (update) {
                    is LocationUpdate.Fix -> onFix(update.location)
                    is LocationUpdate.Failure -> _location.update {
                        it.copy(message = update.message, isTracking = false)
                    }
                }
            }
        }
    }

    private fun stopTracking() {
        trackingJob?.cancel()
        trackingJob = null
        _location.update { it.copy(isTracking = false) }
    }

    private fun onFix(location: UserLocation) {
        val now = System.currentTimeMillis()
        val stale = LocationPolicy.isStale(location, now)
        _location.update { it.copy(fix = location, isStale = stale, message = null) }

        val outcome = _follow.value.onLocationFix(location, now)
        _follow.value = outcome.state
        outcome.recenterOn?.let { point -> _camera.value = _camera.value.centeredOn(point, FOLLOW_ZOOM) }
    }

    // --- Heading ----------------------------------------------------------------------------

    private fun startHeadingIfPossible() {
        val provider = headingProvider ?: return

        val availability = provider.availability()
        if (availability != HeadingAvailability.AVAILABLE) {
            stopHeading()
            _heading.value = HeadingUiState.unavailable()
            _follow.value = _follow.value.onHeadingUnavailable()
            return
        }

        if (headingJob?.isActive == true) return
        _heading.update { it.copy(availability = availability, message = null) }

        headingJob = viewModelScope.launch {
            provider.headings()
                .onCompletion { cause ->
                    // A normal completion means the provider had no usable sensor after all.
                    // Cancellation (screen stopped) must not rewrite the state.
                    if ((cause == null) && (_heading.value.heading == null)) {
                        _heading.value = HeadingUiState.unavailable()
                        _follow.value = _follow.value.onHeadingUnavailable()
                    }
                }
                .collect { reading -> onHeading(reading) }
        }
    }

    private fun stopHeading() {
        headingJob?.cancel()
        headingJob = null
        headingSmoother.reset()
    }

    /**
     * Applies declination (only with a fresh fix), smooths the angle on the unit circle and
     * publishes a new state only when the change is visible. This is what keeps a 15–60 Hz sensor
     * stream from recomposing the screen continuously.
     */
    private fun onHeading(raw: Heading) {
        val declination = declinationDegreesOrNull()
        val isTrueNorth = declination != null
        val target = HeadingMath.normalizeDegrees(raw.degreesFromNorth + (declination ?: 0f))
        val smoothed = headingSmoother.update(target)

        val current = _heading.value
        val previous = current.heading
        val changed = previous == null ||
            abs(HeadingMath.shortestDeltaDegrees(previous.degreesFromNorth, smoothed)) >=
            HEADING_UPDATE_THRESHOLD_DEGREES ||
            current.accuracy != raw.accuracy ||
            current.isTrueNorth != isTrueNorth

        if (!changed) return

        _heading.value = HeadingUiState(
            availability = HeadingAvailability.AVAILABLE,
            heading = raw.copy(
                degreesFromNorth = smoothed,
                isTrueNorth = isTrueNorth,
                accuracy = raw.accuracy,
            ),
            accuracy = raw.accuracy,
            isTrueNorth = isTrueNorth,
            message = if (HeadingMath.isReliable(raw.accuracy)) null else HeadingUiState.LOW_ACCURACY_MESSAGE,
        )

        alignCameraToHeading(smoothed)
    }

    private fun declinationDegreesOrNull(): Float? {
        val provider = declinationProvider ?: return null
        val fix = _location.value.activeFix ?: return null
        return runCatching { provider.declinationDegrees(fix.point, System.currentTimeMillis()) }
            .getOrNull()
            ?.takeIf { it.isFinite() }
    }

    private fun alignCameraToHeading(degrees: Float) {
        if (!CameraHeadingPolicy.shouldApply(
                mode = _follow.value.mode,
                currentBearing = _camera.value.bearing,
                headingDegrees = degrees,
                minDeltaDegrees = CAMERA_HEADING_MIN_DELTA_DEGREES,
            )
        ) {
            return
        }

        // Cap the camera animation rate independently of the sensor rate.
        val now = System.currentTimeMillis()
        if (now - lastHeadingCameraUpdateAt < HEADING_CAMERA_INTERVAL_MILLIS) return
        lastHeadingCameraUpdateAt = now

        _camera.value = _camera.value.withBearing(degrees.toDouble())
    }

    companion object {
        /** Street-level zoom used when the camera moves to the user's own position. */
        const val FOLLOW_ZOOM: Double = 15.0

        /** Publish at most once per degree; smaller changes are invisible but cause recomposition. */
        private const val HEADING_UPDATE_THRESHOLD_DEGREES: Float = 1.0f

        /** Do not animate the map for sub-degree compass noise. */
        private const val CAMERA_HEADING_MIN_DELTA_DEGREES: Float = 1.0f

        /** At most ~8 bearing animations per second, whatever the sensor rate. */
        private const val HEADING_CAMERA_INTERVAL_MILLIS: Long = 120L

        /**
         * Manual wiring: the providers are injected here, so the ViewModel never touches a
         * `Context` and stays unit-testable with fakes.
         */
        fun factory(
            locationProvider: LocationProvider,
            satelliteApiKey: String? = null,
            headingProvider: HeadingProvider? = null,
            declinationProvider: MagneticDeclinationProvider? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ExploreViewModel(
                    locationProvider = locationProvider,
                    satelliteApiKey = satelliteApiKey,
                    headingProvider = headingProvider,
                    declinationProvider = declinationProvider,
                )
            }
        }
    }
}
