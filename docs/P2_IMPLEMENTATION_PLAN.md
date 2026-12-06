# WanderLens — P2 Implementation Plan

**Phase:** P2 — Maps, GPS & Device Sensors
**Status:** PLAN ONLY — no P2 code or dependencies exist in the repository yet.
**Branch (when implementation starts):** `feat/p2-maps-location-sensors`
**Baseline:** P1 foundation at `main` after `fix/p1-foundation` is merged.

> [!IMPORTANT]
> Nothing in this document has been implemented. MapLibre and Play Services
> Location are **not** in `gradle/libs.versions.toml`. No permissions are declared
> in the manifest. This is a plan for review, not a status report.

---

## 0. Settled decisions

| ID | Decision | Value |
|---|---|---|
| D01 | Map SDK | MapLibre Native Android |
| D02 | Map provider | OpenFreeMap |
| D03 | Initial style | Liberty — `https://tiles.openfreemap.org/styles/liberty` |
| D04 | Integration | `MapView` inside Compose `AndroidView`, explicit lifecycle |
| D05 | Location provider | Google Play Services Fused Location Provider |
| D06 | Device orientation | `TYPE_ROTATION_VECTOR`, with accelerometer + magnetometer fallback |
| D07 | Architecture | Keep MVVM + ViewModel + StateFlow + Compose; add repositories/platform abstractions incrementally |
| D08 | Dependencies | Continue using `gradle/libs.versions.toml` |
| D09 | DI | Manual wiring; **no Hilt** |
| D10 | Fallback region | Surabaya, Indonesia — never presented as the user's location |
| D11 | Tracking scope | Foreground only; **no** `ACCESS_BACKGROUND_LOCATION` |
| D12 | Git workflow | Dedicated feature branch; no auto-merge/push |

---

## 1. Technical research findings

### 1.1 MapLibre Native Android

| Item | Finding | Confidence |
|---|---|---|
| Coordinates | `org.maplibre.gl:android-sdk` (Maven Central) | High |
| Current stable | **13.8.0** (preview line: `2026.11.2-globe`) | High — from published repository metadata |
| Repository | Already reachable: `settings.gradle.kts` declares `mavenCentral()` | High — verified in this project |
| `minSdk` support | 13.x supports API 21+; project's `minSdk 26` is safely above | Medium — must be confirmed by the first P2.1 build |
| Compatibility with AGP 9.3.3 / compileSdk 36 | **Unverified.** No MapLibre build has been attempted in this project | Low — this is the single biggest open technical risk |
| Initialisation | `MapLibre.getInstance(context)` must run before a `MapView` is inflated | High |
| API key | Not required for OpenFreeMap | High |
| XML namespace | MapLibre keeps the legacy `mapbox_` attribute prefix for backwards compatibility | Medium |

**Lifecycle contract.** `MapView` is a `FrameLayout` subclass and is *not*
lifecycle-aware. The host must forward:

```
onCreate(savedState)  →  onStart()  →  onResume()  →  onPause()  →  onStop()
                      →  onSaveInstanceState(outState)  →  onLowMemory()  →  onDestroy()
```

`onCreate` must precede `getMapAsync`. `onDestroy` is mandatory — omitting it
leaks the native peer and render thread. `onSaveInstanceState` preserves camera
position and style across configuration change and process death.

**Compose bridging.** Because the map lives inside a Navigation Compose
destination, forwarding from `MainActivity` would be wrong — the map must only be
alive while the Explore destination is on screen. The bridge must therefore be
inside the composable, using `DisposableEffect` + `LifecycleEventObserver` bound
to `LocalLifecycleOwner`, plus `rememberSaveable`-carried state for
`onSaveInstanceState`.

> [!NOTE]
> A first-party Compose wrapper (`org.maplibre.compose:maplibre-compose`) exists.
> Decision D04 selects the manual `AndroidView` route. Revisit only if the manual
> bridge proves incompatible.

### 1.2 OpenFreeMap

