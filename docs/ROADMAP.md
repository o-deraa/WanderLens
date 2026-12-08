# Roadmap
- P1: project foundation (this scaffold; local acceptance pending).
- P2: MapLibre, map style, location permission, GPS and compass. First deliverable: real map with user marker.
- P3: place search, details, routing. Select providers and check usage limits first.
- P4: backend and multimodal AI API, secrets server-side, response validation.
- P5: Smart Explore and itinerary.
- P6: CameraX and visual-to-place search.
- P7: grounded tour guide.
- P8: visit/photo quests with explicit validation.
- P9: Room/DataStore persistence (introduce earlier when needed).
- P10: integration, physical-device testing and documentation.

## P1 acceptance
Build and static checks verified through the Gradle Wrapper. Runtime behaviour was
confirmed by the project owner on a physical Android device after P2.1.
- [x] Gradle sync and debug build succeed (`:app:assembleDebug`, exit 0).
- [x] Unit tests and lint run (2/2 tests pass; lint 0 errors, 13 warnings).
- [x] Launch on physical phone or emulator.
- [x] All 5 tabs, profile and guide open; Back works.
- [x] Light/dark theme and edge-to-edge layout work.
- [x] No runtime permission requests at launch (`INTERNET` is install-time only).
- [x] No secrets tracked by Git.

## P2 acceptance
Subphase status — see [P2.1_MAP_FOUNDATION_REPORT.md](P2.1_MAP_FOUNDATION_REPORT.md)
and [P2.2-P2.3_LOCATION_REPORT.md](P2.2-P2.3_LOCATION_REPORT.md).

- [x] **P2.1 Map foundation** — real MapLibre map on OpenFreeMap Liberty,
      gestures, selection marker, camera controls, loading/error/retry,
      attribution. Build, tests, lint pass; 15 runtime checks confirmed on a
      physical device. Airplane-mode retry still unverified.
- [ ] **P2.2 Location foundation** — foreground permissions, Fused Location
      Provider, permission/availability/staleness states. Implemented and
      unit-tested; runtime checks pending.
- [ ] **P2.3 Map & location integration** — user marker, accuracy circle,
      Locate Me, follow mode. Implemented and unit-tested; runtime checks
      pending.
- [x] **P2.3.1 Map layer switcher** — Default (OpenFreeMap Liberty) and
      Satellite (MapTiler) behind a pure `MapStyle` enum; style re-applied on
      the same `MapView` with stale-callback protection, camera/pin/GPS/follow
      preserved, per-provider attribution, key-gated Satellite with graceful
      fallback. Build, tests, lint pass; both layers verified on device.
- [x] **P2.3.2 Explore UI remediation** — map-first layout: floating search bar,
      upper-right Layers/Reset North cluster, separate Locate Me, collapsible
      bottom sheet with measured height, attribution chip pinned to the map.
      Verified on device (1080×2400 @ 440 dpi); small-screen, landscape and
      large-font passes still manual.
- [x] **P2.4 Device sensors** — rotation-vector compass with
      accelerometer/magnetometer fallback, unit-circle smoothing, display
      rotation remapping, true/magnetic north declination, directional heading
      cone on user dot, custom compass control and 3 camera modes (Free Explore,
      Follow Location, Follow Heading). 125 unit tests pass, verified on physical device.
- [x] **P2.5 Explore integration** — final map-first layout, compass, copyright links, mode styling, and status banner placement.
- [x] **P2.6 Testing & documentation** — full automated test suite (125 tests pass), 0 lint errors, verified on physical device.

## Phase P3 — Geospatial Services (IMPLEMENTED — AWAITING USER ACCEPTANCE)
- [x] **P3.0 Technical planning** — zero-cost policy compliance, Geoapify Free tier evaluation (3,000 credits/day), architecture design.
- [x] **P3.1 Network & geocoding foundation** — Retrofit/OkHttp layer, DTOs, domain models, `QuotaTracker` (2,500 daily budget), `GeoapifyPlaceRepository`.
- [x] **P3.2 Place search & autocomplete** — debounced (350 ms) search query flow, floating autocomplete overlay, reverse geocoding on map tap, unit tests.
- [x] **P3.3 Nearby POI discovery** — category filter chips and POI discovery (`/v2/places`).
- [x] **P3.4 Place details** — detailed place card view and place details retrieval (`/v2/place-details`).
- [x] **P3.5 Point-to-point routing** — route calculation and polyline rendering (`/v1/routing`, MultiLineString support).
- [x] **P3.6 Multi-destination routing** — waypoint list management and multi-stop travel mode routing.
- [x] **P3.7 Quota resiliency & error handling** — bounded retries for HTTP 502/503/504, OkHttp cache, missing-key degradation.
- [x] **P3.8 Testing & documentation** — full automated test suite (136 tests pass), 0 lint errors, final verification report.

P3 technical plan: [P3_IMPLEMENTATION_PLAN.md](P3_IMPLEMENTATION_PLAN.md).
P3.1-P3.2 report: [P3.1-P3.2_GEOCODING_SEARCH_REPORT.md](P3.1-P3.2_GEOCODING_SEARCH_REPORT.md).
P3.3-P3.4 report: [P3.3-P3.4_NEARBY_PLACE_DETAILS_REPORT.md](P3.3-P3.4_NEARBY_PLACE_DETAILS_REPORT.md).
P3.5-P3.6 report: [P3.5-P3.6_ROUTING_REPORT.md](P3.5-P3.6_ROUTING_REPORT.md).
P3 final verification report: [P3_FINAL_VERIFICATION_REPORT.md](P3_FINAL_VERIFICATION_REPORT.md).
