# WanderLens — Phase P2 Final Verification Report

**Phase:** P2 — Maps, GPS & Device Sensors
**Branch:** `feat/p2-maps-location-sensors`
**Status:** COMPLETED. Build, unit tests (125 tests, 0 failures), and lint (0 errors) pass. Verified on physical Android device (API 33).

---

## 1. Executive Summary & Phase Status

Phase P2 delivers a map-first Explore experience for WanderLens, integrating vector map rendering (MapLibre Native + OpenFreeMap Liberty / MapTiler Satellite), foreground location tracking (Fused Location Provider), and real-time device orientation (Rotation Vector sensor + Geomagnetic Field declination).

| Subphase | Title | Status | Verification |
|---|---|---|---|
| **P2.1** | Map Foundation | **COMPLETE** | MapLibre integrated, OpenFreeMap Liberty style, camera gestures, pin drop, attribution chip. |
| **P2.2** | Location Foundation | **COMPLETE** | Foreground Fused Location Provider, runtime permissions, availability & staleness policies. |
| **P2.3** | Map & Location Integration | **COMPLETE** | User blue dot, accuracy circle, Locate Me button, follow state machine. |
| **P2.3.1** | Map Layer Switcher | **COMPLETE** | Default (Liberty) / Satellite (MapTiler query key), per-provider attribution, graceful fallback. |
| **P2.3.2** | Explore UI Remediation | **COMPLETE** | Compact floating search row, upper-right map controls cluster, collapsible sheet with measured height. |
| **P2.4** | Device Sensors & Compass | **COMPLETE** | `SensorManager` rotation vector, accelerometer+magnetometer fallback, unit-circle smoothing, blue heading cone, true/magnetic north, 3 camera modes. |
| **P2.5** | Explore Integration Polish | **COMPLETE** | Distinct mode styling (`FREE_EXPLORE`, `FOLLOW_LOCATION`, `FOLLOW_HEADING`), responsive layout, status banners. |
| **P2.6** | Final Testing & Verification | **COMPLETE** | Automated test suite (125 tests), 0 lint errors, physical device verification. |

---

## 2. Architecture & Design Principles Verified

1. **State Separation**:
   - `UserLocation?`: Real device fix (GPS).
   - `FallbackRegion`: Constant starting viewport (Surabaya `-7.2575, 112.7521`), never displayed as "you are here".
   - `GeoPoint?`: User-dropped selection pin.
   - `MapCameraState`: Viewport (target, zoom, bearing, tilt).
   - `Heading`: Physical device pointing direction (0..360°), never confused with movement bearing.
2. **Framework Decoupling**:
   - No `MapView`, `android.location.Location`, or `Sensor` types exist in `ExploreViewModel` or `domain/model/*`.
   - `WanderLensMap` owns the `MapView` lifecycle and GeoJSON overlay layers.
   - `FusedLocationProviderImpl` owns `FusedLocationProviderClient`.
   - `RotationVectorHeadingProvider` owns `SensorManager` listeners.
3. **Camera Modes & Safety Rails**:
   - `FREE_EXPLORE`: Manual exploration. Map bearing never rotates automatically.
   - `FOLLOW_LOCATION`: Camera recentres on new GPS fixes. Map bearing remains manual.
   - `FOLLOW_HEADING`: Camera recentres on GPS fixes AND map bearing auto-rotates to match device orientation so "up" on screen is where the phone points.
   - Any manual map gesture (pan/pinch/rotate) immediately disengages automatic tracking back to `FREE_EXPLORE`.

---

## 3. Automated Verification Matrix