| Item | Finding |
|---|---|
| Styles offered | Positron, Bright, Liberty, Dark, Fiord, 3D |
| Style URL | `https://tiles.openfreemap.org/styles/liberty` (per D03) |
| API key / registration | **None.** No user database, no cookies, no keys |
| Rate limits | Public instance: no limit on map views/requests. Offline downloads must be ≤ 3,000 tiles, ≤ 50 MB, ≤ 4 parallel requests, and carry a unique User-Agent identifying the app |
| Attribution | **Required.** Text: `OpenFreeMap © OpenMapTiles Data from OpenStreetMap`. MapLibre adds the attribution control automatically; the app must not hide or cover it |
| Risk | A free public instance has no SLA. Acceptable for development and a student project; revisit before public release |

**Implication for P2:** attribution must remain visible at all times — including in
full-screen map mode and when a bottom sheet is expanded. The plan puts the
attribution control in a position that survives overlay composables.

### 1.3 Fused Location Provider

| Item | Finding |
|---|---|
| Coordinates | `com.google.android.gms:play-services-location` |
| Current stable | **21.4.0** |
| Permissions | `ACCESS_COARSE_LOCATION` (always declare) + `ACCESS_FINE_LOCATION` (only if precise is genuinely beneficial). Both are runtime permissions on API 26+ |
| Approximate-only grant | If the user grants approximate, the app receives coarse locations even when `ACCESS_FINE_LOCATION` is declared. **The app must still work** |
| Background | `ACCESS_BACKGROUND_LOCATION` is **not** used (D11). Foreground-only access is sufficient because the activity is visible |
| Updates API | `requestLocationUpdates(LocationRequest, LocationCallback, Looper)` / `removeLocationUpdates(LocationCallback)` |
| Provider availability | Must be checked — Play Services can be missing or outdated, and device location can be switched off |

Design consequence: the app must model **four** distinct failure states —
permission denied, permission permanently denied, location services disabled, and
Play Services unavailable — and none of them may block manual map exploration.

### 1.4 Sensors

| Item | Finding |
|---|---|
| Preferred sensor | `Sensor.TYPE_ROTATION_VECTOR` — already fused, low power, gives a quaternion via `getRotationMatrixFromVector` |
| Deriving heading | `SensorManager.getRotationMatrixFromVector` → `getOrientation` → `values[0]` (azimuth, radians) |
| Screen rotation | Must remap with `SensorManager.remapCoordinateSystem` using `Display.getRotation()` (`ROTATION_0/90/180/270`), otherwise the compass is wrong in landscape |
| Fallback | `TYPE_ACCELEROMETER` + `TYPE_MAGNETIC_FIELD` → `getRotationMatrix` → `getOrientation` |
| No sensors at all | Heading must be reported as unavailable; no crash, no fake value |
| Magnetic vs. true north | `getOrientation` returns **magnetic** north. True north requires declination from `GeomagneticField(lat, lon, alt, millis).declination`. P2 ships magnetic heading, with declination applied only once a real location is known — and the UI must label which one it shows |
| Lifecycle | Register in `ON_START`/`ON_RESUME`, unregister in `ON_STOP`/`ON_PAUSE`. Sensor listeners at `SENSOR_DELAY_UI` are sufficient for a compass |

### 1.5 Recommended dependency additions (for P2.1 / P2.2 only)

```toml
[versions]
maplibre = "13.8.0"
playServicesLocation = "21.4.0"

[libraries]
maplibre-android = { module = "org.maplibre.gl:android-sdk", version.ref = "maplibre" }
play-services-location = { module = "com.google.android.gms:play-services-location", version.ref = "playServicesLocation" }
```

> [!WARNING]
> Version 13.8.0 is the current stable per published metadata, but **it has not
> been resolved by this project's build**. P2.1 must treat the first successful
> `assembleDebug` with MapLibre as the compatibility proof. If 13.8.0 fails
> against AGP 9.3.3 / compileSdk 36, fall back to the newest 12.x/13.x release that
> resolves, and record the outcome — do not silently upgrade the rest of the stack.

---

## 2. Target package layout

