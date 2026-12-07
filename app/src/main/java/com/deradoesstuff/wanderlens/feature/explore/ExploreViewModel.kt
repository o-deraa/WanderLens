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
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Heading
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import com.deradoesstuff.wanderlens.domain.model.userFacingMessage
import com.deradoesstuff.wanderlens.domain.repository.PlaceRepository
import kotlin.math.abs
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns the Explore screen state.
 *
 * Deliberately free of `MapView`, `LatLng`, `Location`, `Sensor` and any other SDK type: the map
 * is a rendering detail of `WanderLensMap`, the position is a detail of [LocationProvider],
 * orientation is a detail of [HeadingProvider], and geospatial search is a detail of [PlaceRepository].
 */
@OptIn(FlowPreview::class)
class ExploreViewModel(
    private val locationProvider: LocationProvider,
    /** MapTiler key from the build config; `null`/blank leaves only the Default layer usable. */
    private val satelliteApiKey: String? = null,
    /** Device orientation source; `null` leaves the compass unavailable, which is a valid state. */
    private val headingProvider: HeadingProvider? = null,
    /** Magnetic declination source; without it the compass honestly reports magnetic north. */
    private val declinationProvider: MagneticDeclinationProvider? = null,
    /** Geospatial repository for geocoding and place search; `null` leaves search in draft mode. */
    private val placeRepository: PlaceRepository? = null,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _searchState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _selectedPlace = MutableStateFlow<Place?>(null)
    val selectedPlace: StateFlow<Place?> = _selectedPlace.asStateFlow()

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
    private var searchJob: Job? = null
    private var reverseGeocodeJob: Job? = null
    private var screenActive = false

    private val headingSmoother = CircularHeadingSmoother()
    private var lastHeadingCameraUpdateAt = 0L

    init {
        observeSearchQuery()
    }

    // --- Screen lifecycle -------------------------------------------------------------------

    fun onScreenStarted() {
        screenActive = true
        startTrackingIfPossible()
        startHeadingIfPossible()
    }

    fun onScreenStopped() {
        screenActive = false
        stopTracking()
        stopHeading()
    }

    fun refreshLocation() {
        startTrackingIfPossible(forceRestart = true)
    }

    fun onPermissionChanged(state: LocationPermissionState) {
        _location.update { it.copy(permission = state) }
        startTrackingIfPossible()
    }

    // --- Search & Places --------------------------------------------------------------------

    fun updateQuery(value: String) {
        _query.value = value
        if (value.isBlank()) {
            _searchState.value = SearchUiState.Idle
        }
    }

    fun clearQuery() {
        _query.value = ""
        _searchState.value = SearchUiState.Idle
    }

    private fun observeSearchQuery() {
        viewModelScope.launch {
            _query
                .debounce(SEARCH_DEBOUNCE_MILLIS)
                .distinctUntilChanged()
                .collect { q ->
                    val trimmed = q.trim()
                    if (trimmed.length < MIN_SEARCH_LENGTH) {
                        _searchState.value = SearchUiState.Idle
                        return@collect
                    }
                    executeSearch(trimmed)
                }
        }
    }

    private fun executeSearch(trimmedQuery: String) {
        val repo = placeRepository
        if (repo == null) {
            _searchState.value = SearchUiState.Error("Place search requires a Geoapify API key.")
            return
        }

        searchJob?.cancel()
        _searchState.value = SearchUiState.Loading

        searchJob = viewModelScope.launch {
            val bias = _location.value.activeFix?.point ?: _camera.value.target
            when (val result = repo.searchPlaces(query = trimmedQuery, biasPoint = bias)) {
                is GeocodingResult.Success -> {
                    val places = result.data
                    _searchState.value = if (places.isEmpty()) {
                        SearchUiState.Empty
                    } else {
                        SearchUiState.Success(places)
                    }
                }

                is GeocodingResult.Error -> {
                    _searchState.value = SearchUiState.Error(result.error.userFacingMessage())
                }
            }
        }
    }

    fun selectPlace(place: Place) {
        _selectedPlace.value = place
        _selectedPoint.value = place.point
        _camera.value = _camera.value.centeredOn(place.point, FOLLOW_ZOOM)
        _searchState.value = SearchUiState.Idle
        _query.value = place.name
    }

    // --- Map --------------------------------------------------------------------------------

    fun onMapCameraIdle(camera: MapCameraState) {
        _camera.value = if (_follow.value.mode == CameraMode.FOLLOW_HEADING) {
            _camera.value.copy(target = camera.target, zoom = camera.zoom, tilt = camera.tilt)
        } else {
            camera
        }
    }

    fun onMapTap(point: GeoPoint) {
        _selectedPoint.value = point
        _selectedPlace.value = null
        reverseGeocodeTap(point)
    }

    fun clearSelectedPoint() {
        _selectedPoint.value = null
        _selectedPlace.value = null
    }

    private fun reverseGeocodeTap(point: GeoPoint) {
        val repo = placeRepository ?: return
        reverseGeocodeJob?.cancel()
        reverseGeocodeJob = viewModelScope.launch {
            when (val result = repo.reverseGeocode(point)) {
                is GeocodingResult.Success -> _selectedPlace.value = result.data
                is GeocodingResult.Error -> Unit
            }
        }
    }

    fun zoomBy(delta: Double) {
        _camera.value = _camera.value.zoomedBy(delta)
    }

    fun resetNorth() {
        if (_follow.value.mode == CameraMode.FOLLOW_HEADING) {
            _follow.value = _follow.value.onHeadingFollowDisabled()
        }
        _camera.value = _camera.value.facingNorth()
    }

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

    fun selectMapStyle(style: MapStyle) {
        val next = _mapLayer.value.select(style)
        if (next.selected == _mapLayer.value.selected) return
        _mapLayer.value = next
        _styleUrl.value = next.selected.urlOrDefault(satelliteApiKey)
    }

    // --- Location & follow mode -------------------------------------------------------------

    fun onMapUserInteraction() {
        _follow.value = _follow.value.onUserMapInteraction()
    }

    fun locateMe() {
        val outcome = _follow.value.onLocateMe(_location.value.activeFix, System.currentTimeMillis())
        _follow.value = outcome.state
        outcome.recenterOn?.let { point -> _camera.value = _camera.value.centeredOn(point, FOLLOW_ZOOM) }
    }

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

    private fun onHeading(raw: Heading) {
        val declination = declinationDegreesOrNull()
        val isTrueNorth = declination != null
        val target = HeadingMath.normalizeDegrees(raw.degreesFromNorth + (declination ?: 0f))
        val smoothed = headingSmoother.update(target)

        val current = _heading.value
        val previous = current.heading
        val changed = (previous == null) ||
            (abs(HeadingMath.shortestDeltaDegrees(previous.degreesFromNorth, smoothed)) >= HEADING_UPDATE_THRESHOLD_DEGREES) ||
            (current.accuracy != raw.accuracy) ||
            (current.isTrueNorth != isTrueNorth)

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

        val now = System.currentTimeMillis()
        if (now - lastHeadingCameraUpdateAt < HEADING_CAMERA_INTERVAL_MILLIS) return
        lastHeadingCameraUpdateAt = now

        _camera.value = _camera.value.withBearing(degrees.toDouble())
    }

    companion object {
        const val FOLLOW_ZOOM: Double = 15.0
        const val SEARCH_DEBOUNCE_MILLIS: Long = 350L
        const val MIN_SEARCH_LENGTH: Int = 3

        private const val HEADING_UPDATE_THRESHOLD_DEGREES: Float = 1.0f
        private const val CAMERA_HEADING_MIN_DELTA_DEGREES: Float = 1.0f
        private const val HEADING_CAMERA_INTERVAL_MILLIS: Long = 120L

        fun factory(
            locationProvider: LocationProvider,
            satelliteApiKey: String? = null,
            headingProvider: HeadingProvider? = null,
            declinationProvider: MagneticDeclinationProvider? = null,
            placeRepository: PlaceRepository? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ExploreViewModel(
                    locationProvider = locationProvider,
                    satelliteApiKey = satelliteApiKey,
                    headingProvider = headingProvider,
                    declinationProvider = declinationProvider,
                    placeRepository = placeRepository,
                )
            }
        }
    }
}
