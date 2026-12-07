package com.deradoesstuff.wanderlens.core.map

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * OpenFreeMap Liberty style (D03). No API key is involved.
 */
private const val LIBERTY_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

private const val SELECTION_SOURCE_ID = "wanderlens-selection"
private const val SELECTION_LAYER_ID = "wanderlens-selection-marker"
private const val SELECTION_COLOR = "#23634F"
private const val SELECTION_STROKE_COLOR = "#FFFFFFFF"

private const val CAMERA_ANIMATION_MS = 500
private const val STYLE_LOAD_TIMEOUT_MS = 20_000L

/**
 * Hosts a MapLibre [MapView] inside Compose.
 *
 * This is the only file that touches the map SDK; `ExploreViewModel` only ever sees
 * [MapCameraState] and [GeoPoint]. The `MapView` is created with `remember`, so it lives
 * exactly as long as this composable: leaving the Explore destination disposes it and the
 * native peer with it. All callbacks are nulled out before disposal so a late style or
 * camera callback cannot touch a destroyed map.
 */
@Composable
fun WanderLensMap(
    camera: MapCameraState,
    selectedPoint: GeoPoint?,
    onCameraIdle: (MapCameraState) -> Unit,
    onMapTap: (GeoPoint) -> Unit,
    onLoadStateChange: (UiState<Unit>) -> Unit,
    modifier: Modifier = Modifier,
    retryToken: Int = 0,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Always invoke the latest callbacks without restarting the map listeners.
    val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
    val currentOnMapTap by rememberUpdatedState(onMapTap)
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

    fun loadStyle(map: MapLibreMap) {
        bridge.styleLoaded = false
        bridge.styleLoadFailed = false
        style = null
        currentOnLoadStateChange(UiState.Loading)
        try {
            map.setStyle(Style.Builder().fromUri(LIBERTY_STYLE_URL)) { loadedStyle ->
                if (bridge.isDetached) return@setStyle
                loadedStyle.addSource(GeoJsonSource(SELECTION_SOURCE_ID))
                loadedStyle.addLayer(
                    CircleLayer(SELECTION_LAYER_ID, SELECTION_SOURCE_ID).withProperties(
                        PropertyFactory.circleColor(SELECTION_COLOR),
                        PropertyFactory.circleRadius(8f),
                        PropertyFactory.circleStrokeColor(SELECTION_STROKE_COLOR),
                        PropertyFactory.circleStrokeWidth(3f),
                    ),
                )
                bridge.styleLoaded = true
                style = loadedStyle
                currentOnLoadStateChange(UiState.Success(Unit))
            }
        } catch (error: Exception) {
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
            }
            // First position is applied without animation so the map opens where expected.
            map.cameraPosition = currentCamera.toCameraPosition()
            bridge.lastAppliedCamera = currentCamera
            map.addOnMapClickListener { latLng ->
                currentOnMapTap(GeoPoint.clamped(latLng.latitude, latLng.longitude))
                true
            }
            map.addOnCameraIdleListener {
                val reported = map.cameraPosition.toMapCameraStateOrNull()
                if (reported != null) {
                    bridge.lastAppliedCamera = reported
                    currentOnCameraIdle(reported)
                }
            }
            mapView.addOnDidFailLoadingMapListener { message ->
                bridge.styleLoadFailed = true
                currentOnLoadStateChange(UiState.Error(message.ifBlank { "The map style failed to load" }))
            }
            mapLibreMap = map
            loadStyle(map)
        }
    }

    // Apply camera changes that did not come from the map itself (controls, reset).
    LaunchedEffect(camera, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (bridge.isDetached) return@LaunchedEffect
        val applied = bridge.lastAppliedCamera
        if (applied != null && camera.matches(applied)) return@LaunchedEffect
        bridge.lastAppliedCamera = camera
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(camera.toCameraPosition()),
            CAMERA_ANIMATION_MS,
        )
    }

    // Retry re-applies the style on the existing map instead of recreating it.
    LaunchedEffect(retryToken) {
        if (retryToken == 0) return@LaunchedEffect
        mapLibreMap?.let { loadStyle(it) }
    }

    // Offline devices may never call back at all; surface a recoverable error.
    LaunchedEffect(retryToken, mapLibreMap) {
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

private fun GeoPoint?.toFeatureCollection(): FeatureCollection =
    if (this == null) {
        FeatureCollection.fromFeatures(emptyList())
    } else {
        FeatureCollection.fromFeatures(
            listOf(Feature.fromGeometry(Point.fromLngLat(longitude, latitude))),
        )
    }
