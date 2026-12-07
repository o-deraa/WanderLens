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
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns the Explore screen state.
 *
 * Deliberately free of `MapView`, `LatLng`, `Location` and any other SDK type: the map is a
 * rendering detail of `WanderLensMap` and the position is a detail of [LocationProvider], so this
 * ViewModel survives configuration changes without holding on to a destroyed view or a callback.
 *
 * Four things are tracked separately and never substituted for one another:
 * the map camera, the selected coordinate, the real device fix, and the Surabaya fallback region.
 */
class ExploreViewModel(
    private val locationProvider: LocationProvider,
    /** MapTiler key from the build config; `null`/blank leaves only the Default layer usable. */
    private val satelliteApiKey: String? = null,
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

    /** Which base layer is active and which ones are selectable. */
    private val _mapLayer = MutableStateFlow(MapLayerState.forApiKey(satelliteApiKey))
    val mapLayer: StateFlow<MapLayerState> = _mapLayer.asStateFlow()

    /** Style URL the map host should apply. Derived from [mapLayer] so the two never disagree. */
    private val _styleUrl = MutableStateFlow(MapStyle.DEFAULT.urlOrDefault(satelliteApiKey))
    val styleUrl: StateFlow<String> = _styleUrl.asStateFlow()

    private var trackingJob: Job? = null
    private var screenActive = false

    // --- Screen lifecycle -------------------------------------------------------------------

    /** Called when the Explore destination enters composition; tracking only runs while it is active. */
    fun onScreenStarted() {
        screenActive = true
        startTrackingIfPossible()
    }

    /** Called when the Explore destination leaves composition. No background updates. */
    fun onScreenStopped() {
        screenActive = false
        stopTracking()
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
        _camera.value = camera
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

    fun resetNorth() {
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
     * camera, selection pin, user dot and follow mode are preserved because they live in this
     * ViewModel rather than in the style. Selecting a layer that needs a key that was not
     * configured is a no-op, so the Default map always stays usable.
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

    /** Explicit "Locate Me": re-enables follow and recentres once. No-op without a usable fix. */
    fun locateMe() {
        val outcome = _follow.value.onLocateMe(_location.value.activeFix, System.currentTimeMillis())
        _follow.value = outcome.state
        outcome.recenterOn?.let { point -> _camera.value = _camera.value.centeredOn(point, FOLLOW_ZOOM) }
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

    companion object {
        /** Street-level zoom used when the camera moves to the user's own position. */
        const val FOLLOW_ZOOM: Double = 15.0

        /**
         * Manual wiring: the provider is injected here, so the ViewModel never touches a
         * `Context` and stays unit-testable with a fake provider.
         */
        fun factory(
            locationProvider: LocationProvider,
            satelliteApiKey: String? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ExploreViewModel(locationProvider, satelliteApiKey) }
        }
    }
}
