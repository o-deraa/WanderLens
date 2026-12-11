package com.deradoesstuff.wanderlens.feature.explore

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import com.deradoesstuff.wanderlens.core.designsystem.TactileMotion
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import com.deradoesstuff.wanderlens.core.designsystem.rememberTactileFeedback
import com.deradoesstuff.wanderlens.core.designsystem.tactilePress
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deradoesstuff.wanderlens.BuildConfig
import com.deradoesstuff.wanderlens.core.common.UiState
import com.deradoesstuff.wanderlens.core.map.MapLayerState
import com.deradoesstuff.wanderlens.core.map.MapStyle
import com.deradoesstuff.wanderlens.core.map.WanderLensMap
import com.deradoesstuff.wanderlens.core.permissions.LocationPermissionState
import com.deradoesstuff.wanderlens.data.location.FusedLocationProviderImpl
import com.deradoesstuff.wanderlens.data.sensor.GeomagneticDeclinationProvider
import com.deradoesstuff.wanderlens.data.sensor.RotationVectorHeadingProvider
import com.deradoesstuff.wanderlens.core.navigation.ExploreRequest
import com.deradoesstuff.wanderlens.core.navigation.ItineraryMapRequest
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay
import com.deradoesstuff.wanderlens.data.image.PlaceImages
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.PlaceImage
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Collapsed height of the information sheet, i.e. how much map it may cover at rest. */
private val SheetPeekHeight = 104.dp
private val SheetPeekHeightCompact = 88.dp

/** The sheet never grows past this share of the available height, so the map stays usable. */
private const val SheetMaxHeightFraction = 0.55f

/** Below this height (landscape phones) the optional zoom control is dropped. */
private val CompactHeightThreshold = 480.dp