Only packages with real content are created. No empty placeholder packages.

```
com.deradoesstuff.wanderlens/
├── core/
│   ├── common/UiState.kt                    (existing — reused)
│   ├── designsystem/                        (existing)
│   ├── navigation/                          (existing)
│   ├── permissions/
│   │   └── LocationPermissionState.kt       [P2.2]
│   ├── map/
│   │   ├── MapCameraState.kt                [P2.1]
│   │   └── WanderLensMap.kt                 [P2.1]  AndroidView + lifecycle bridge
│   ├── location/
│   │   └── LocationProvider.kt              [P2.2]  interface
│   └── sensor/
│       ├── HeadingProvider.kt               [P2.4]  interface
│       └── HeadingSource.kt                 [P2.4]  availability enum
├── domain/model/
│   ├── GeoPoint.kt                          [P2.1]
│   ├── UserLocation.kt                      [P2.2]
│   ├── Heading.kt                           [P2.4]
│   └── FallbackRegion.kt                    [P2.1]  Surabaya constant
├── data/
│   ├── location/FusedLocationProviderImpl.kt [P2.2]
│   └── sensor/RotationVectorHeadingProvider.kt [P2.4]
└── feature/explore/
    ├── ExploreScreen.kt                     (modified)
    ├── ExploreViewModel.kt                  (modified)
    └── ExploreUiState.kt                    [P2.5]
```

Rationale: `core/*` holds pure contracts and Compose glue; `data/*` holds Android
platform implementations; `domain/model` holds framework-free types. This keeps
`ExploreViewModel` free of `android.location.Location` and `MapView`.

---

## 3. State separation (mandatory)

The single most important correctness rule of P2. These are **five different
things** and must never be conflated:

| Concept | Type | Source | May be shown as "you are here"? |
|---|---|---|---|
| Actual device location | `UserLocation?` | Fused Location Provider | **Yes**, when fresh and permitted |
| Fallback region | `FallbackRegion` (Surabaya) | Constant | **No** — it is a starting camera position |
| Selected coordinate | `GeoPoint?` | User tap / long-press | No — it is a pin |
| Map camera position | `MapCameraState` | Gestures, Locate Me | No — it is a viewport |
| Device heading | `Heading` | Rotation Vector | It is a *direction*, not a position |
| GPS bearing | `Float?` on `UserLocation` | `Location.bearing` | No — it is movement direction, not where the phone points |

The compass must display **device heading**, not `Location.bearing`. The location
marker must only render for a real fix, never for the fallback region.

---

## 4. Subphases

---

### P2.1 — Map Foundation

**1. Objectives**
- Render a real OpenFreeMap Liberty map on the Explore screen.
- Own map lifecycle correctly inside a Compose navigation destination.
- Support pan/zoom/rotate gestures and a selected-coordinate marker.
- Handle loading and error states without crashing.
- Keep OpenFreeMap attribution permanently visible.

**2. Dependencies**
- `org.maplibre.gl:android-sdk:13.8.0` (to be validated).
- `INTERNET` permission.
- No location dependency yet.

**3. Files to create**
- `domain/model/GeoPoint.kt`
- `domain/model/FallbackRegion.kt` (Surabaya: `-7.2575, 112.7521`, zoom ≈ 12)
- `core/map/MapCameraState.kt`
- `core/map/WanderLensMap.kt`

**4. Files to modify**
- `gradle/libs.versions.toml` — add `maplibre` version + library.
- `app/build.gradle.kts` — `implementation(libs.maplibre.android)`.
- `app/src/main/AndroidManifest.xml` — add `<uses-permission android:name="android.permission.INTERNET" />`.
- `feature/explore/ExploreScreen.kt` — replace the static "map workspace" card.
- `feature/explore/ExploreViewModel.kt` — hold `MapCameraState` + selected point.

**5. Proposed models and interfaces**

