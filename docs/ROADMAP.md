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
Build and static checks verified through the Gradle Wrapper. Runtime behaviour is
still unverified (no device or emulator attached).
- [x] Gradle sync and debug build succeed (`:app:assembleDebug`, exit 0).
- [x] Unit tests and lint run (2/2 tests pass; lint 0 errors, 13 warnings).
- [ ] Launch on physical phone or emulator.
- [ ] All 5 tabs, profile and guide open; Back works.
- [ ] Light/dark theme and edge-to-edge layout work.
- [x] No permissions or real network requests during launch.
- [x] No secrets tracked by Git.

P2 technical plan: [P2_IMPLEMENTATION_PLAN.md](P2_IMPLEMENTATION_PLAN.md).
