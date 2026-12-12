package com.deradoesstuff.wanderlens.core.map

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.deradoesstuff.wanderlens.core.common.UiState
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Heading
import com.deradoesstuff.wanderlens.domain.model.ItineraryOverlay
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.Route
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

/**
 * Style URLs, attribution and key requirements live in [MapStyle]; this host only receives the
 * resolved URL so it never needs to know which provider is active.
 */
private const val SELECTION_SOURCE_ID = "wanderlens-selection"
private const val SELECTION_LAYER_ID = "wanderlens-selection-marker"

private const val USER_SOURCE_ID = "wanderlens-user-location"
/** The user dot, drawn above the itinerary stops so a stop marker never hides it. */
private const val USER_DOT_TOP_LAYER_ID = "wanderlens-user-location-dot"
private const val ACCURACY_SOURCE_ID = "wanderlens-user-accuracy"
private const val ACCURACY_LAYER_ID = "wanderlens-user-accuracy-area"
private const val HEADING_SOURCE_ID = "wanderlens-user-heading"
private const val HEADING_LAYER_ID = "wanderlens-user-heading-cone"
private const val ROUTE_SOURCE_ID = "wanderlens-route"
private const val ROUTE_LAYER_ID = "wanderlens-route-line"
private const val POI_SOURCE_ID = "wanderlens-poi"
private const val POI_LAYER_ID = "wanderlens-poi-dots"

/** Circular photo markers. Only places with a resolved image are drawn here. */
private const val PHOTO_SOURCE_ID = "wanderlens-poi-photos"
private const val PHOTO_LAYER_ID = "wanderlens-poi-photo-markers"

/** Feature property naming the registered map image for that marker. */
private const val PHOTO_IMAGE_PROPERTY = "photo_image"

/** Rendered marker size; the bitmap is decoded at this width, never at full resolution. */
private const val PHOTO_MARKER_PX = 96

/** Above this many places shown at once, photo markers would clutter the map. */
private const val PHOTO_MARKER_LIMIT = 30

/** Generated-itinerary overlays: the route and its numbered stops. */
private const val ITINERARY_ROUTE_SOURCE_ID = "wanderlens-itinerary-route"
private const val ITINERARY_ROUTE_LAYER_ID = "wanderlens-itinerary-route-line"
private const val ITINERARY_STOP_SOURCE_ID = "wanderlens-itinerary-stops"
private const val ITINERARY_STOP_LAYER_ID = "wanderlens-itinerary-stop-dots"
private const val ITINERARY_STOP_LABEL_LAYER_ID = "wanderlens-itinerary-stop-numbers"

/** Feature property holding the stop number drawn inside its marker. */
private const val STOP_LABEL_PROPERTY = "stop_number"
private const val STOP_ICON_PROPERTY = "stop_icon"

private const val SELECTION_COLOR = "#23634F"
private const val SELECTION_STROKE_COLOR = "#FFFFFFFF"
private const val POI_COLOR = "#E53935"

/** Itinerary black (#222222), matching the WanderLens deep charcoal primary ink. */
private const val ITINERARY_COLOR = "#222222"

/** Standard "you are here" blue, deliberately distinct from the green selection pin. */
private const val USER_COLOR = "#1E88E5"

/** ARGB ring around every photo marker, matching the white marker outline in the design. */
private const val MARKER_RING_COLOR = 0xFFFFFFFF.toInt()

private const val CAMERA_ANIMATION_MS = 500
private const val CAMERA_BEARING_ANIMATION_MS = 150
private const val CAMERA_MATCH_TOLERANCE = 1e-3
private const val STYLE_LOAD_TIMEOUT_MS = 20_000L

/**
 * Hosts a MapLibre [MapView] inside Compose.
 *
 * This is the only file that touches the map SDK; `ExploreViewModel` only ever sees
 * [MapCameraState], [GeoPoint] and [UserLocation]. The `MapView` is created with `remember`, so
 * it lives exactly as long as this composable: leaving the Explore destination disposes it and
 * the native peer with it. All callbacks are nulled out before disposal so a late style or
 * camera callback cannot touch a destroyed map.
 *
 * [userLocation] is a real device fix only. The Surabaya fallback region is a camera position and
 * is never passed here, so no "you are here" dot can be drawn for it.
 */