```kotlin
data class GeoPoint(val latitude: Double, val longitude: Double)

object FallbackRegion {
    val SURABAYA = GeoPoint(-7.2575, 112.7521)
    const val DEFAULT_ZOOM = 12.0
}

data class MapCameraState(
    val target: GeoPoint,
    val zoom: Double,
    val bearing: Double = 0.0,
    val tilt: Double = 0.0,
)

@Composable
fun WanderLensMap(
    camera: MapCameraState,
    selectedPoint: GeoPoint?,
    onCameraIdle: (MapCameraState) -> Unit,
    onMapTap: (GeoPoint) -> Unit,
    onLoadStateChange: (UiState<Unit>) -> Unit,
    modifier: Modifier = Modifier,
)
```

**6. Implementation approach**
- `WanderLensMap` creates the `MapView` inside `remember { }` guarded by
  `LocalContext`, then hosts it with `AndroidView(factory = { mapView })`.
- `MapLibre.getInstance(context)` is called once, before the `MapView` is created
  (in the `factory`, or in `MainActivity.onCreate`).
- A `DisposableEffect(lifecycleOwner)` registers a `LifecycleEventObserver` that
  forwards `onStart/onResume/onPause/onStop` and calls `mapView.onDestroy()` in
  `onDispose()`. `onCreate(savedState)` runs in the factory.
- `onSaveInstanceState` / restore: keep a `Bundle` in `rememberSaveable` and pass
  it to `onCreate`; write it back in `onSaveInstanceState`. Because Compose
  destinations are recreated, the camera target/zoom is *also* stored in the
  ViewModel — the `Bundle` is best-effort, the ViewModel is authoritative.
- Style loading: `map.setStyle(Style.Builder().fromUri(LIBERTY_STYLE_URL))`, then
  `addOnStyleLoadedListener` → publish `UiState.Success`; add
  `addOnMapLoadErrorListener` → publish `UiState.Error`.
- Camera: `map.animateCamera(CameraUpdateFactory.newCameraPosition(...))` driven
  by the `camera` parameter, guarded by a `lastAppliedCamera` field so
  recomposition does not re-animate.
- Selected point: a `SymbolLayer` or `CircleLayer` in a GeoJSON source; simplest
  correct option is a single-feature `GeoJsonSource` updated on change.
- Tap: `addOnMapClickListener` → convert `LatLng` to `GeoPoint` → `onMapTap`.
- Attribution: MapLibre's built-in attribution view is left enabled and never
  covered by overlays. If a bottom sheet is added later, it must not obscure it.
- `MapView` is never stored in the ViewModel and never held in a `remember` that
  outlives the composable.

**7. Acceptance criteria**
- Explore shows a real Liberty map centred on Surabaya when no location exists.
- Pan/zoom/rotate gestures work.
- Tapping the map drops/moves a marker and reports the coordinate.
- Rotating the device does not reset the camera to Surabaya.
- Navigating away from Explore and back does not leak or blank the map.
- Airplane mode → visible error state, no crash, no ANR.
- Attribution is readable at all times.
- `:app:assembleDebug` and `:app:lintDebug` still pass.

**8. Testing strategy**
- Unit: `GeoPoint`/`MapCameraState` equality and clamping; fallback constants.
- Manual: gestures, rotation, navigation round-trip, airplane mode, dark theme.
- Lint must show no new errors.

**9. Risks**
- MapLibre 13.8.0 may not resolve/compile against AGP 9.3.3 → highest risk; fall
  back to the newest resolving version and record it.
- `AndroidView` factory being called twice → double `MapLibre.getInstance` is
  harmless, double `MapView` creation is not. Guard with a single `remember`.
- Forgetting `mapView.onDestroy()` → native leak.
- Style URL fetch failure must not present as a permanently blank surface.

**10. Dependencies on previous subphases**
- None (first P2 subphase). Requires merged P1 remediation.

---

### P2.2 — Location Foundation

**1. Objectives**
- Obtain a real device location via Fused Location Provider.
- Request foreground location permissions correctly, including denial paths.
- Expose accuracy, timestamp, and provider status as state.
- Handle "location disabled" and "Play Services unavailable".

