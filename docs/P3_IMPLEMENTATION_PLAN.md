# WanderLens — P3 Implementation Plan

**Phase:** P3 — Geospatial Services (Geocoding, Place Search, Details & Routing)
**Status:** PLAN ONLY — zero cost, Rp0 mandatory policy.
**Branch:** `feat/p3-geospatial-services`
**Baseline:** Finalized P2 on `main` at `cbbf9d5`.

---

## 1. Zero-Cost Policy Compliance & Provider Selection

All geospatial capabilities in WanderLens operate strictly at **Rp0** with **zero credit card requirement**.

### Selected Primary Provider: Geoapify Free Tier

| Capability | Geoapify Endpoint | Credit Cost | Quota Limit |
|---|---|---|---|
| Autocomplete & Search | `/v1/geocode/autocomplete?text=...&filter=circle:...&lang=id` | 1 credit | 3,000 credits/day, 5 req/sec |
| Reverse Geocoding | `/v1/geocode/reverse?lat=...&lon=...&lang=id` | 1 credit | 3,000 credits/day, 5 req/sec |
| Nearby POI Discovery | `/v2/places?categories=...&filter=circle:...&limit=20` | 1 credit | 3,000 credits/day, 5 req/sec |
| Place Details | `/v2/place-details?id=...` | 1 credit | 3,000 credits/day, 5 req/sec |
| Routing & Waypoints | `/v1/routing?waypoints=...&mode=drive|walk|bicycle` | 1 credit | 3,000 credits/day, 5 req/sec |

### Fallback Providers (Secondary Tier — also Rp0)

- **Photon / Nominatim (OSM)**: Backup for forward/reverse geocoding if Geoapify quota is exhausted (1 req/sec limit).
- **openrouteservice (ORS)**: Backup for routing if Geoapify routing quota is exhausted (2,000 req/day free API key).
- **Prohibited**: Google Places API, Mapbox Search API, or any provider requiring credit card / billing activation.

---

## 2. Target Package Layout

```
com.deradoesstuff.wanderlens/
├── domain/
│   ├── model/
│   │   ├── Place.kt                     [P3.1]
│   │   ├── PlaceCategory.kt             [P3.1]
│   │   ├── PlaceDetails.kt              [P3.4]
│   │   ├── RouteGeometry.kt             [P3.5]
│   │   └── TravelMode.kt                [P3.5]
│   └── repository/
│       ├── PlaceRepository.kt           [P3.1] Interface
│       └── RoutingRepository.kt         [P3.5] Interface
├── data/
│   ├── api/
│   │   ├── GeoapifyApi.kt               [P3.1] Retrofit / Ktor interface
│   │   └── dto/                         [P3.1] DTO response wrappers
│   ├── repository/
│   │   ├── GeoapifyPlaceRepository.kt   [P3.1]
│   │   └── GeoapifyRoutingRepository.kt [P3.5]
│   └── quota/
│       └── QuotaTracker.kt              [P3.7] Daily credit tracking & local cache
└── feature/
    └── explore/
        ├── ExploreScreen.kt              (modified — search row, POI chips, route layer)
        ├── ExploreViewModel.kt           (modified — search state, POI state, route state)
        └── SearchUiState.kt             [P3.2]
```

---

## 3. Architecture & Data Flow

```
+-------------------------------------------------------------------------------+
|                               ExploreViewModel                                |
|                                                                               |
|  - Debounces query (300 ms) via StateFlow                                     |
|  - Tracks SearchUiState, PoiUiState, RouteUiState                             |
|  - Handles quota exhaustion gracefully with cached / offline fallbacks        |
+-------------------------------------------------------------------------------+
       |                                                 |
       v                                                 v
+-------------------------------+               +-------------------------------+
|      PlaceRepository          |               |       RoutingRepository       |
|  (GeoapifyPlaceRepository)    |               |  (GeoapifyRoutingRepository)  |
+-------------------------------+               +-------------------------------+
       |                                                 |
       +-----------------------+-------------------------+
                               |
                               v
               +-------------------------------+
               |      GeoapifyApi Client       |
               |  - Key from local.properties  |
               |  - OkHttp Cache (5 MB)        |
               |  - QuotaTrackerInterceptor    |
               +-------------------------------+
```

---

## 4. Subphases