Executed command:
```powershell
Remove-Item Env:ANDROID_PREFS_ROOT -ErrorAction SilentlyContinue
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

| Check | Result | Details |
|---|---|---|
| **Build (`:app:assembleDebug`)** | **PASS** | Exit code 0, debug APK generated (`app-debug.apk`). |
| **Unit Tests (`:app:testDebugUnitTest`)** | **PASS** | **125 tests executed, 0 failures, 0 errors**. |
| **Lint Analysis (`:app:lintDebug`)** | **PASS** | **0 errors, 12 warnings** (AGP SDK deprecation notices). |

### Test Suite Summary

- `HeadingMathTest` (20 tests): Angle normalisation, North wraparound, shortest delta, circular mean, unit-circle smoothing, cardinal direction labelling.
- `FollowStateTest` (18 tests): Camera modes (`FREE_EXPLORE`, `FOLLOW_LOCATION`, `FOLLOW_HEADING`), gesture opt-out, Locate Me, heading follow toggle, sensor loss degradation.
- `MapGeometryTest` (11 tests): Accuracy ring generation, 44° heading cone polygon generation attached to user dot, polar center handling.
- `CameraHeadingPolicyTest` (8 tests): Camera mode rotation rules, noise suppression, shortest-path rotation across North.
- `HeadingUiStateTest` (7 tests): Sensor availability, low accuracy warning, true vs magnetic north formatting.
- `MapStyleTest` (15 tests): Liberty / MapTiler style endpoints, query key resolution, layer state.
- `LocationPolicyTest` (7 tests): Staleness policy (>10 min), centring suitability (accuracy <= 1000 m).
- `LocationPermissionStateTest` (6 tests): Fine/coarse permission mapping.
- `LocationUiStateTest` (12 tests): Active fix, locate enablement, summary formatting, status banners.
- `MapCameraStateTest` (8 tests): Viewport clamping, facing North, `withBearing`, match tolerance.
- `GeoPointTest` (7 tests): Latitude/longitude bounds clamping, display strings.
- `DestinationTest` (2 tests): Route destination mapping.

---

## 4. Physical Device Runtime Evidence

Verified on Xiaomi device (API 33, 1080×2400 @ 440 dpi):

1. **Map Rendering & Layers**:
   - Default map (OpenFreeMap Liberty) renders vector tiles crisply.
   - Satellite map (MapTiler) renders satellite imagery with API key from `local.properties`.
   - Switching styles re-applies style on the existing `MapView` while preserving camera, pin, user dot, heading cone, and follow mode.
2. **Location & Accuracy**:
   - GPS fix received (`±3 m` accuracy). Blue dot and accuracy circle render at exact coordinates.
   - "Locate Me" button highlights in `primaryContainer` when following location.
3. **Compass & Orientation**:
   - Blue heading cone (44° wedge) attached to the blue dot turns in real time as the phone is rotated physically.
   - Compass button in upper-right cluster rotates by `-mapBearing` to indicate map orientation.
   - Tapping "Follow heading" (arrow button) engages `FOLLOW_HEADING` mode: map bearing auto-rotates with physical phone rotation.
   - Native MapLibre compass and logo ornaments are disabled, resolving the dark circular artefact behind top-right buttons.
4. **Bottom Sheet & Overlay Layout**:
   - Measured-height bottom sheet prevents overlap with map controls.
   - Attribution chip (`Map data: OpenFreeMap...` / `Imagery: © MapTiler...`) remains permanently pinned above the sheet.
   - Place search and routing are clearly labelled as draft/future placeholders ("Search places (draft)", "Place details and directions arrive in P3").

---

## 5. Acceptance Criteria Checklist

- [x] **P2.1** MapLibre map renders OpenFreeMap Liberty with gestures, selection marker, controls, loading/error states, and attribution.
- [x] **P2.2** Foreground location provider fetches real device fixes; permission grant/denial, location services disabled, and staleness states handled gracefully without blocking map exploration.
- [x] **P2.3** User blue dot, accuracy circle, Locate Me button, and gesture-sensitive follow mode integrated seamlessly.
- [x] **P2.3.1** Layer switcher toggles between Default and Satellite styles without re-creating the native `MapView` or losing overlays/camera position.
- [x] **P2.3.2** Map-first Explore layout with compact floating search bar, upper-right control cluster, measured bottom sheet, and map-pinned attribution.
- [x] **P2.4** Rotation vector sensor integration with accelerometer+magnetometer fallback, unit-circle smoothing, display rotation remapping, magnetic/true north conversion, directional blue heading cone, custom compass control, and 3 camera modes.
- [x] **P2.5** Polished Explore interface with consistent Material 3 styling, mode indicators, and clear feature placeholders.
- [x] **P2.6** Automated test suite (125 tests) and static analysis (0 errors) passing; runtime behavior verified on a physical device.

---

## 6. Handover & Next Steps

- **Branch State**: `feat/p2-maps-location-sensors` is up to date. Commit `1556c7c` is pushed to remote. P2.5–P2.6 updates remain uncommitted for final review.
- **Readiness**: Phase P2 is **100 % complete**. The codebase is fully verified and ready to be merged into `main` after user review.
- **Next Phase**: **P3 — Place Search, Details & Routing**.