**2. Dependencies**
- `com.google.android.gms:play-services-location:21.4.0`.
- `ACCESS_COARSE_LOCATION` + `ACCESS_FINE_LOCATION` in the manifest.
- P2.1 merged (so a map exists to display it on).

**3. Files to create**
- `domain/model/UserLocation.kt`
- `core/location/LocationProvider.kt`
- `core/permissions/LocationPermissionState.kt`
- `data/location/FusedLocationProviderImpl.kt`

**4. Files to modify**
- `gradle/libs.versions.toml`, `app/build.gradle.kts`.
- `AndroidManifest.xml` — the two location permissions.
- `feature/explore/ExploreViewModel.kt` — own `locationState`.

**5. Proposed models and interfaces**

```kotlin
data class UserLocation(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val bearingDegrees: Float?,      // GPS movement bearing, NOT device heading
    val timestampMillis: Long,
)

sealed interface LocationAvailability {
    data object Available : LocationAvailability
    data object ServicesDisabled : LocationAvailability
    data object PlayServicesUnavailable : LocationAvailability
}

interface LocationProvider {
    fun availability(): LocationAvailability
    fun locationUpdates(): Flow<UserLocation>   // cold; cancelled = updates removed
}

sealed interface LocationPermissionState {
    data object Unknown : LocationPermissionState
    data object GrantedPrecise : LocationPermissionState
    data object GrantedApproximate : LocationPermissionState
    data object Denied : LocationPermissionState
    data object DeniedPermanently : LocationPermissionState
}
```

**6. Implementation approach**
- Permission request via `rememberLauncherForActivityResult(RequestMultiplePermissions)`.
  Request coarse + fine together; interpret the result:
  both granted → precise, only coarse → approximate, neither → denied. Distinguish
  "permanently denied" using `shouldShowRequestPermissionRationale` after a denial.
- `FusedLocationProviderImpl` wraps `FusedLocationProviderClient` and exposes a
  `callbackFlow`: `awaitClose { client.removeLocationUpdates(callback) }`. This
  makes "stop updates" a natural consequence of collection cancellation.
- `LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)` with a
  minimum-update interval around 2 s. Not aggressive enough to drain the battery,
  fast enough for a walking compass app.
- `getLastLocation()` first for an instant fix, then live updates.
- ViewModel collects in `viewModelScope`, exposing `StateFlow<UiState<UserLocation>>`.
- **Denial must not block anything.** Map remains fully explorable; a dismissible
  banner explains why there is no blue dot, with a "Open settings" action only for
  permanently-denied.
- Never log coordinates.

**7. Acceptance criteria**
- First launch shows a permission rationale before the system dialog.
- Grant precise → marker appears at the real position with an accuracy circle.
- Grant approximate → marker appears with a visibly larger accuracy circle, and
  the UI does not claim precision it does not have.
- Deny → map still works; no crash; no repeated dialogs.
- Deny permanently → "Open settings" path works.
- Location toggled off system-wide → `ServicesDisabled` state, map still works.
- Updates stop when Explore leaves composition (verified via Logcat).

**8. Testing strategy**
- Unit: permission-state mapping from a permissions map (pure function, testable).
- Manual: all four denial paths on an emulator with a mocked location.
- Manual: emulator with Play Services disabled.

**9. Risks**
- Play Services missing on AOSP emulator images → must not crash.
- `SecurityException` if a request races a revoked permission → wrap in try/catch.
- Approximate grants are often mistaken for precise in UI copy.
- Battery drain from an overly aggressive `LocationRequest`.

**10. Dependencies on previous subphases**
- P2.1 (map host must exist). Location state is otherwise independent.

---

### P2.3 — Map and Location Integration

**1. Objectives**
- Show the user on the map with an accuracy indicator.
- Provide a "Locate Me" control and a follow mode.
- Keep manual exploration possible while following.
- Keep selected-coordinate state independent of user location.

**2. Dependencies**
- P2.1 + P2.2.

**3. Files to create**
- `core/map/MapOverlayState.kt` (or extend `MapCameraState`).