### P3.1 — Network Layer & Place Domain Models
- Define `Place`, `PlaceCategory` (`tourism`, `catering`, `accommodation`, `shopping`), and `PlaceDetails`.
- Define `PlaceRepository` and `GeoapifyApi` client using Retrofit + Kotlinx Serialization.
- Secure API key in `local.properties` as `GEOAPIFY_API_KEY`, exposed via `BuildConfig.GEOAPIFY_API_KEY`.
- **Unit Tests**: DTO parsing, Geoapify JSON response deserialisation, model mapping.

### P3.2 — Autocomplete Place Search & Debounce
- Wire `ExploreViewModel.updateQuery()` with 300 ms debounce and `filter=circle:lon,lat,radius` biased toward current viewport.
- Show live search result overlay list beneath the search bar.
- Tapping a result moves map camera to the target coordinate and drops a selection marker.
- **Unit Tests**: Search debouncing, query cancellation, empty result handling.

### P3.3 — Reverse Geocoding & Selected Coordinate Details
- Tapping the map triggers reverse geocoding to resolve street address, district, and city name.
- Surface resolved address in the Explore bottom sheet.
- **Unit Tests**: Coordinate to address formatting, offline fallback string.

### P3.4 — Nearby POI Discovery & Filter Chips
- Add horizontal category filter chips above sheet (`Food`, `Attractions`, `Stay`, `Shopping`).
- Fetch nearby POIs around current viewport/location (`/v2/places`) and render as clickable map symbols.
- Tapping a POI symbol opens its details card in the bottom sheet.
- **Unit Tests**: POI category filter mapping, GeoJSON feature generation.

### P3.5 — Point-to-Point & Multi-Waypoint Routing
- Calculate routes between user location and selected place (`/v1/routing`).
- Support travel modes: `Driving`, `Walking`, `Bicycle`.
- Render polyline on MapLibre map (`GeoJsonSource` + `LineLayer`).
- Display distance (km/m) and estimated duration (mins/hours) in the bottom sheet.
- **Unit Tests**: Polyline GeoJSON decoding, duration/distance formatting.

### P3.6 — Explore UI Integration & Interactive Sheet
- Connect route start action ("Get Directions") directly from selected place card.
- Expandable bottom sheet with place name, address, category badge, distance, directions button, and clear route button.
- Ensure all map controls, sheet height, and attribution stay unobstructed.

### P3.7 — Quota Tracker & Failure Resiliency
- Implement `QuotaTracker` in OkHttp interceptor: tracks daily request count (3,000 budget).
- When quota is reached or network is unavailable, show non-intrusive banner (`"Using offline search cache"`) and fall back to cached responses.
- **Unit Tests**: Quota tracking logic, HTTP 429 / offline fallback.

### P3.8 — Testing, Verification & Documentation
- Execute full unit test suite (target > 150 tests) and AGP lint (0 errors).
- Perform physical device smoke test on search, POI discovery, and polyline rendering.
- Create `docs/P3_FINAL_VERIFICATION_REPORT.md`.

---

## 5. Security & Quota Budgeting

1. **Key Protection**: `GEOAPIFY_API_KEY` is loaded from `local.properties` (git-ignored) or Gradle environment variable. Never embedded in tracked code.
2. **Key Restriction**: Configure Geoapify dashboard allowed HTTP Referers / Android Package Name `com.deradoesstuff.wanderlens`.
3. **Credit Budget**:
   - 3,000 credits/day / 110 credits/session = **27 full test sessions/day** at Rp0.
   - OkHttp 5 MB HTTP cache eliminates duplicate requests for identical place details or reverse geocodes within 1 hour.

---

## 6. Acceptance Criteria

- [ ] Search bar autocomplete responds with relevant Indonesian / global places as user types.
- [ ] Tapping a search result smoothly pans the map camera and drops a marker.
- [ ] Tapping the map resolves a human-readable address via reverse geocoding.
- [ ] Tapping a POI category chip displays nearby places on the map as clickable icons.
- [ ] Tapping "Get Directions" draws a polyline route on the map with distance and estimated time.
- [ ] Daily quota exhaustion or airplane mode triggers a graceful banner without crashing.
- [ ] Zero paid subscriptions or credit card requirements across all P3 services.
- [ ] `:app:assembleDebug`, `:app:testDebugUnitTest`, and `:app:lintDebug` pass with 0 errors.

---

## 7. Decisions Requiring Approval

1. **API Key Setup**: User must add `GEOAPIFY_API_KEY=your_free_key` to `local.properties` (free signup at geoapify.com, no credit card required).
2. **Network Client**: Use Retrofit 2.11 + OkHttp 4 + Kotlinx Serialization for P3 network layer.