@Composable
fun WanderLensMap(
    camera: MapCameraState,
    selectedPoint: GeoPoint?,
    userLocation: UserLocation?,
    /** Fully resolved style URL, e.g. Liberty or MapTiler satellite with the key appended. */
    styleUrl: String,
    /** Device orientation; drawn as a cone attached to the user dot, never the GPS bearing. */
    heading: Heading?,
    route: Route? = null,
    /** Generated itinerary route and numbered stops, or null when nothing is shown. */
    itinerary: ItineraryOverlay? = null,
    nearbyPlaces: List<Place> = emptyList(),
    /** Place id → resolved thumbnail URL. Places without an entry keep the plain dot marker. */
    photoMarkers: Map<String, String> = emptyMap(),
    onCameraIdle: (MapCameraState) -> Unit,
    onMapTap: (GeoPoint) -> Unit,
    onUserMapInteraction: () -> Unit,
    onLoadStateChange: (UiState<Unit>) -> Unit,
    modifier: Modifier = Modifier,
    retryToken: Int = 0,
    /**
     * Bumped by an explicit "fit route" request. An identical camera would not emit a new value,
     * so this counter is what makes a repeated fit actually re-frame the map.
     */
    fitToken: Int = 0,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Always invoke the latest callbacks without restarting the map listeners.
    val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
    val currentOnMapTap by rememberUpdatedState(onMapTap)
    val currentOnUserMapInteraction by rememberUpdatedState(onUserMapInteraction)
    val currentOnLoadStateChange by rememberUpdatedState(onLoadStateChange)
    val currentCamera by rememberUpdatedState(camera)

    // Best-effort SDK state (style + camera) across configuration change. The ViewModel
    // remains authoritative for the camera, so a lost Bundle only costs a re-fetch.
    var savedMapState by rememberSaveable { mutableStateOf(Bundle()) }
    val bridge = remember { MapBridge() }

    val mapView = remember {
        // Must happen before any MapView is constructed.
        MapLibre.getInstance(context.applicationContext)
        MapView(
            context,
            MapLibreMapOptions.createFromAttributes(context).attributionEnabled(false),
        ).also { it.onCreate(savedMapState) }
    }

    // Forward low-memory notifications; MapView is not lifecycle-aware.
    DisposableEffect(context, mapView) {
        val callbacks = MapMemoryCallbacks(mapView)
        context.applicationContext.registerComponentCallbacks(callbacks)
        onDispose { context.applicationContext.unregisterComponentCallbacks(callbacks) }
    }

    // Forward the host lifecycle and dispose the native map with the destination.
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Leaving the destination while the host is still resumed: close the
            // MapView's own state machine before destroying it.
            val state = lifecycleOwner.lifecycle.currentState
            if (state.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (state.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onSaveInstanceState(savedMapState)
            bridge.detach()
            mapView.onDestroy()
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    // Survives recomposition so a repeated fit is not swallowed as a duplicate camera echo.
    var storedFitToken by remember { mutableIntStateOf(0) }

    /**
     * Applies [url] to the existing map. Each call bumps a request id, so a style that finishes
     * loading after the user already switched again is ignored instead of overwriting the newer
     * style, its layers, or the load state.
     */
    fun loadStyle(map: MapLibreMap, url: String) {
        val requestId = bridge.beginStyleRequest()
        style = null
        currentOnLoadStateChange(UiState.Loading)
        try {
            map.setStyle(Style.Builder().fromUri(url)) { loadedStyle ->
                if (!bridge.isCurrent(requestId)) return@setStyle
                addOverlayLayers(loadedStyle)
                bridge.styleLoaded = true
                style = loadedStyle
                currentOnLoadStateChange(UiState.Success(Unit))
            }
        } catch (error: Exception) {
            if (!bridge.isCurrent(requestId)) return
            bridge.styleLoadFailed = true
            currentOnLoadStateChange(UiState.Error(error.message ?: "Unable to load the map style"))
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            bridge.map = map
            map.uiSettings.apply {
                isZoomGesturesEnabled = true
                isScrollGesturesEnabled = true
                isRotateGesturesEnabled = true
                isTiltGesturesEnabled = true
                isDoubleTapGesturesEnabled = true
                // MapLibre draws its own compass in the top-right corner and its logo in the
                // bottom-left. Both sit *under* the Compose overlay and showed through as dark
                // circular artefacts behind the Profile button / attribution chip. The app owns
                // both affordances instead: a Compose compass control and an attribution chip.
                isCompassEnabled = false
                isLogoEnabled = false
                isAttributionEnabled = false
            }
            // First position is applied without animation so the map opens where expected.
            map.cameraPosition = currentCamera.toCameraPosition()
            bridge.lastAppliedCamera = currentCamera
            map.addOnMapClickListener { latLng ->
                currentOnMapTap(GeoPoint.clamped(latLng.latitude, latLng.longitude))
                true
            }
            // Only a gesture counts as "the user took over"; our own animations do not.
            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    currentOnUserMapInteraction()
                }
            }
            map.addOnCameraIdleListener {
                val reported = map.cameraPosition.toMapCameraStateOrNull()
                if (reported != null) {
                    bridge.lastAppliedCamera = reported
                    currentOnCameraIdle(reported)
                }
            }
            mapView.addOnDidFailLoadingMapListener { message ->
                // Only report the failure of the style that is still the current request.
                if (bridge.styleLoaded) return@addOnDidFailLoadingMapListener
                bridge.styleLoadFailed = true
                currentOnLoadStateChange(UiState.Error(message.ifBlank { "The map style failed to load" }))
            }
            mapLibreMap = map
        }
    }

    // Apply camera changes that did not come from the map itself (controls, follow mode, reset).
    // [fitToken] is part of the key so an explicit fit re-animates even when the camera is equal.
    LaunchedEffect(camera, mapLibreMap, fitToken) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (bridge.isDetached) return@LaunchedEffect
        val applied = bridge.lastAppliedCamera
        val forceFit = fitToken != 0 && storedFitToken != fitToken
        if (forceFit) storedFitToken = fitToken
        if (!forceFit && (applied != null) && camera.matches(applied)) return@LaunchedEffect
        // A heading-follow update changes only the bearing. Animating those at the full camera
        // duration would queue overlapping animations, so bearing-only moves use a short one.
        val bearingOnly = applied != null &&
            applied.target == camera.target &&
            abs(applied.zoom - camera.zoom) < CAMERA_MATCH_TOLERANCE &&
            abs(applied.tilt - camera.tilt) < CAMERA_MATCH_TOLERANCE
        bridge.lastAppliedCamera = camera
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(camera.toCameraPosition()),
            if (bearingOnly) CAMERA_BEARING_ANIMATION_MS else CAMERA_ANIMATION_MS,
        )
    }

    // (Re)applies the requested style on the existing map. A layer switch only changes the URL:
    // the same MapView, camera, gestures and overlay state are reused, and the overlay layers are
    // re-created by [loadStyle] on the freshly loaded style.
    LaunchedEffect(styleUrl, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        loadStyle(map, styleUrl)
    }

    // Retry re-applies the current style on the existing map instead of recreating it.
    LaunchedEffect(retryToken) {
        if (retryToken == 0) return@LaunchedEffect
        mapLibreMap?.let { loadStyle(it, styleUrl) }
    }

    // Offline devices may never call back at all; surface a recoverable error.
    LaunchedEffect(styleUrl, retryToken, mapLibreMap) {
        if (mapLibreMap == null || bridge.styleLoaded) return@LaunchedEffect
        delay(STYLE_LOAD_TIMEOUT_MS.milliseconds)
        if (!bridge.styleLoaded && !bridge.styleLoadFailed && !bridge.isDetached) {
            currentOnLoadStateChange(
                UiState.Error("The map did not finish loading. Check your connection and retry."),
            )
        }
    }

    // Keep the selection marker in sync with the selected coordinate (null clears it).
    LaunchedEffect(selectedPoint, style) {
        val loadedStyle = style ?: return@LaunchedEffect
        val source = loadedStyle.getSourceAs<GeoJsonSource>(SELECTION_SOURCE_ID) ?: return@LaunchedEffect
        source.setGeoJson(selectedPoint.toFeatureCollection())
    }

    // Keep the user dot and accuracy area in sync with the real device fix.
    LaunchedEffect(userLocation, style) {
        val loadedStyle = style ?: return@LaunchedEffect
        val userSource = loadedStyle.getSourceAs<GeoJsonSource>(USER_SOURCE_ID) ?: return@LaunchedEffect
        val accuracySource = loadedStyle.getSourceAs<GeoJsonSource>(ACCURACY_SOURCE_ID) ?: return@LaunchedEffect
        userSource.setGeoJson(userLocation.toPointFeatureCollection())
        accuracySource.setGeoJson(userLocation.toAccuracyFeatureCollection())
    }

    // Device heading cone. Uses [heading] only; the GPS movement bearing is never drawn.
    LaunchedEffect(heading, userLocation, style) {
        val loadedStyle = style ?: return@LaunchedEffect
        val headingSource = loadedStyle.getSourceAs<GeoJsonSource>(HEADING_SOURCE_ID) ?: return@LaunchedEffect
        headingSource.setGeoJson(heading.toHeadingFeatureCollection(userLocation))
    }

    // Keep route polyline in sync with [route].
    LaunchedEffect(route, style) {
        val loadedStyle = style ?: return@LaunchedEffect
        val routeSource = loadedStyle.getSourceAs<GeoJsonSource>(ROUTE_SOURCE_ID) ?: return@LaunchedEffect
        routeSource.setGeoJson(route.toFeatureCollection())
    }

    // Keep the generated itinerary's route and numbered stops in sync.
    LaunchedEffect(itinerary, style) {
        val loadedStyle = style ?: return@LaunchedEffect
        val routeSource = loadedStyle
            .getSourceAs<GeoJsonSource>(ITINERARY_ROUTE_SOURCE_ID) ?: return@LaunchedEffect
        val stopSource = loadedStyle
            .getSourceAs<GeoJsonSource>(ITINERARY_STOP_SOURCE_ID) ?: return@LaunchedEffect

        itinerary?.stops?.forEach { stop ->
            val iconId = "wanderlens-stop-icon-${stop.order}"
            val bitmap = StopMarkerBitmap.create(
                number = stop.order,
                sizePx = 88,
                fillColor = 0xFF222222.toInt(),
                strokeColor = 0xFFFFFFFF.toInt(),
                textColor = 0xFFFFFFFF.toInt(),
            )
            loadedStyle.addImage(iconId, bitmap)
        }

        routeSource.setGeoJson(itinerary.toRouteFeatureCollection())
        stopSource.setGeoJson(itinerary.toStopFeatureCollection())
    }

    // Keep POI markers in sync with [nearbyPlaces].
    LaunchedEffect(nearbyPlaces, style) {
        val loadedStyle = style ?: return@LaunchedEffect
        val poiSource = loadedStyle.getSourceAs<GeoJsonSource>(POI_SOURCE_ID) ?: return@LaunchedEffect
        poiSource.setGeoJson(nearbyPlaces.toPoiFeatureCollection())
    }

    //
    // Circular photo markers. Only places that both have a resolved URL and are on screen are
    // drawn, capped at [PHOTO_MARKER_LIMIT]; anything without an image keeps its plain dot, and a
    // failed download simply does not register an image, so the dot survives.
    LaunchedEffect(photoMarkers, nearbyPlaces, style) {
        val loadedStyle = style ?: return@LaunchedEffect
        val photoSource = loadedStyle.getSourceAs<GeoJsonSource>(PHOTO_SOURCE_ID)
            ?: return@LaunchedEffect
        val candidates = nearbyPlaces
            .filter { photoMarkers[it.id]?.isNotBlank() == true }
            .take(PHOTO_MARKER_LIMIT)
        val features = candidates.mapNotNull { place ->
            val url = photoMarkers[place.id] ?: return@mapNotNull null
            val imageId = "wanderlens-photo-${place.id}"
            val bitmap = PhotoMarkerBitmap.load(url, PHOTO_MARKER_PX, MARKER_RING_COLOR)
                ?: return@mapNotNull null
            loadedStyle.addImage(imageId, bitmap)
            Feature.fromGeometry(Point.fromLngLat(place.point.longitude, place.point.latitude))
                .apply { addStringProperty(PHOTO_IMAGE_PROPERTY, imageId) }
        }
        photoSource.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

/**
 * Mutable holder for values that must survive recomposition but must never be Compose
 * state (they would trigger pointless recompositions) and must never leave this file.
 */
private class MapBridge {
    var map: MapLibreMap? = null
    var styleLoaded: Boolean = false
    var styleLoadFailed: Boolean = false
    var lastAppliedCamera: MapCameraState? = null
    var isDetached: Boolean = false

    /** Id of the most recently requested style; bumped on every load so older callbacks are stale. */
    private var styleRequestId: Int = 0

    fun beginStyleRequest(): Int {
        styleRequestId += 1
        styleLoaded = false
        styleLoadFailed = false
        return styleRequestId
    }

    /** True only while [requestId] is still the newest request and the map is alive. */
    fun isCurrent(requestId: Int): Boolean = !isDetached && requestId == styleRequestId

    fun detach() {
        isDetached = true
        map = null
        lastAppliedCamera = null
    }
}

/**
 * Bridges application low-memory notifications to [MapView], which is not lifecycle-aware.
 * `MapView.onLowMemory()` is deprecated in MapLibre 13 but remains part of its documented
 * lifecycle contract, so it is forwarded deliberately.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
private class MapMemoryCallbacks(private val mapView: MapView) : ComponentCallbacks2 {
    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    override fun onLowMemory() = mapView.onLowMemory()

    override fun onTrimMemory(level: Int) = Unit
}

/**
 * Re-creates the WanderLens overlay sources and layers on a freshly loaded style.
 *
 * Called on first load *and* after every style switch, because a new style discards everything
 * added to the previous one. The data itself is re-applied by the `LaunchedEffect`s that observe
 * the [Style] instance, so the selection pin, user dot and accuracy area come back unchanged.
 */
private fun addOverlayLayers(loadedStyle: Style) {
    loadedStyle.addSource(GeoJsonSource(ROUTE_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(POI_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(PHOTO_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(ACCURACY_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(HEADING_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(USER_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(SELECTION_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(ITINERARY_ROUTE_SOURCE_ID))
    loadedStyle.addSource(GeoJsonSource(ITINERARY_STOP_SOURCE_ID))
    // Bottom to top: route lines, POI dots, accuracy area, heading cone, user dot, selection pin,
    // photo markers, itinerary stops, then the user dot again on the very top so a stop marker
    // starting at the user's own position can never hide it.
    loadedStyle.addLayer(
        org.maplibre.android.style.layers.LineLayer(ROUTE_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
            PropertyFactory.lineColor(ITINERARY_COLOR),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineCap(org.maplibre.android.style.layers.Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(org.maplibre.android.style.layers.Property.LINE_JOIN_ROUND),
        ),
    )
    loadedStyle.addLayer(
        org.maplibre.android.style.layers.LineLayer(
            ITINERARY_ROUTE_LAYER_ID,
            ITINERARY_ROUTE_SOURCE_ID,
        ).withProperties(
            PropertyFactory.lineColor(ITINERARY_COLOR),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineCap(org.maplibre.android.style.layers.Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(org.maplibre.android.style.layers.Property.LINE_JOIN_ROUND),
        ),
    )
    loadedStyle.addLayer(
        CircleLayer(POI_LAYER_ID, POI_SOURCE_ID).withProperties(
            PropertyFactory.circleColor(POI_COLOR),
            PropertyFactory.circleRadius(6f),
            PropertyFactory.circleStrokeColor(SELECTION_STROKE_COLOR),
            PropertyFactory.circleStrokeWidth(2f),
        ),
    )
    loadedStyle.addLayer(
        FillLayer(ACCURACY_LAYER_ID, ACCURACY_SOURCE_ID).withProperties(
            PropertyFactory.fillColor(USER_COLOR),
            PropertyFactory.fillOpacity(0.16f),
            PropertyFactory.fillOutlineColor(USER_COLOR),
        ),
    )
    loadedStyle.addLayer(
        FillLayer(HEADING_LAYER_ID, HEADING_SOURCE_ID).withProperties(
            PropertyFactory.fillColor(USER_COLOR),
            PropertyFactory.fillOpacity(0.22f),
        ),
    )
    loadedStyle.addLayer(
        CircleLayer(SELECTION_LAYER_ID, SELECTION_SOURCE_ID).withProperties(
            PropertyFactory.circleColor(SELECTION_COLOR),
            PropertyFactory.circleRadius(8f),
            PropertyFactory.circleStrokeColor(SELECTION_STROKE_COLOR),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )
    loadedStyle.addLayer(
        // Photo markers sit above the plain dots: a place with a picture replaces its dot.
        SymbolLayer(PHOTO_LAYER_ID, PHOTO_SOURCE_ID).withProperties(
            PropertyFactory.iconImage(Expression.get(PHOTO_IMAGE_PROPERTY)),
            PropertyFactory.iconSize(0.55f),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ),
    )
    loadedStyle.addLayer(
        SymbolLayer(ITINERARY_STOP_LAYER_ID, ITINERARY_STOP_SOURCE_ID).withProperties(
            PropertyFactory.iconImage(Expression.get(STOP_ICON_PROPERTY)),
            PropertyFactory.iconSize(0.75f),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ),
    )
    // The user dot is drawn *after* the itinerary stops, not before. A trip starts at the user's
    // own position and stop markers are larger (11 px vs 7 px), so drawing the stops last hid
    // the blue dot behind stop #1 — which read as "the location dot vanished with the route".
    loadedStyle.addLayer(
        CircleLayer(USER_DOT_TOP_LAYER_ID, USER_SOURCE_ID).withProperties(
            PropertyFactory.circleColor(USER_COLOR),
            PropertyFactory.circleRadius(8f),
            PropertyFactory.circleStrokeColor(SELECTION_STROKE_COLOR),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )
}

private fun MapCameraState.toCameraPosition(): CameraPosition = CameraPosition.Builder()
    .target(LatLng(target.latitude, target.longitude))
    .zoom(zoom)
    .bearing(bearing)
    .tilt(tilt)
    .build()

private fun CameraPosition.toMapCameraStateOrNull(): MapCameraState? {
    val center = target ?: return null
    return MapCameraState.of(
        target = GeoPoint.clamped(center.latitude, center.longitude),
        zoom = zoom,
        bearing = bearing,
        tilt = tilt,
    )
}

private val EMPTY_FEATURES: FeatureCollection = FeatureCollection.fromFeatures(emptyList())

private fun Route?.toFeatureCollection(): FeatureCollection {
    if (this == null || geometry.isEmpty()) return EMPTY_FEATURES
    val points = geometry.map { Point.fromLngLat(it.longitude, it.latitude) }
    return FeatureCollection.fromFeatures(
        listOf(Feature.fromGeometry(LineString.fromLngLats(points))),
    )
}

/**
 * One LineString feature per provider segment.
 *
 * Segments are emitted separately rather than concatenated: joining two legs would draw a
 * straight line across ground the provider never routed.
 */
private fun ItineraryOverlay?.toRouteFeatureCollection(): FeatureCollection {
    if (this == null || segments.isEmpty()) return EMPTY_FEATURES
    val features = segments
        .filter { it.size >= 2 }
        .map { segment ->
            Feature.fromGeometry(
                LineString.fromLngLats(segment.map { Point.fromLngLat(it.longitude, it.latitude) }),
            )
        }
    return FeatureCollection.fromFeatures(features)
}

/** Numbered stop markers: the number is a provider-ordered position, not a ranking. */
private fun ItineraryOverlay?.toStopFeatureCollection(): FeatureCollection {
    if (this == null || stops.isEmpty()) return EMPTY_FEATURES
    val features = stops.map { stop ->
        val iconId = "wanderlens-stop-icon-${stop.order}"
        Feature.fromGeometry(Point.fromLngLat(stop.point.longitude, stop.point.latitude)).apply {
            addStringProperty(STOP_LABEL_PROPERTY, stop.order.toString())
            addStringProperty(STOP_ICON_PROPERTY, iconId)
        }
    }
    return FeatureCollection.fromFeatures(features)
}

private fun List<Place>.toPoiFeatureCollection(): FeatureCollection {
    if (isEmpty()) return EMPTY_FEATURES
    val features = map { place ->
        Feature.fromGeometry(Point.fromLngLat(place.point.longitude, place.point.latitude))
    }
    return FeatureCollection.fromFeatures(features)
}

private fun GeoPoint?.toFeatureCollection(): FeatureCollection =
    if (this == null) {
        EMPTY_FEATURES
    } else {
        FeatureCollection.fromFeatures(
            listOf(Feature.fromGeometry(Point.fromLngLat(longitude, latitude))),
        )
    }

private fun UserLocation?.toPointFeatureCollection(): FeatureCollection =
    if (this == null) {
        EMPTY_FEATURES
    } else {
        FeatureCollection.fromFeatures(
            listOf(Feature.fromGeometry(Point.fromLngLat(point.longitude, point.latitude))),
        )
    }

private fun UserLocation?.toAccuracyFeatureCollection(): FeatureCollection {
    if (this == null) return EMPTY_FEATURES
    val ring = MapGeometry.accuracyRing(point, accuracyMeters).map {
        Point.fromLngLat(it.longitude, it.latitude)
    }
    return FeatureCollection.fromFeatures(
        listOf(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))),
    )
}

/**
 * A wedge from the user's position in the direction the device points. Returns an empty
 * collection when either the heading or the fix is missing, so no cone is drawn without both.
 */
private fun Heading?.toHeadingFeatureCollection(userLocation: UserLocation?): FeatureCollection {
    if (this == null || userLocation == null) return EMPTY_FEATURES
    val ring = MapGeometry.headingCone(userLocation.point, degreesFromNorth).map {
        Point.fromLngLat(it.longitude, it.latitude)
    }
    return FeatureCollection.fromFeatures(
        listOf(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))),
    )
}