**4. Files to modify**
- `core/map/WanderLensMap.kt` — user-location source/layer, accuracy circle.
- `feature/explore/ExploreScreen.kt` — Locate Me FAB, follow toggle.
- `feature/explore/ExploreViewModel.kt` — `followMode: StateFlow<Boolean>`.

**5. Proposed models and interfaces**

```kotlin
data class MapOverlayState(
    val userLocation: UserLocation? = null,
    val selectedPoint: GeoPoint? = null,
    val isFollowing: Boolean = false,
)
```

**6. Implementation approach**
- Two GeoJSON sources: `user-location` (Point) and `user-accuracy` (Polygon circle
  generated from `accuracyMeters`).
- `isFollowing = true` → camera animates to each new fix. Any user gesture sets
  `isFollowing = false` (MapLibre gesture listener) so the map does not fight the
  user.
- "Locate Me" re-enables follow and recentres once.
- If there is no fix, "Locate Me" is disabled with a tooltip explaining why — it
  must never recentre onto the Surabaya fallback as if it were the user.
- Accuracy circle radius derived from `accuracyMeters` via metres→degrees at the
  current latitude.

**7. Acceptance criteria**
- Blue dot tracks movement in follow mode.
- Panning the map exits follow mode without a jump-back.
- Accuracy circle scales with reported accuracy.
- With no fix, no dot is drawn and Locate Me is disabled.
- Selected-point marker and user dot can coexist and are visually distinct.

**8. Testing strategy**
- Emulator: route playback with changing coordinates.
- Manual: toggle follow, pan away, re-centre.
- Unit: metres→degrees conversion; accuracy-circle radius sanity bounds.

**9. Risks**
- Follow mode fighting gestures → jitter. Mitigated by gesture-driven opt-out.
- Accuracy circle at very high accuracy becoming invisible; clamp the minimum.
- Rendering the dot for a stale fix after a long background → add a staleness
  threshold and dim/omit the dot beyond it.

**10. Dependencies on previous subphases**
- P2.1, P2.2.

---

### P2.4 — Device Sensors

**1. Objectives**
- Report device heading from the rotation vector.
- Fall back to accelerometer + magnetometer when the rotation vector is absent.
- Handle screen rotation correctly.
- Register/unregister listeners with the lifecycle.
- Degrade gracefully when no sensor exists.

**2. Dependencies**
- No new dependencies (framework `SensorManager`).
- P2.2 helpful but not required (declination needs a position).

**3. Files to create**
- `domain/model/Heading.kt`
- `core/sensor/HeadingProvider.kt`
- `core/sensor/HeadingSource.kt`
- `data/sensor/RotationVectorHeadingProvider.kt`

**4. Files to modify**
- `feature/explore/ExploreViewModel.kt` — `headingState`.
- `feature/explore/ExploreScreen.kt` — compass control.

**5. Proposed models and interfaces**

```kotlin
data class Heading(
    val degreesFromNorth: Float,   // 0..360
    val isTrueNorth: Boolean,      // false = magnetic
    val source: HeadingSource,
)

enum class HeadingSource { ROTATION_VECTOR, ACCELEROMETER_MAGNETOMETER, UNAVAILABLE }

interface HeadingProvider {
    fun isAvailable(): Boolean
    fun headings(): Flow<Heading>   // cold; cancelled = listener unregistered
}
```

**6. Implementation approach**
- Prefer `TYPE_ROTATION_VECTOR`; else `TYPE_ACCELEROMETER` +
  `TYPE_MAGNETIC_FIELD`; else report `UNAVAILABLE`.
- `SensorManager.getRotationMatrixFromVector(...)` → `remapCoordinateSystem`
  using the current display rotation → `getOrientation` → `values[0]`.
- Normalise to `0..360`; smooth with a short low-pass filter (circular mean) so the
  needle does not jitter.
- Declination: when a real `UserLocation` exists, apply
  `GeomagneticField(...).declination` and set `isTrueNorth = true`; otherwise
  report magnetic with `isTrueNorth = false` and label it in the UI.
