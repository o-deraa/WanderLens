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
import com.deradoesstuff.wanderlens.domain.model.FallbackRegion
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Heading
import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.Route
import com.deradoesstuff.wanderlens.domain.model.RouteWaypoint
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import com.deradoesstuff.wanderlens.domain.model.userFacingMessage
import com.deradoesstuff.wanderlens.domain.repository.PlaceRepository
import com.deradoesstuff.wanderlens.domain.repository.RoutingRepository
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
    /** Routing repository for point-to-point and multi-waypoint routes. */
    private val routingRepository: RoutingRepository? = null,
    /**
     * Opening viewport when the user picked a city during onboarding. Null keeps the disclosed
     * default region. This is a viewport, never a location fix: no marker is drawn for it.
     */
    initialCamera: MapCameraState? = null,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _searchState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _selectedPlace = MutableStateFlow<Place?>(null)
    val selectedPlace: StateFlow<Place?> = _selectedPlace.asStateFlow()

    private val _route = MutableStateFlow<Route?>(null)
    val route: StateFlow<Route?> = _route.asStateFlow()

    private val _travelMode = MutableStateFlow(TravelMode.DRIVE)
    val travelMode: StateFlow<TravelMode> = _travelMode.asStateFlow()

    private val _waypoints = MutableStateFlow<List<RouteWaypoint>>(emptyList())
    val waypoints: StateFlow<List<RouteWaypoint>> = _waypoints.asStateFlow()

    private val _routeState = MutableStateFlow<UiState<Route>>(UiState.Success(Route(emptyList(), 0.0, 0.0, emptyList(), emptyList(), TravelMode.DRIVE)))
    val routeState: StateFlow<UiState<Route>> = _routeState.asStateFlow()

    private val _nearbyPlaces = MutableStateFlow<List<Place>>(emptyList())
    val nearbyPlaces: StateFlow<List<Place>> = _nearbyPlaces.asStateFlow()

    private val _selectedCategory = MutableStateFlow<PlaceCategory?>(null)
    val selectedCategory: StateFlow<PlaceCategory?> = _selectedCategory.asStateFlow()

    private val _nearbyRadiusMeters = MutableStateFlow(2000.0)
    val nearbyRadiusMeters: StateFlow<Double> = _nearbyRadiusMeters.asStateFlow()

    private val _nearbyState = MutableStateFlow<UiState<List<Place>>>(UiState.Success(emptyList()))
    val nearbyState: StateFlow<UiState<List<Place>>> = _nearbyState.asStateFlow()

    private val _uiMode = MutableStateFlow(ExploreUiMode.EXPLORE)
    val uiMode: StateFlow<ExploreUiMode> = _uiMode.asStateFlow()

    private val _searchTarget = MutableStateFlow(SearchTarget.GENERAL)
    val searchTarget: StateFlow<SearchTarget> = _searchTarget.asStateFlow()

    fun setSearchTarget(target: SearchTarget) {
        _searchTarget.value = target
        _uiMode.value = ExploreUiMode.SEARCH
    }

    fun handleSearchResultSelection(place: Place) {
        programmaticQueryChange = true
        searchJob?.cancel()
        _searchState.value = SearchUiState.Idle
        _query.value = ""

        when (_searchTarget.value) {
            SearchTarget.GENERAL -> {
                selectPlace(place)
            }
            SearchTarget.ORIGIN -> {
                setOrigin(place.point, place.name)
                _uiMode.value = ExploreUiMode.ROUTE_PLANNING
            }
            SearchTarget.DESTINATION -> {
                setDestination(place.point, place.name)
                _uiMode.value = ExploreUiMode.ROUTE_PLANNING
            }
            SearchTarget.STOP -> {
                addWaypoint(RouteWaypoint(place.point, place.name))
                _uiMode.value = ExploreUiMode.ROUTE_PLANNING
            }
        }
        _searchTarget.value = SearchTarget.GENERAL
    }

    fun useMyLocationAsOrigin() {
        val fix = _location.value.activeFix
        if (fix != null) {
            setOrigin(fix.point, "Your Location")
            _uiMode.value = ExploreUiMode.ROUTE_PLANNING
        }
    }

    fun openRoutePlanning() {
        _uiMode.value = ExploreUiMode.ROUTE_PLANNING
        if (_waypoints.value.size < 2) {
            val originPoint = _location.value.activeFix?.point ?: FallbackRegion.SURABAYA
            val originLabel = if (_location.value.activeFix != null) "Your Location" else "Surabaya (Default)"
            val destPoint = _selectedPoint.value ?: FallbackRegion.SURABAYA
            val destLabel = _selectedPlace.value?.name ?: "Destination"
            _waypoints.value = listOf(
                RouteWaypoint(originPoint, originLabel),
                RouteWaypoint(destPoint, destLabel),
            )
        }
    }

    fun editRoute() {
        _uiMode.value = ExploreUiMode.ROUTE_PLANNING
    }

    fun closeMode() {
        _uiMode.value = ExploreUiMode.EXPLORE
        _selectedPlace.value = null
        _selectedPoint.value = null
    }

    fun swapOriginAndDestination() {
        val current = _waypoints.value.toMutableList()
        if (current.size >= 2) {
            val first = current[0]
            current[0] = current[current.size - 1]
            current[current.size - 1] = first
            _waypoints.value = current
            _route.value = null
        }
    }

    /** Viewport shown by the map. Starts at the fallback region, never at a "user" position. */
    private val homeCamera: MapCameraState = initialCamera ?: MapCameraState.DEFAULT

    private val _camera = MutableStateFlow(homeCamera)
    val camera: StateFlow<MapCameraState> = _camera.asStateFlow()

    /** Coordinate dropped by the user, if any. Independent from the camera and from location. */
    private val _selectedPoint = MutableStateFlow<GeoPoint?>(null)
    val selectedPoint: StateFlow<GeoPoint?> = _selectedPoint.asStateFlow()

    /** Route of a generated itinerary, drawn over the normal map. Null means none. */
    private val _itineraryOverlay = MutableStateFlow<ItineraryOverlay?>(null)
    val itineraryOverlay: StateFlow<ItineraryOverlay?> = _itineraryOverlay.asStateFlow()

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
    private var routingJob: Job? = null
    private var nearbyJob: Job? = null
    private var screenActive = false
    private var programmaticQueryChange = false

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
        programmaticQueryChange = false
        _query.value = value
        if (value.isBlank()) {
            _searchState.value = SearchUiState.Idle
        }
    }

    fun clearQuery() {
        programmaticQueryChange = true
        searchJob?.cancel()
        _query.value = ""
        _searchState.value = SearchUiState.Idle
    }

    private fun observeSearchQuery() {
        viewModelScope.launch {
            _query
                .debounce(SEARCH_DEBOUNCE_MILLIS)
                .distinctUntilChanged()
                .collect { q ->
                    if (programmaticQueryChange) return@collect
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
        programmaticQueryChange = true
        searchJob?.cancel()
        _searchState.value = SearchUiState.Idle
        _query.value = ""
        _selectedPlace.value = place
        _selectedPoint.value = place.point
        _camera.value = _camera.value.centeredOn(place.point, FOLLOW_ZOOM)
        _uiMode.value = ExploreUiMode.PLACE_DETAILS
        val originPoint = _location.value.activeFix?.point ?: FallbackRegion.SURABAYA
        val originLabel = if (_location.value.activeFix != null) "Your Location" else "Surabaya (Default)"
        _waypoints.value = listOf(
            RouteWaypoint(originPoint, originLabel),
            RouteWaypoint(place.point, place.name),
        )
        _route.value = null
    }

    fun selectCategory(category: PlaceCategory) {
        if (_selectedCategory.value == category) {
            _selectedCategory.value = null
            _nearbyPlaces.value = emptyList()
            _nearbyState.value = UiState.Success(emptyList())
            _uiMode.value = ExploreUiMode.EXPLORE
        } else {
            _selectedCategory.value = category
            _uiMode.value = ExploreUiMode.NEARBY_DISCOVERY
            searchNearby(category = category, radiusMeters = _nearbyRadiusMeters.value)
        }
    }

    fun setNearbyRadius(radiusMeters: Double) {
        _nearbyRadiusMeters.value = radiusMeters
        _selectedCategory.value?.let { category ->
            searchNearby(category = category, radiusMeters = radiusMeters)
        }
    }

    fun searchNearby(
        category: PlaceCategory? = _selectedCategory.value,
        radiusMeters: Double = _nearbyRadiusMeters.value,
    ) {
        val repo = placeRepository ?: return
        val cat = category ?: PlaceCategory.TOURISM
        val center = _camera.value.target

        nearbyJob?.cancel()
        _nearbyState.value = UiState.Loading

        nearbyJob = viewModelScope.launch {
            val categoriesParam = listOf(cat.geoapifyCategory)
            when (val result = repo.searchNearby(categories = categoriesParam, center = center, radiusMeters = radiusMeters)) {
                is GeocodingResult.Success -> {
                    _nearbyPlaces.value = result.data
                    _nearbyState.value = UiState.Success(result.data)
                }
                is GeocodingResult.Error -> {
                    _nearbyState.value = UiState.Error(result.error.userFacingMessage())
                }
            }
        }
    }

    fun clearNearbyPlaces() {
        _selectedCategory.value = null
        _nearbyPlaces.value = emptyList()
        _nearbyState.value = UiState.Success(emptyList())
    }

    fun setOrigin(point: GeoPoint, label: String = "Origin") {
        val current = _waypoints.value.toMutableList()
        val originWp = RouteWaypoint(point, label)
        if (current.isEmpty()) {
            _waypoints.value = listOf(originWp)
        } else {
            current[0] = originWp
            _waypoints.value = current
        }
        _route.value = null
    }

    fun setDestination(point: GeoPoint, label: String = "Destination") {
        val current = _waypoints.value.toMutableList()
        val destWp = RouteWaypoint(point, label)
        if (current.isEmpty()) {
            val originPoint = _location.value.activeFix?.point ?: FallbackRegion.SURABAYA
            _waypoints.value = listOf(RouteWaypoint(originPoint, "Your Location"), destWp)
        } else if (current.size == 1) {
            _waypoints.value = listOf(current[0], destWp)
        } else {
            current[current.size - 1] = destWp
            _waypoints.value = current
        }
        _route.value = null
    }

    fun setTravelMode(mode: TravelMode) {
        _travelMode.value = mode
        _route.value = null
    }

    fun addWaypoint(waypoint: RouteWaypoint) {
        val current = _waypoints.value
        if (current.size >= 10) return
        _waypoints.value = current + waypoint
        _route.value = null
    }

    fun removeWaypoint(index: Int) {
        val current = _waypoints.value
        if (index in current.indices) {
            _waypoints.value = current.toMutableList().apply { removeAt(index) }
            _route.value = null
        }
    }

    fun moveWaypointUp(index: Int) {
        val current = _waypoints.value.toMutableList()
        if (index > 0 && index < current.size) {
            val item = current.removeAt(index)
            current.add(index - 1, item)
            _waypoints.value = current
            _route.value = null
        }
    }

    fun moveWaypointDown(index: Int) {
        val current = _waypoints.value.toMutableList()
        if (index >= 0 && index < current.size - 1) {
            val item = current.removeAt(index)
            current.add(index + 1, item)
            _waypoints.value = current
            _route.value = null
        }
    }

    fun addStop() {
        val current = _waypoints.value
        if (current.size >= 10) return
        val point = _selectedPoint.value ?: _camera.value.target
        val stopWaypoint = RouteWaypoint(point, "Stop ${current.size}")
        if (current.size < 2) {
            val originPoint = _location.value.activeFix?.point ?: FallbackRegion.SURABAYA
            val destPoint = _selectedPlace.value?.point ?: point
            _waypoints.value = listOf(
                RouteWaypoint(originPoint, "Your Location"),
                stopWaypoint,
                RouteWaypoint(destPoint, _selectedPlace.value?.name ?: "Destination"),
            )
        } else {
            val mutable = current.toMutableList()
            val dest = mutable.removeAt(mutable.size - 1)
            mutable.add(stopWaypoint)
            mutable.add(dest)
            _waypoints.value = mutable
        }
        _route.value = null
    }

    fun clearRoute() {
        _route.value = null
        _waypoints.value = emptyList()
        _routeState.value = UiState.Idle
    }

    fun calculateRoute() {
        val repo = routingRepository
        if (repo == null) {
            _routeState.value = UiState.Error("Routing requires a Geoapify API key.")
            return
        }

        val currentWaypoints = _waypoints.value
        if (currentWaypoints.size < 2) {
            val originPoint = _location.value.activeFix?.point ?: FallbackRegion.SURABAYA
            val destPoint = _selectedPoint.value ?: return
            val originWaypoint = RouteWaypoint(originPoint, "Your Location")
            val destWaypoint = RouteWaypoint(destPoint, _selectedPlace.value?.name ?: "Destination")
            _waypoints.value = listOf(originWaypoint, destWaypoint)
        }

        val waypointsToRoute = _waypoints.value
        if (waypointsToRoute.size < 2) {
            _routeState.value = UiState.Error("Select a destination to calculate route.")
            return
        }

        routingJob?.cancel()
        _routeState.value = UiState.Loading

        routingJob = viewModelScope.launch {
            when (val result = repo.calculateRoute(waypointsToRoute, _travelMode.value)) {
                is GeocodingResult.Success -> {
                    val r = result.data
                    _route.value = r
                    _routeState.value = UiState.Success(r)
                    _uiMode.value = ExploreUiMode.ROUTE_PREVIEW
                    if (r.geometry.isNotEmpty()) {
                        val minLat = r.geometry.minOf { it.latitude }
                        val maxLat = r.geometry.maxOf { it.latitude }
                        val minLon = r.geometry.minOf { it.longitude }
                        val maxLon = r.geometry.maxOf { it.longitude }
                        val center = GeoPoint((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0)
                        _camera.value = _camera.value.centeredOn(center, zoom = 13.0)
                    }
                }

                is GeocodingResult.Error -> {
                    _routeState.value = UiState.Error(result.error.userFacingMessage())
                }
            }
        }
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

    /**
     * Focus a place that came from outside Explore (e.g. a Planner recommendation).
     *
     * Deliberately does **not** enter [ExploreUiMode.PLACE_DETAILS]: that path is the
     * deferred P3 crash when the place is the current location. The marker, map camera and
     * selection are set so the place is visible with its information in the normal sheet.
     */
    fun focusExternalPlace(place: Place) {
        programmaticQueryChange = true
        searchJob?.cancel()
        _searchState.value = SearchUiState.Idle
        _query.value = ""
        _selectedPlace.value = place
        _selectedPoint.value = place.point
        _camera.value = _camera.value.centeredOn(place.point, FOLLOW_ZOOM)
        _uiMode.value = ExploreUiMode.EXPLORE
    }

    /**
     * Show a generated itinerary on the map.
     *
     * Like [focusExternalPlace] this stays in [ExploreUiMode.EXPLORE]: the route is drawn over
     * the normal map rather than entering the P3 place-details path. Stops keep their provider
     * coordinates and the polyline keeps the provider's segments, so nothing here invents
     * geography.
     */
    fun showItinerary(overlay: ItineraryOverlay) {
        _itineraryOverlay.value = overlay.takeUnless { it.isEmpty }
        // A new route is not started: nothing is marked as the current stop until the user says so.
        _currentStopId.value = null
        _uiMode.value = ExploreUiMode.EXPLORE
        fitItinerary()
    }

    /**
     * Re-frame the itinerary without changing it, for the "Fit route" action.
     *
     * The camera is a data class, so pushing the same value twice emits nothing and the map would
     * never animate — that made "Fit route" look dead whenever the route was already framed. The
     * request counter is what forces the map host to act on every tap.
     */
    fun fitItinerary() {
        val overlay = _itineraryOverlay.value
        if (overlay == null) return
        // The route card and search row cover roughly the top third of the map. Fitting to the
        // geometric centre would draw the route under the card, which is what looked "off".
        val fitted = MapCameraState.fitting(
            points = overlay.allPoints,
            base = _camera.value,
            topInsetFraction = 0.22,
        )
        if (fitted == null) return
        _follow.value = _follow.value.onCameraResetToFallback()
        _camera.value = fitted
        _fitRequests.value += 1
    }

    // Increments on every explicit fit request, so an unchanged camera still re-frames the map.
    private val _fitRequests = MutableStateFlow(0)
    val fitRequests: StateFlow<Int> = _fitRequests.asStateFlow()

    /**
     * The stop the route panel is describing. Null means the route has not been started.
     *
     * Set only by an explicit user action — Start or a stop chip. Never derived from GPS, so the
     * app can never claim a stop was reached.
     */
    private val _currentStopId = MutableStateFlow<String?>(null)
    val currentStopId: StateFlow<String?> = _currentStopId.asStateFlow()

    fun startRoute() {
        _currentStopId.value = _itineraryOverlay.value?.stops?.minByOrNull { it.order }?.placeId
        // Guidance happens in this app, so the camera follows the user for the whole route.
        // Follow mode does nothing without a fix; it simply stays off until location arrives.
        val outcome = _follow.value.onLocateMe(
            _location.value.activeFix,
            System.currentTimeMillis(),
        )
        _follow.value = outcome.state
        outcome.recenterOn?.let { point -> _camera.value = _camera.value.centeredOn(point, FOLLOW_ZOOM) }
    }

    fun selectRouteStop(placeId: String) {
        _currentStopId.value = placeId
        // Centre on the chosen stop without entering PLACE_DETAILS.
        _itineraryOverlay.value?.stops
            ?.firstOrNull { it.placeId == placeId }
            ?.let { stop -> _camera.value = _camera.value.centeredOn(stop.point, FOLLOW_ZOOM) }
    }

    fun clearItinerary() {
        _itineraryOverlay.value = null
        _currentStopId.value = null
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
        _camera.value = homeCamera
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
            routingRepository: RoutingRepository? = null,
            initialCamera: MapCameraState? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ExploreViewModel(
                    locationProvider = locationProvider,
                    satelliteApiKey = satelliteApiKey,
                    headingProvider = headingProvider,
                    declinationProvider = declinationProvider,
                    placeRepository = placeRepository,
                    routingRepository = routingRepository,
                    initialCamera = initialCamera,
                )
            }
        }
    }
}
