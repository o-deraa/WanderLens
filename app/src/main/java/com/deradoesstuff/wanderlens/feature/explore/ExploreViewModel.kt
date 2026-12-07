package com.deradoesstuff.wanderlens.feature.explore

import androidx.lifecycle.ViewModel
import com.deradoesstuff.wanderlens.core.common.UiState
import com.deradoesstuff.wanderlens.core.map.MapCameraState
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns the Explore screen state.
 *
 * Deliberately free of `MapView`, `LatLng` and any other SDK type: the map is a rendering
 * detail of `WanderLensMap`, so this ViewModel survives configuration changes without
 * holding on to a destroyed view.
 */
class ExploreViewModel : ViewModel() {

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
        _camera.value = MapCameraState.DEFAULT
    }

    fun onMapLoadStateChange(state: UiState<Unit>) {
        _mapLoadState.value = state
    }

    fun retryMapLoad() {
        _mapLoadState.value = UiState.Loading
        _retryToken.value += 1
    }
}