- Listener lifetime: `callbackFlow` + `awaitClose { sensorManager.unregisterListener(...) }`,
  collected with `repeatOnLifecycle(Lifecycle.State.STARTED)`.
- Emulators without a magnetometer → `UNAVAILABLE`, compass control disabled with
  a "sensor unavailable" label.

**7. Acceptance criteria**
- Compass needle follows physical rotation on a real device.
- Correct in portrait and landscape (remapping verified by rotating the device).
- No listener left registered after leaving Explore (verified via Logcat).
- Emulator without sensors → no crash, compass clearly disabled.
- Magnetic vs. true north is labelled correctly.

**8. Testing strategy**
- Manual on a physical device (emulators cannot validate a magnetometer).
- Unit: angle normalisation, circular smoothing, remap selection by display rotation.
- Manual: rotate screen in all four rotations.

**9. Risks**
- Magnetic interference indoors → drifting needle. Mitigate with smoothing and an
  accuracy hint; do not over-promise.
- Emulators report no useful heading → must be treated as `UNAVAILABLE`.
- Applying declination with a stale location produces a wrong "true north" claim.
- Sensor listeners leaking across configuration changes.

**10. Dependencies on previous subphases**
- Independent of P2.3; needs P2.2 only for declination.

---

### P2.5 — Explore Screen Integration

**1. Objectives**
- Replace the map placeholder with a map-first Explore experience.
- Surface location status, compass, and loading/error states.
- Preserve existing navigation and theme behaviour.

**2. Dependencies**
- P2.1–P2.4.

**3. Files to create**
- `feature/explore/ExploreUiState.kt`

**4. Files to modify**
- `feature/explore/ExploreScreen.kt` — map-first layout.
- `feature/explore/ExploreViewModel.kt` — combine map/location/heading state.
- `core/navigation/WanderLensApp.kt` — only if the top bar must shrink for the map.

**5. Proposed models and interfaces**

```kotlin
data class ExploreUiState(
    val camera: MapCameraState = MapCameraState(FallbackRegion.SURABAYA, FallbackRegion.DEFAULT_ZOOM),
    val selectedPoint: GeoPoint? = null,
    val userLocation: UserLocation? = null,
    val locationPermission: LocationPermissionState = LocationPermissionState.Unknown,
    val locationAvailability: LocationAvailability = LocationAvailability.Available,
    val heading: Heading? = null,
    val mapLoad: UiState<Unit> = UiState.Loading,
    val isFollowing: Boolean = false,
)
```

**6. Implementation approach**
- Map fills the content area; existing search field and action buttons become a
  compact overlay or a collapsible sheet — decided at implementation time so the
  P1 buttons ("Open AI Planner", "Open Tour Guide") keep working.
- Compass control: small circular indicator, top-right, below the top bar.
- Location banner: only when permission is not granted or services are disabled.
- Errors: `UiState.Error` renders an inline retry card over the map, never a
  full-screen replacement (the map must stay usable).
- The existing `OutlinedTextField` and both action buttons are preserved; nothing
  from P1 navigation is removed.

**7. Acceptance criteria**
- Explore is map-first; search and both P1 buttons still reachable.
- Loading → map appears; failure → retry card, no crash.
- Compass and Locate Me coexist without overlap at any supported size.
- Bottom navigation and top bar behave exactly as in P1.
- Light and dark themes both readable over the map.

**8. Testing strategy**
- Manual across phone portrait/landscape.
- Verify no regression in the 5 tabs / Profile / Guide / Back flows.
- Lint: no new errors.

**9. Risks**
- Overlay controls obscuring attribution → explicit layout check.
- Map stealing vertical space from the search field on small screens.
- Compose recomposition causing repeated camera animations.

**10. Dependencies on previous subphases**
- P2.1–P2.4.

---

### P2.6 — Testing and Documentation

**1. Objectives**
- Establish real test coverage for P2 logic.
- Verify build, lint, and runtime behaviour.
- Update documentation with evidence.

**2. Dependencies**
- P2.1–P2.5.

