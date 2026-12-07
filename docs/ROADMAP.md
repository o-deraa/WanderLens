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
      Provider, permission/availability/staleness states.
- [ ] **P2.3 Map & location integration** — user marker, accuracy circle,
      Locate Me, follow mode.
- [ ] **P2.4 Device sensors** — rotation-vector compass with
      accelerometer/magnetometer fallback.
- [ ] **P2.5 Explore integration** — final map-first layout, compass and status
      banner placement.
- [ ] **P2.6 Testing & documentation** — full runtime matrix on emulator and
      physical device.

P2 technical plan: [P2_IMPLEMENTATION_PLAN.md](P2_IMPLEMENTATION_PLAN.md).