/**
 * Explore is map-first: the MapLibre surface fills the destination, the search bar and the small
 * control clusters float on top of it, and everything else lives in a collapsible bottom sheet.
 *
 * No overlay is anchored to a fixed offset that another overlay can grow into: the sheet reports
 * its measured height, and the Locate Me button and the attribution chip are positioned from that
 * value, so they stay visible whether the sheet is collapsed or expanded.
 *
 * Location is optional by design: with the permission denied the map stays fully explorable, only
 * the blue dot, the accuracy circle and Locate Me are unavailable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    onPlanner: () -> Unit,
    /** Open the Tour Guide for a place, or with no destination from the empty state. */
    onGuide: (com.deradoesstuff.wanderlens.domain.model.Place?) -> Unit,
    onProfile: () -> Unit,
    /** Save the selected place into the local collection (P9.1). */
    onSavePlace: (Place) -> Unit = {},
    /** Place ids already saved, so the Save button reflects the real state. */
    savedPlaceIds: Set<String> = emptySet(),
    focusRequest: ExploreRequest? = null,
    onFocusConsumed: () -> Unit = {},
    /** One-shot request to show a generated itinerary's route. */
    itineraryRequest: ItineraryMapRequest? = null,
    onItineraryConsumed: () -> Unit = {},
    /** Returns to the Trip surface, so a route view is never a dead end. */
    onReturnToTrip: () -> Unit = {},
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val headingProvider = remember(context) {
        RotationVectorHeadingProvider(context.applicationContext)
    }
    val declinationProvider = remember { GeomagneticDeclinationProvider() }
    // The city picked during onboarding only decides where the map opens; it is never a fix and
    // is never shown as "you are here".
    val homeCity = remember { com.deradoesstuff.wanderlens.core.prefs.UserPrefs(context.applicationContext).homeCity }
    val initialCamera = remember(homeCity) {
        homeCity?.let {
            com.deradoesstuff.wanderlens.core.map.MapCameraState.of(
                target = GeoPoint(it.latitude, it.longitude),
                zoom = 12.0,
            )
        }
    }
    val factory = remember(context) {
        val placeRepo = com.deradoesstuff.wanderlens.data.api.GeoapifyClientFactory.createPlaceRepository(
            context = context.applicationContext,
            apiKey = BuildConfig.GEOAPIFY_API_KEY,
        )
        val routingRepo = com.deradoesstuff.wanderlens.data.api.GeoapifyClientFactory.createRoutingRepository(
            context = context.applicationContext,
            apiKey = BuildConfig.GEOAPIFY_API_KEY,
        )
        ExploreViewModel.factory(
            locationProvider = FusedLocationProviderImpl(context.applicationContext),
            satelliteApiKey = BuildConfig.MAPTILER_API_KEY,
            headingProvider = headingProvider,
            declinationProvider = declinationProvider,
            placeRepository = placeRepo,
            routingRepository = routingRepo,
            initialCamera = initialCamera,
        )
    }
    val vm: ExploreViewModel = viewModel(factory = factory)

    // Consume a one-shot "focus this place" request from Planner. Uses focusExternalPlace,
    // which never enters PLACE_DETAILS, so the deferred P3 current-location crash path is
    // not reached.
    LaunchedEffect(focusRequest?.id) {
        val request = focusRequest ?: return@LaunchedEffect
        val place = request.place
        vm.focusExternalPlace(
            Place(
                id = place.id,
                name = place.name,
                formattedAddress = place.formattedAddress,
                point = place.point,
                category = PlaceCategory.OTHER,
                city = place.city,
                district = place.district,
                country = place.country,
            ),
        )
        onFocusConsumed()
    }

    // Consume a one-shot "show this itinerary" request from the Trip surface. Same reasoning
    // as above: showItinerary stays in EXPLORE, so no P3 place-details path is entered.
    LaunchedEffect(itineraryRequest?.id) {
        val request = itineraryRequest ?: return@LaunchedEffect
        vm.showItinerary(request.itinerary)
        onItineraryConsumed()
    }

    val query by vm.query.collectAsStateWithLifecycle()
    val camera by vm.camera.collectAsStateWithLifecycle()
    val selectedPoint by vm.selectedPoint.collectAsStateWithLifecycle()
    val mapLoadState by vm.mapLoadState.collectAsStateWithLifecycle()
    val retryToken by vm.retryToken.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val follow by vm.follow.collectAsStateWithLifecycle()
    val mapLayer by vm.mapLayer.collectAsStateWithLifecycle()
    val styleUrl by vm.styleUrl.collectAsStateWithLifecycle()
    val heading by vm.heading.collectAsStateWithLifecycle()
    val searchState by vm.searchState.collectAsStateWithLifecycle()
    val selectedPlace by vm.selectedPlace.collectAsStateWithLifecycle()
    val selectedCategory by vm.selectedCategory.collectAsStateWithLifecycle()
    val nearbyPlaces by vm.nearbyPlaces.collectAsStateWithLifecycle()
    val nearbyRadiusMeters by vm.nearbyRadiusMeters.collectAsStateWithLifecycle()
    val route by vm.route.collectAsStateWithLifecycle()
    val travelMode by vm.travelMode.collectAsStateWithLifecycle()
    val waypoints by vm.waypoints.collectAsStateWithLifecycle()
    val routeState by vm.routeState.collectAsStateWithLifecycle()
    val uiMode by vm.uiMode.collectAsStateWithLifecycle()
    val itineraryOverlay by vm.itineraryOverlay.collectAsStateWithLifecycle()
    val fitToken by vm.fitRequests.collectAsStateWithLifecycle()
    val currentStopId by vm.currentStopId.collectAsStateWithLifecycle()

    // Destination photos are resolved lazily and shared by the markers, the nearby cards and the
    // place details. A place with no resolved image simply keeps its plain dot / placeholder.
    val images = remember { PlaceImages(context.applicationContext) }
    val placeImages = remember {
        androidx.compose.runtime.mutableStateMapOf<String, PlaceImage>()
    }
    // Landmarks first: a photo marker on a famous sight is worth more than one on a kiosk.
    val markerCandidates = remember(nearbyPlaces, selectedPlace) {
        (nearbyPlaces + listOfNotNull(selectedPlace))
            .distinctBy { it.id }
            .sortedBy { if (it.category == PlaceCategory.TOURISM) 0 else 1 }
            .take(30)
    }
    LaunchedEffect(markerCandidates.map { it.id }) {
        markerCandidates.forEach { place ->
            if (placeImages.containsKey(place.id)) return@forEach
            val image = images.imageFor(place.id, place.displayTitle, place.city) ?: return@forEach
            placeImages[place.id] = image
        }
    }
    val photoMarkers = remember(placeImages.toMap()) {
        placeImages.mapValues { (_, image) -> image.thumbnailUrl.ifBlank { image.url } }
    }

    var permission by remember { mutableStateOf<LocationPermissionState>(LocationPermissionState.Unknown) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        permission = LocationPermissionState.fromPermissions(
            fineGranted = results[LocationPermissionState.PERMISSION_FINE_LOCATION] == true,
            coarseGranted = results[LocationPermissionState.PERMISSION_COARSE_LOCATION] == true,
            rationaleRequired = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    it,
                    LocationPermissionState.PERMISSION_FINE_LOCATION,
                )
            } ?: false,
        )
    }

    val requestLocationPermission: () -> Unit = {
        permissionLauncher.launch(
            arrayOf(
                LocationPermissionState.PERMISSION_FINE_LOCATION,
                LocationPermissionState.PERMISSION_COARSE_LOCATION,
            ),
        )
    }

    // Initial read plus a re-read whenever the screen resumes (e.g. returning from settings).
    LaunchedEffect(Unit) {
        context.grantedLocationPermission()?.let { permission = it }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        context.grantedLocationPermission()?.let { permission = it }
        vm.refreshLocation()
    }

    LaunchedEffect(permission) { vm.onPermissionChanged(permission) }

    // Location and heading tracking run only while Explore is actually started/visible.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onScreenStarted() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onScreenStopped() }
    DisposableEffect(vm) {
        onDispose { vm.onScreenStopped() }
    }

    val sheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.PartiallyExpanded,
        skipHiddenState = true,
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val scope = rememberCoroutineScope()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < CompactHeightThreshold
        // Route mode owns the bottom of the screen: the peek bar would sit under the route panel
        // and steal its touches, so the sheet collapses to nothing while a route is shown.
        val routeMode = itineraryOverlay != null
        val peekHeight = if (routeMode) {
            0.dp
        } else {
            if (compact) SheetPeekHeightCompact else SheetPeekHeight
        }
        val sheetMaxHeight = maxHeight * SheetMaxHeightFraction

        // Measured, not guessed: the sheet reports its full height, which is exactly how far up
        // the floating bottom controls have to move when it is expanded.
        var sheetHeightPx by remember { mutableIntStateOf(0) }
        val sheetHeight = with(LocalDensity.current) { sheetHeightPx.toDp() }

        val sheetExpanded = sheetState.targetValue == SheetValue.Expanded
        val bottomInset by animateDpAsState(
            targetValue = if (sheetExpanded) sheetHeight else peekHeight,
            label = "sheetInset",
        )

        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetPeekHeight = peekHeight,
            // The sheet stays collapsed in route mode; swiping it up would cover the route panel.
            sheetSwipeEnabled = !routeMode,
            sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            sheetContainerColor = MaterialTheme.colorScheme.surface,
            sheetDragHandle = null,
            containerColor = Color.Transparent,
            sheetContent = {
                ExploreSheet(
                    expanded = sheetExpanded,
                    onToggle = {
                        scope.launch {
                            if (sheetExpanded) sheetState.partialExpand() else sheetState.expand()
                        }
                    },
                    uiMode = uiMode,
                    selectedPoint = selectedPoint,
                    selectedPlace = selectedPlace,
                    selectedCategory = selectedCategory,
                    nearbyPlaces = nearbyPlaces,
                    nearbyRadiusMeters = nearbyRadiusMeters,
                    route = route,
                    travelMode = travelMode,
                    waypoints = waypoints,
                    routeState = routeState,
                    canLocate = location.canLocate,
                    locationSummary = location.summaryText(),
                    headingSummary = heading.summaryText(),
                    onClearSelection = vm::clearSelectedPoint,
                    onSelectPlace = vm::handleSearchResultSelection,
                    onSetNearbyRadius = vm::setNearbyRadius,
                    onSetTravelMode = vm::setTravelMode,
                    onAddStop = vm::addStop,
                    onRemoveWaypoint = vm::removeWaypoint,
                    onMoveWaypointUp = vm::moveWaypointUp,
                    onMoveWaypointDown = vm::moveWaypointDown,
                    onCalculateRoute = vm::calculateRoute,
                    onClearRoute = vm::clearRoute,
                    onOpenRoutePlanning = vm::openRoutePlanning,
                    onEditRoute = vm::editRoute,
                    onCloseMode = vm::closeMode,
                    onSwapWaypoints = vm::swapOriginAndDestination,
                    onSearchOrigin = { vm.setSearchTarget(SearchTarget.ORIGIN) },
                    onUseMyLocationAsOrigin = vm::useMyLocationAsOrigin,
                    onPlanner = onPlanner,
                    onGuide = onGuide,
                    onResetRegion = vm::resetToFallbackRegion,
                    onSavePlace = onSavePlace,
                    savedPlaceIds = savedPlaceIds,
                    placeImages = placeImages.toMap(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = sheetMaxHeight)
                        .onSizeChanged { sheetHeightPx = it.height },
                )
            },
        ) { _ ->
            Box(Modifier.fillMaxSize()) {
                WanderLensMap(
                    camera = camera,
                    selectedPoint = selectedPoint,
                    userLocation = location.activeFix,
                    styleUrl = styleUrl,
                    heading = heading.heading,
                    route = route,
                    itinerary = itineraryOverlay,
                    nearbyPlaces = nearbyPlaces,
                    photoMarkers = photoMarkers,
                    fitToken = fitToken,
                    onCameraIdle = vm::onMapCameraIdle,
                    onMapTap = vm::onMapTap,
                    onUserMapInteraction = vm::onMapUserInteraction,
                    onLoadStateChange = vm::onMapLoadStateChange,
                    retryToken = retryToken,
                    modifier = Modifier.fillMaxSize(),
                )

                // Top cluster: search row first, then the controls, so nothing can overlap.
                // Horizontal padding is applied per non-scrolling row so the category chip strip
                // can scroll edge-to-edge without clipping 12 dp inside the screen edge.
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SearchBar(
                            query = query,
                            searchState = searchState,
                            onQueryChange = vm::updateQuery,
                            onClearQuery = vm::clearQuery,
                            onSelectPlace = vm::handleSearchResultSelection,
                            modifier = Modifier.weight(1f),
                        )
                        ProfileButton(onClick = onProfile, modifier = Modifier.padding(start = 8.dp))
                    }

                    CategoryChipsRow(
                        selectedCategory = selectedCategory,
                        onSelectCategory = vm::selectCategory,
                        modifier = Modifier.fillMaxWidth(),
                    )



                    location.banner()?.let { banner ->
                        LocationBannerCard(
                            banner = banner,
                            onAction = { action ->
                                when (action) {
                                    LocationBannerAction.REQUEST_PERMISSION -> requestLocationPermission()
                                    LocationBannerAction.OPEN_APP_SETTINGS -> context.openAppSettings()
                                    LocationBannerAction.OPEN_LOCATION_SETTINGS -> context.openLocationSettings()
                                    LocationBannerAction.NONE -> Unit
                                }
                            },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        MapControls(
                            layer = mapLayer,
                            heading = heading,
                            followMode = follow.mode,
                            mapBearing = camera.bearing,
                            onSelectStyle = vm::selectMapStyle,
                            onZoomIn = { vm.zoomBy(1.0) },
                            onZoomOut = { vm.zoomBy(-1.0) },
                            onResetNorth = vm::resetNorth,
                            onToggleHeadingFollow = vm::toggleHeadingFollow,
                            showZoom = !compact,
                        )
                    }
                }

                // Route mode: a real bottom panel over the map, not a card floating above it
                // with a hand-drawn preview. The map itself is the route view.
                itineraryOverlay?.let { overlay ->
                    RouteModePanel(
                        overlay = overlay,
                        currentStopId = currentStopId,
                        images = placeImages.toMap(),
                        attribution = mapLayer.attribution,
                        onAttributionClick = { context.openWebPage(mapLayer.copyrightUrl) },
                        onBack = onReturnToTrip,
                        onClear = vm::clearItinerary,
                        onStart = vm::startRoute,
                        onSelectStop = vm::selectRouteStop,
                        // Guidance stays in this app: the panel reports the live straight-line
                        // distance to the stop the user is heading to.
                        distanceToCurrentMeters = currentStopId
                            ?.let { id -> overlay.stops.firstOrNull { it.placeId == id } }
                            ?.let { stop -> location.activeFix?.point?.distanceMetersTo(stop.point) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = bottomInset),
                    )
                }

                // Bottom cluster: rides on top of the sheet, whatever its height.
                // Hidden in route mode: the route panel occupies the bottom of the screen, and
                // drawing these after it put the locate button and attribution chip on top of
                // the panel's own buttons.
                if (!routeMode) {
                    LocateMeButton(
                        isFollowing = follow.isFollowing,
                        enabled = location.canLocate,
                        onClick = vm::locateMe,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 12.dp, bottom = bottomInset + 12.dp),
                    )

                    AttributionChip(
                        text = mapLayer.attribution,
                        onClick = { context.openWebPage(mapLayer.copyrightUrl) },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 12.dp, bottom = bottomInset + 12.dp),
                    )
                }

                when (val state = mapLoadState) {
                    is UiState.Loading -> MapStatusOverlay(
                        modifier = Modifier.align(Alignment.Center),
                        title = "Loading map",
                        body = mapLayer.loadingMessage,
                        showProgress = true,
                    )

                    is UiState.Error -> MapStatusOverlay(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        title = "Map unavailable",
                        body = state.message,
                        actionLabel = "Retry",
                        onAction = vm::retryMapLoad,
                        // A failing satellite layer must never trap the user: Default stays one tap away.
                        secondaryActionLabel = if (mapLayer.selected == MapStyle.DEFAULT) null else "Use default map",
                        onSecondaryAction = { vm.selectMapStyle(MapStyle.DEFAULT) },
                    )

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun CategoryChipsRow(
    selectedCategory: com.deradoesstuff.wanderlens.domain.model.PlaceCategory?,
    onSelectCategory: (com.deradoesstuff.wanderlens.domain.model.PlaceCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.lazy.LazyRow(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(com.deradoesstuff.wanderlens.domain.model.PlaceCategory.entries.size) { index ->
            val category = com.deradoesstuff.wanderlens.domain.model.PlaceCategory.entries[index]
            WanderLensChip(
                selected = selectedCategory == category,
                onClick = { onSelectCategory(category) },
                label = category.label,
                elevated = true,
            )
        }
    }
}

/** Compact search field with autocomplete results overlay. */
@Composable
private fun SearchBar(
    query: String,
    searchState: SearchUiState,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSelectPlace: (com.deradoesstuff.wanderlens.domain.model.Place) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier.heightIn(min = 52.dp).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Where to in Surabaya?",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Search places" },
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = onClearQuery,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (searchState !is SearchUiState.Idle) {
            Surface(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
            ) {
                when (searchState) {
                    is SearchUiState.Loading -> {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Searching places...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    is SearchUiState.Empty -> {
                        Text(
                            text = "No places found matching '$query'.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }

                    is SearchUiState.Error -> {
                        Text(
                            text = searchState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp),
                        )
                    }

                    is SearchUiState.Success -> {
                        androidx.compose.foundation.lazy.LazyColumn {
                            items(
                                count = searchState.places.size,
                                key = { index -> searchState.places[index].id },
                            ) { index ->
                                val place = searchState.places[index]
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectPlace(place) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.LocationOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                        Text(
                                            text = place.displayTitle,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = place.displaySubtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = place.category.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (index < searchState.places.size - 1) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun ProfileButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberTactileFeedback()
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .size(48.dp)
            .tactilePress(interactionSource, pressedScale = 0.90f),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
    ) {
        IconButton(
            onClick = {
                haptics.tick()
                onClick()
            },
            interactionSource = interactionSource,
        ) {
            Icon(
                imageVector = Icons.Default.Person,
                contentDescription = "Profile",
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Upper-right cluster. Layers and Reset North are grouped; zoom is a single compact pill so the
 * column reads as two elements instead of four, and it is dropped entirely on short screens
 * (pinch-to-zoom remains available).
 */
@Composable
private fun MapControls(
    layer: MapLayerState,
    heading: HeadingUiState,
    followMode: CameraMode,
    mapBearing: Double,
    onSelectStyle: (MapStyle) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetNorth: () -> Unit,
    onToggleHeadingFollow: () -> Unit,
    showZoom: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MapLayerControl(layer = layer, onSelectStyle = onSelectStyle)
        CompassControl(
            bearing = mapBearing,
            headingFollowActive = followMode == CameraMode.FOLLOW_HEADING,
            onResetNorth = onResetNorth,
        )
        if (heading.hasHeading) {
            val followingHeading = followMode == CameraMode.FOLLOW_HEADING
            MapControlButton(
                label = if (followingHeading) "Stop following heading" else "Follow heading",
                onClick = onToggleHeadingFollow,
                active = followingHeading,
            ) {
                Icon(
                    imageVector = HeadingFollowIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        if (showZoom) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 2.dp,
            ) {
                Column {
                    ZoomButton(label = "Zoom in", symbol = "+", onClick = onZoomIn)
                    HorizontalDivider(Modifier.width(28.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ZoomButton(label = "Zoom out", symbol = "−", onClick = onZoomOut)
                }
            }
        }
    }
}

/**
 * Compass showing the map's orientation: the needle rotates by `-bearing`, so its north tip
 * always points at map-north on screen. Tapping resets north; in heading-follow that also stops
 * the automatic rotation, which is why the active state is visible.
 */
@Composable
private fun CompassControl(
    bearing: Double,
    headingFollowActive: Boolean,
    onResetNorth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val roundedBearing = bearing.roundToInt() % 360
    val northColor = MaterialTheme.colorScheme.primary
    val southColor = MaterialTheme.colorScheme.onSurfaceVariant
    val label = if (headingFollowActive) {
        "Compass, map facing $roundedBearing degrees, heading follow on. " +
            "Tap to reset north and stop heading follow."
    } else {
        "Compass, map facing $roundedBearing degrees. Tap to reset north."
    }
    MapControlButton(
        label = label,
        onClick = onResetNorth,
        active = headingFollowActive,
        modifier = modifier,
    ) {
        Canvas(Modifier.size(26.dp)) {
            rotate(degrees = -bearing.toFloat()) {
                val centerX = size.width / 2f
                val middleY = size.height / 2f
                val halfWidth = size.width * 0.16f

                val northNeedle = Path().apply {
                    moveTo(centerX, size.height * 0.06f)
                    lineTo(centerX + halfWidth, middleY)
                    lineTo(centerX - halfWidth, middleY)
                    close()
                }
                val southNeedle = Path().apply {
                    moveTo(centerX, size.height * 0.94f)
                    lineTo(centerX + halfWidth, middleY)
                    lineTo(centerX - halfWidth, middleY)
                    close()
                }
                drawPath(southNeedle, color = southColor.copy(alpha = 0.55f))
                drawPath(northNeedle, color = northColor)
            }
        }
    }
}

@Composable
private fun ZoomButton(label: String, symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Layers control: an icon button (no text label eating map width) opening a compact map-type
 * selector. A layer that needs a key that was not configured is shown but disabled.
 */
@Composable
private fun MapLayerControl(
    layer: MapLayerState,
    onSelectStyle: (MapStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(value = false) }
    Box(modifier) {
        MapControlButton(
            label = "Map layer: ${layer.selected.label}",
            onClick = { expanded = true },
        ) {
            Icon(
                imageVector = LayersIcon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MapStyle.entries.forEach { style ->
                DropdownMenuItem(
                    text = { Text(style.label) },
                    enabled = layer.isEnabled(style),
                    trailingIcon = if (style == layer.selected) {
                        { Text("✓", style = MaterialTheme.typography.labelLarge) }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelectStyle(style)
                    },
                )
            }
            if (!layer.satelliteConfigured) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Satellite needs a MapTiler key",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    enabled = false,
                    onClick = {},
                )
            }
        }
    }
}

@Composable
private fun LocateMeButton(
    isFollowing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberTactileFeedback()
    val interactionSource = remember { MutableInteractionSource() }
    val background by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.surfaceVariant
            isFollowing -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(180),
        label = "locate-bg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            isFollowing -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(180),
        label = "locate-fg",
    )
    val followScale by animateFloatAsState(
        targetValue = if (isFollowing) 1.06f else 1f,
        animationSpec = TactileMotion.popSpring(),
        label = "locate-scale",
    )
    Surface(
        modifier = modifier
            .size(56.dp)
            .tactilePress(interactionSource, pressedScale = 0.90f)
            .graphicsLayer {
                scaleX = followScale
                scaleY = followScale
            },
        shape = CircleShape,
        color = background,
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        haptics.clack()
                        onClick()
                    },
                )
                .semantics {
                    contentDescription =
                        if (isFollowing) "Following your position" else "Centre on your position"
                },
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * Attribution sits on the map, above the sheet, independent of the sheet's content so it can never
 * be pushed out of view or covered by a panel. Tapping opens provider copyright/attribution terms.
 */
@Composable
private fun AttributionChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .widthIn(max = 240.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Map copyright and attribution details: $text" },
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        tonalElevation = 1.dp,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Collapsible information sheet.
 *
 * Collapsed it is a single status row (location + a hint); expanded it swaps between the selected
 * coordinate and the general exploration actions. Both states share the same header, so the peek
 * height never changes when the content changes.
 */
@Composable
private fun ExploreSheet(
    expanded: Boolean,
    onToggle: () -> Unit,
    uiMode: ExploreUiMode,
    selectedPoint: GeoPoint?,
    selectedPlace: com.deradoesstuff.wanderlens.domain.model.Place?,
    selectedCategory: com.deradoesstuff.wanderlens.domain.model.PlaceCategory?,
    nearbyPlaces: List<com.deradoesstuff.wanderlens.domain.model.Place>,
    nearbyRadiusMeters: Double,
    route: com.deradoesstuff.wanderlens.domain.model.Route?,
    travelMode: com.deradoesstuff.wanderlens.domain.model.TravelMode,
    waypoints: List<com.deradoesstuff.wanderlens.domain.model.RouteWaypoint>,
    routeState: UiState<com.deradoesstuff.wanderlens.domain.model.Route>,
    canLocate: Boolean,
    locationSummary: String,
    headingSummary: String,
    onClearSelection: () -> Unit,
    onSelectPlace: (com.deradoesstuff.wanderlens.domain.model.Place) -> Unit,
    onSetNearbyRadius: (Double) -> Unit,
    onSetTravelMode: (com.deradoesstuff.wanderlens.domain.model.TravelMode) -> Unit,
    onAddStop: () -> Unit,
    onRemoveWaypoint: (Int) -> Unit,
    onMoveWaypointUp: (Int) -> Unit,
    onMoveWaypointDown: (Int) -> Unit,
    onCalculateRoute: () -> Unit,
    onClearRoute: () -> Unit,
    onOpenRoutePlanning: () -> Unit,
    onEditRoute: () -> Unit,
    onCloseMode: () -> Unit,
    onSwapWaypoints: () -> Unit,
    onSearchOrigin: () -> Unit,
    onUseMyLocationAsOrigin: () -> Unit,
    onPlanner: () -> Unit,
    onGuide: (com.deradoesstuff.wanderlens.domain.model.Place?) -> Unit,
    onResetRegion: () -> Unit,
    onSavePlace: (Place) -> Unit,
    savedPlaceIds: Set<String>,
    /** Place id → resolved photo, shared with the map markers. */
    placeImages: Map<String, PlaceImage> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(32.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(start = 16.dp, end = 8.dp, bottom = 10.dp)
                .semantics {
                    contentDescription = if (expanded) "Collapse details" else "Expand details"
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.LocationOn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = locationSummary,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        uiMode == ExploreUiMode.ROUTE_PLANNING -> "Route Planning (${waypoints.size} waypoints)"
                        uiMode == ExploreUiMode.ROUTE_PREVIEW -> "Route Preview: ${route?.totalDistanceLabel ?: ""}"
                        selectedPlace != null -> selectedPlace.displayTitle
                        selectedPoint != null -> "Selected coordinate"
                        else -> "Tap map or search places"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Single bounded scrolling owner for the sheet body.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    when (uiMode) {
                        ExploreUiMode.EXPLORE, ExploreUiMode.SEARCH -> {
                            ExploreDefaultContent(
                                selectedPoint = selectedPoint,
                                selectedPlace = selectedPlace,
                                headingSummary = headingSummary,
                                onClearSelection = onClearSelection,
                                onPlanner = onPlanner,
                                onGuide = onGuide,
                                onResetRegion = onResetRegion,
                            )
                        }
                        ExploreUiMode.NEARBY_DISCOVERY -> {
                            NearbyDiscoveryContent(
                                selectedCategory = selectedCategory,
                                nearbyPlaces = nearbyPlaces,
                                nearbyRadiusMeters = nearbyRadiusMeters,
                                placeImages = placeImages,
                                onSetNearbyRadius = onSetNearbyRadius,
                                onSelectPlace = onSelectPlace,
                                onCloseMode = onCloseMode,
                            )
                        }
                        ExploreUiMode.PLACE_DETAILS -> {
                            PlaceDetailsContent(
                                selectedPlace = selectedPlace,
                                selectedPoint = selectedPoint,
                                headingSummary = headingSummary,
                                image = selectedPlace?.let { placeImages[it.id] },
                                onClearSelection = onClearSelection,
                                onResetRegion = onResetRegion,
                                onGuide = onGuide,
                                onSavePlace = onSavePlace,
                                isSaved = selectedPlace != null && selectedPlace.id in savedPlaceIds,
                            )
                        }
                        ExploreUiMode.ROUTE_PLANNING -> {
                            DirectionsPlannerContent(
                                waypoints = waypoints,
                                travelMode = travelMode,
                                routeState = routeState,
                                canLocate = canLocate,
                                onSetTravelMode = onSetTravelMode,
                                onSwapWaypoints = onSwapWaypoints,
                                onAddStop = onAddStop,
                                onRemoveWaypoint = onRemoveWaypoint,
                                onMoveWaypointUp = onMoveWaypointUp,
                                onMoveWaypointDown = onMoveWaypointDown,
                                onSearchOrigin = onSearchOrigin,
                                onUseMyLocationAsOrigin = onUseMyLocationAsOrigin,
                                onCloseMode = onCloseMode,
                            )
                        }
                        ExploreUiMode.ROUTE_PREVIEW -> {
                            RoutePreviewContent(
                                route = route,
                                headingSummary = headingSummary,
                                onCloseMode = onCloseMode,
                                onResetRegion = onResetRegion,
                            )
                        }
                    }
                }

                // Sticky action footer: primary actions are never scrolled away.
                val footer: (@Composable () -> Unit)? = when (uiMode) {
                    ExploreUiMode.PLACE_DETAILS -> if (selectedPoint != null || selectedPlace != null) {
                        {
                            Button(onClick = onOpenRoutePlanning, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(20.dp))
                                Text(" Get Directions", modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    } else {
                        null
                    }
                    ExploreUiMode.ROUTE_PLANNING -> {
                        {
                            Button(onClick = onCalculateRoute, modifier = Modifier.fillMaxWidth()) {
                                Text("Calculate Route")
                            }
                        }
                    }
                    ExploreUiMode.ROUTE_PREVIEW -> {
                        {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(onClick = onEditRoute, modifier = Modifier.weight(1f)) {
                                    Text("Edit Route")
                                }
                                Button(onClick = onClearRoute, modifier = Modifier.weight(1f)) {
                                    Text("Clear Route")
                                }
                            }
                        }
                    }
                    else -> null
                }
                if (footer != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) { footer() }
                }
            }
        }
    }
}

@Composable
private fun ExploreDefaultContent(
    selectedPoint: GeoPoint?,
    selectedPlace: com.deradoesstuff.wanderlens.domain.model.Place?,
    headingSummary: String,
    onClearSelection: () -> Unit,
    onPlanner: () -> Unit,
    onGuide: (com.deradoesstuff.wanderlens.domain.model.Place?) -> Unit,
    onResetRegion: () -> Unit,
) {
    Column(
        // The enclosing Box already owns vertical scrolling. A second verticalScroll here
        // measured it under infinite height constraints and crashed the screen.
        Modifier.padding(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (selectedPoint == null && selectedPlace == null) {
            // Figma sheet heading, then the two ways into the day.
            Text("Where to today?", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "Tap the map or search to find a place.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton(
                    text = "Plan my day",
                    icon = com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons.Sparkle,
                    onClick = onPlanner,
                    modifier = Modifier.weight(1f),
                )
                com.deradoesstuff.wanderlens.core.designsystem.SecondaryButton(
                    text = "Tour guide",
                    onClick = { onGuide(null) },
                    modifier = Modifier.weight(1f),
                )
            }
        } else if (selectedPlace != null) {
            // Compact photo card matching Figma's Explore peek card for a focused place.
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PlacePhotoImage(
                        place = selectedPlace,
                        contentDescription = selectedPlace.displayTitle,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = selectedPlace.displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selectedPlace.formattedAddress.isNotBlank()) {
                            Text(
                                text = selectedPlace.formattedAddress,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            // A selected place is the guide's destination; the guide reads provider data.
            com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton(
                text = "Tour guide · ${selectedPlace.displayTitle}",
                icon = com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons.Sparkle,
                onClick = { onGuide(selectedPlace) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            text = headingSummary,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onResetRegion, modifier = Modifier.fillMaxWidth()) {
            Text("Back to Surabaya")
        }
    }
}

@Composable
private fun LocationBannerCard(
    banner: LocationBanner,
    onAction: (LocationBannerAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 2.dp,
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
            Text(
                text = banner.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = banner.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            banner.actionLabel?.let { label ->
                TextButton(onClick = { onAction(banner.action) }) { Text(label) }
            }
        }
    }
}

@Composable
internal fun MapControlButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    content: @Composable () -> Unit,
) {
    val background = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant
        active -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        active -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier.size(48.dp),
        shape = CircleShape,
        color = background,
        tonalElevation = 3.dp,
        shadowElevation = 2.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        }
    }
}

@Composable
private fun MapStatusOverlay(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    showProgress: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.widthIn(max = 320.dp),
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showProgress) CircularProgressIndicator()
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            if ((actionLabel != null) && (onAction != null)) {
                Button(onClick = onAction) { Text(actionLabel) }
            }
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                TextButton(onClick = onSecondaryAction) { Text(secondaryActionLabel) }
            }
        }
    }
}

/**
 * Minimal stacked-layers glyph. Drawn locally instead of pulling in `material-icons-extended`,
 * which would add several megabytes for a single icon.
 */
internal val LayersIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "WanderLensLayers",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 3f)
            lineTo(2f, 8.5f)
            lineTo(12f, 14f)
            lineTo(22f, 8.5f)
            close()
            moveTo(4.4f, 12.2f)
            lineTo(12f, 16.4f)
            lineTo(19.6f, 12.2f)
            lineTo(22f, 13.5f)
            lineTo(12f, 18.9f)
            lineTo(2f, 13.5f)
            close()
            moveTo(4.4f, 16.1f)
            lineTo(12f, 20.3f)
            lineTo(19.6f, 16.1f)
            lineTo(22f, 17.4f)
            lineTo(12f, 22.8f)
            lineTo(2f, 17.4f)
            close()
        }
    }.build()
}

/** Navigation arrow for the heading-follow toggle. Drawn locally, like [LayersIcon]. */
internal val HeadingFollowIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "WanderLensHeadingFollow",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 2f)
            lineTo(20f, 22f)
            lineTo(12f, 17.5f)
            lineTo(4f, 22f)
            close()
        }
    }.build()
}

/**
 * Permission already granted? `null` means "not granted", so the caller keeps whatever denial
 * state the launcher reported instead of silently falling back to [LocationPermissionState.Unknown].
 */
private fun Context.grantedLocationPermission(): LocationPermissionState? {
    val fine = ContextCompat.checkSelfPermission(
        this,
        LocationPermissionState.PERMISSION_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        this,
        LocationPermissionState.PERMISSION_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    if (!fine && !coarse) return null
    return LocationPermissionState.fromPermissions(fine, coarse, rationaleRequired = false)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun Context.openAppSettings() {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}

internal fun Context.openLocationSettings() {
    val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}

private fun Context.openWebPage(url: String) {
    if (url.isBlank()) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}