**3. Files to create**
- `app/src/test/.../GeoPointTest.kt`
- `app/src/test/.../MapCameraStateTest.kt`
- `app/src/test/.../LocationPermissionStateTest.kt`
- `app/src/test/.../HeadingNormalisationTest.kt`
- `app/src/test/.../AccuracyCircleTest.kt`

**4. Files to modify**
- `README.md`, `docs/ROADMAP.md`, `docs/P1_AUDIT_REPORT.md` (P2 addendum).

**5. Proposed models and interfaces**
- None new; tests target the pure functions introduced above. Any logic that is
  hard to test is a signal to extract it out of the Android layer.

**6. Implementation approach**
- Only pure logic is unit-tested on the JVM (no Robolectric, no instrumented tests
  in P2 — keeps the toolchain simple).
- Manual device matrix: one emulator (API 36) + one physical device.
- Permission matrix exercised via `adb shell pm revoke/grant`.

**7. Acceptance criteria**
- All P2 unit tests pass.
- `:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug` all pass.
- Runtime checklist from P2.1–P2.5 completed on both emulator and device.
- Documentation states exactly what was verified and what was not.

**8. Testing strategy**
- JVM unit tests for pure logic.
- Manual runtime matrix.
- `adb shell dumpsys location` to confirm updates stop when not needed.

**9. Risks**
- Claiming verification that was not performed — must be avoided explicitly, per
  `AGENTS.md`.
- Emulator-only testing missing real magnetometer behaviour.

**10. Dependencies on previous subphases**
- All of P2.1–P2.5.

---

## 5. Cross-cutting rules

1. **No `MapView` or `Context`-bound view in a ViewModel.** Ever.
2. **No `Activity` reference in a ViewModel.**
3. **Lifecycle-bound everything.** Map, location, and sensors are all tied to the
   composable's `LifecycleOwner`, not the process.
4. **Fallback ≠ location.** Surabaya is a camera start position and must be labelled
   as such wherever it could be mistaken for a fix.
5. **Attribution always visible.**
6. **No coordinate logging, no coordinate persistence** in P2.
7. **Permission denial degrades, never blocks.**
8. **Missing sensors degrade, never crash.**
9. **Foreground only.** No background service, no `ACCESS_BACKGROUND_LOCATION`.
10. **No new dependencies beyond the two planned.** No Hilt, no Retrofit, no Room.

---

## 6. Verification plan for the whole phase

| Check | Command / method | Expected |
|---|---|---|
| Build | `.\gradlew.bat :app:assembleDebug` | PASS |
| Unit tests | `.\gradlew.bat :app:testDebugUnitTest` | PASS, all P2 tests green |
| Lint | `.\gradlew.bat :app:lintDebug` | 0 errors |
| Runtime — emulator | API 36 AVD, mocked route | All P2.1–P2.5 criteria |
| Runtime — device | Physical Android phone | Compass, GPS, gestures, battery |
| Permission matrix | `adb shell pm revoke/grant` | Four states handled |
| Lifecycle | Logcat + `dumpsys location` | No leaked listeners/updates |

---

## 7. Explicitly out of scope for P2

- Place search, geocoding, reverse geocoding (P3).
- Routing / directions (P3).
- Any backend, AI, or LLM call (P4–P7).
- Camera / CameraX (P6).
- Persistence of any location data (P9).
- Background location or a foreground location service (not planned).
- Offline map downloads (OpenFreeMap allows them, but not in P2).
- Custom map styling beyond Liberty.
- Hilt, Room, Retrofit, or any DI/network framework.

---

## 8. Open items for user approval

1. **MapLibre 13.8.0 vs. a pinned older version.** Approve attempting 13.8.0 first,
   with a documented fallback if it does not resolve against AGP 9.3.3.
2. **Explore layout direction.** Map-first with the P1 search field and two buttons
   as an overlay, versus a collapsible bottom sheet. This changes P2.5's shape.
3. **OpenFreeMap long-term viability.** Acceptable for P2/development; confirm
   before any public release.
