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

## Deferred technical debt carried out of P3
- **P3 current-location place-details crash** — still reproducible; the project
  owner explicitly approved proceeding to P4 without fixing it. P3 runtime
  acceptance is therefore **not** recorded as fully passed. Investigate before
  the P5 Smart Explore work touches place details.

## Phase P4 — Backend & AI Foundation (P4.1–P4.6 IMPLEMENTED — AWAITING USER ACCEPTANCE)
- [x] **P4.1 Backend foundation** — modular FastAPI app in `backend/`, env
      configuration + `.env.example`, pinned dependencies, centralized request
      validation and error envelope, secret-safe logging, Pytest foundation.
- [x] **P4.2 Gemini integration** — official `google-genai` SDK, provider-independent
      AI contract, async calls, configurable timeout/output-token limits, bounded
      concurrency and request budget, missing-key/auth/quota/timeout/provider-error
      handling, no paid fallback, no Search/Maps grounding, `POST /api/v1/ai/chat`.
- [x] **P4.3 Structured AI output** — Pydantic request/response contracts, Gemini
      structured output, server-side schema registry and validation, safe
      malformed-output handling, model id + token-usage metadata, reusable
      structured-generation service, multimodal contracts prepared (endpoint
      deferred to P6).
- [x] **P4.4 Geospatial tool integration** — async Geoapify client (HTTPX),
      five allowlisted function-calling tools, Pydantic argument validation,
      bounded orchestration (5 calls / 3 rounds), per-endpoint credit accounting
      (500/day ceiling), graceful missing-credential handling.
- [x] **P4.5 Conversation context** — bounded client-supplied history (10 turns),
      explicit location sharing, preferences, known-place resolution by stable
      place id, stateless per-request isolation.
- [x] **P4.6 Prompt engineering & safety** — server-controlled templates, strict
      tool allowlisting, structured validation, bounded input/output,
      injection-resistant handling of provider metadata, no credential disclosure.
- [x] **P4 Multi-provider fallback** — Groq `openai/gpt-oss-120b` adapter (text,
      strict structured output, native function calling), capability-aware
      `ProviderRouter` with one switch per request and one transient retry,
      per-provider circuit breaker (3 failures / 300 s / single probe), SQLite
      provider+model quota persistence, `provider`/`fallback_used` API metadata.
      Live-verified: Groq text, structured output, grounded tool loop, and
      automatic Gemini→Groq fallback. 248 backend tests pass.
- [x] **Live Gemini text generation** — one successful real call on
      `gemini-3.8-flash` ("Borobudur Temple", 13/4/184 tokens).
- [x] **Live Geoapify verification** — reverse geocode, nearby places, routing and
      place-details all verified live against the real API.
- [ ] **Live Gemini structured-output / grounded tool-loop** — still blocked: the
      free daily quota for `gemini-3.8-flash` remains exhausted. The Gemini
      failure path is now covered by the Groq fallback, so this is no longer a
      functional blocker, only an unverified success path.
- [x] **P4.7 Android integration** — Retrofit/OkHttp/kotlinx.serialization client for the
      backend, DTOs generated from the real OpenAPI schema, typed errors, cancellation,
      configurable base URL with `10.0.2.2` / `adb reverse` auto-probe, and debug-only
      cleartext. Credentials stay backend-only; provider selection is server-controlled.
- [x] **P4.7 Planner AI assistant** — minimal grounded chat in the Planner tab: bounded
      conversation, cancellation, new conversation, connectivity status, opt-in location
      sharing, verified place cards with attribution, grounding/uncertainty chips, and
      route cards. Model and provider names are hidden from the UI.
- [x] **P4.8 Verification** — 250 backend tests, 200 Android unit tests, `assembleDebug`,
      `lintDebug` (0 errors), plus live on-device end-to-end verification.
- [x] **P5.0–P5.1 Travel intent** — structured `TravelIntent` where unstated constraints
      stay `null` and backend-filled defaults are declared in `assumptions`.
- [x] **P5.2 Smart Explore** — `POST /ai/recommendations`, typed recommendations with
      verified attributes separated from AI-inferred suitability, provider-only places,
      hallucinated ids dropped. Live-verified end to end.
- [x] **P5.3 Interactive recommendations** — View on map (routed through
      `focusExternalPlace` to avoid the deferred P3 crash path) and an in-memory
      `ItineraryDraft` with duplicate prevention and a 10-waypoint ceiling.
- [x] **P5.4–P5.5 Itinerary generation and multi-destination routing** —
      `POST /ai/itinerary`: the AI proposes order, activity and visit length only; route,
      distance and schedule are computed from Geoapify. MultiLineString segments are
      preserved, the origin hop is reported separately, conflicts are stated with numbers.
- [x] **P5.6 Trip editing and regeneration** — Trip surface with an editable draft, local
      schedule recomputation, route invalidation, explicit route refresh (`recalculate_only`,
      no model call) and failure-safe regeneration.
- [x] **P5.7 Unified active trip** — the generated plan is written into the draft
      (`TripActions.draftFrom`), so Trip and Discover share one ordered collection and the
      counter matches the plan. `addToTrip` appends; recalculation sends every active
      destination and never reorders or drops one; duplicates are refused; the 10-waypoint
      ceiling counts the origin on both sides (backend validator + Android capacity);
      `newTrip()`/`clearTrip()` behind confirm dialogs.
- [x] **P5.8 Time-constrained generation** — `explicit_minutes` reads a stated duration and
      beats the selected chip with disclosure; the ceiling is no longer a target
      (`_target_stop_count` + one over-fetch + `_fit_to_budget` trimming only unpinned
      trailing stops); round-robin category search; one `TripUiState.summary` snapshot so
      "Fits" requires a stated budget, complete routing, no conflict and the arithmetic.
- [x] **P5.7–P5.8 device acceptance** — user-confirmed passed on a physical device, including
      the active-trip fixes.
- [x] **P5.3–P5.6 device acceptance** — user-confirmed passed on a physical device. Automated
      `adb shell input` remains blocked by MIUI (`INJECT_EVENTS`); that is an automation
      limit, not a feature defect.

## Phase P5 — acceptance (USER-CONFIRMED)

The project owner confirmed on a physical device that the P5 Smart Explore and Adventure
Planner behaviour, including the P5.7–P5.8 active-trip and time-budget fixes, works as
documented. Recorded as an owner statement; no individual test-by-test evidence is
reproduced here. Carried out of P5:

- [x] Branch `feat/p5-smart-explore-planner` committed and pushed as
      `feat: implement AI smart explore and adventure planner`.
- [ ] **P3 current-location place-details crash** — still deferred by the owner; untouched.
      P5 routes around it (`focusExternalPlace` / `showItinerary`, never `selectPlace`).

P4 foundation report: [P4.1-P4.3_AI_FOUNDATION_REPORT.md](P4.1-P4.3_AI_FOUNDATION_REPORT.md).
P4 orchestration report: [P4.4-P4.6_AI_ORCHESTRATION_REPORT.md](P4.4-P4.6_AI_ORCHESTRATION_REPORT.md).
P4 multi-provider report: [P4_MULTI_PROVIDER_AI_REPORT.md](P4_MULTI_PROVIDER_AI_REPORT.md).
P4 final verification: [P4_FINAL_VERIFICATION_REPORT.md](P4_FINAL_VERIFICATION_REPORT.md).
P5 Smart Explore report: [P5.0-P5.3_SMART_EXPLORE_REPORT.md](P5.0-P5.3_SMART_EXPLORE_REPORT.md).
P5 itinerary report: [P5.4-P5.6_ITINERARY_REPORT.md](P5.4-P5.6_ITINERARY_REPORT.md).
P5 active-trip and time-budget report: [P5.7-P5.8_ACTIVE_TRIP_REPORT.md](P5.7-P5.8_ACTIVE_TRIP_REPORT.md).

## Phase P6 — Travel Lens (P6.0–P6.8 IMPLEMENTED — USER ACCEPTED)
- [x] **P6.1 Camera & gallery** — CameraX preview bound to the lifecycle, rear/front switching
      when available, flash when supported, single-image Photo Picker, preview with
      Retake/Discard/Analyze. Permission requested only when Lens opens; denial never blocks
      gallery selection; camera released whenever Lens is not visible.
- [x] **P6.2 Image processing & privacy** — off-main-thread EXIF orientation, longest edge
      capped at 2048 px, JPEG at quality 85 reduced until it fits 2 MiB, bounded decode via
      `inSampleSize`, metadata-free output, one temp file in app-private cache with cleanup.
- [x] **P6.3 Multimodal backend** — `POST /api/v1/ai/vision/analyze` (multipart), strict byte /
      MIME / decoded-format / pixel / bomb validation, server-side metadata strip, validated
      structured result, typed errors, shared deadline. Capability-aware routing: Gemini
      primary, `qwen/qwen3.8-27b` fallback; `gpt-oss-120b` can never receive an image.
- [x] **Initial analysis result UI** — thumbnail, detected type/name, description, visible
      observations, alternatives, extracted text (labelled as data), qualitative confidence,
      warnings, limitations; loading, cancellation, retryable errors, analyze another.
- [x] **P6.4 Landmark recognition** — mode-specific landmark block (name, alternatives,
      history, architecture, why it matters, visiting notes, uncertainty, limitations).
      Explicit, off-by-default location sharing. `POST /api/v1/ai/vision/landmark/match`
      resolves the AI name against Geoapify and returns provider records only; coordinates
      are tagged `provider` / `user_shared` / `none` and never come from the model.
      View on Map and Add to Trip reuse the Explore map and trip-draft contracts.
- [x] **P6.5 Local food discovery** — dish block with a deliberate split between visible and
      likely-but-unconfirmed ingredients. Never asserts allergens, halal status, dietary
      suitability or food safety. `POST /api/v1/ai/vision/restaurants` reuses Smart Explore;
      every item carries `serves_dish_confirmed = false` and a stated limitation.
- [x] **P6.6 Travel translation** — target-language choice, detected source language, original
      and translated text, travel explanations, explicit `unreadable` sections. Prices,
      currencies, names and numbers are preserved verbatim and never converted. Copy to
      clipboard action. Visible text stays untrusted data.
- [x] **P6.7 Visual Q&A** — `POST /api/v1/ai/vision/follow-up`, image re-sent per question so
      the backend stays stateless. History is the caller's own transcript, capped at 10 turns
      and 5 UI turns, cleared on new image, new analysis, discard or teardown. Explicit Send,
      cancellation, typed errors.
- [x] **P6.8 Contextual travel actions** — Analyze Another, Ask About Image, Copy Translation,
      Find Matching Place, View on Map, Add to Trip, Find Nearby Restaurants. Add to Trip
      appends through the existing draft action, so duplicate prevention and the 10-waypoint
      ceiling still apply. No Tour Guide or Save Discovery buttons exist (P7/P9).
- [x] **Error classification** — provider unavailable, quota or rate limit (with the provider's
      own retry interval), timeout, invalid image, invalid response, backend unreachable, each
      with actionable wording. The selected image survives recoverable failures.
- [x] **P6.0–P6.8 device acceptance** — the project owner confirmed overall P6 manual
      acceptance passed. Mode selection appearing after image capture is accepted behaviour.
      Documented limitations stand: landmark matching remains uncertain, and Gemini serving
      the vision path is unverified live (free daily quota exhausted).
- [x] **P7** — Tour Guide implemented and user-accepted.
- [ ] **P10** — integration, physical-device testing, documentation. Not started.

P6 Travel Lens report: [P6.0-P6.3_TRAVEL_LENS_REPORT.md](P6.0-P6.3_TRAVEL_LENS_REPORT.md).
P6 final verification report: [P6_FINAL_VERIFICATION_REPORT.md](P6_FINAL_VERIFICATION_REPORT.md).

## Phase P7 — Personal Tour Guide (P7.0–P7.8 USER ACCEPTED)
- [x] **P7.0–P7.2 Contextual guide backend** — `POST /api/v1/ai/guide/generate` and
      `POST /api/v1/ai/guide/follow-up`. Destination resolved through the map provider;
      an unresolved id is `claimed`, never stamped verified. History/culture are labelled AI
      explanation, never provider fact. Depth (short/standard/detailed), language and the
      five interests select server-controlled rule blocks. Model output is coerced and
      truncated, never rejected wholesale.
- [x] **P7.3 Audio guide** — Android native TextToSpeech only, on-device voice selection,
      asynchronous init, play/stop/restart/prev/next, pause + resume from section position,
      speed control, utterance progress, sentence-boundary chunking, audio focus, teardown
      release. A missing voice leaves the written guide usable. Replay never regenerates text.
      `TTS_SERVICE` query declared in the manifest.
- [x] **P7.4 Interactive Q&A** — destination-scoped, bounded to 10 messages, explicit Send,
      loading/cancel/retry, typed errors, cleared on a new destination. Reuses the router,
      deadline, circuit breaker and quotas.
- [x] **P7.5–P7.6 Itinerary & nearby** — the trip's ordered stops travel with the guide;
      explicit Previous/Next, "Stop N of M", visit length when present. No auto-visit by
      proximity. Discover Nearby is an explicit action over the Smart Explore pipeline.
      Location sharing is off by default.
- [x] **P7.7 Android integration** — reusable `TourGuideScreen` + `TourGuideViewModel`, no new
      bottom-navigation tab. Start actions from Explore, Lens (confirmed landmark) and Trip.
      Originating surface state preserved on Back.
- [x] **P7.8 device acceptance** — the project owner confirmed overall P7 manual acceptance
      passed on a physical device. Documented limitations stand: Gemini serving the guide path
      is unverified live (free daily quota exhausted; Groq fallback used).

P7 report: [P7_PERSONAL_TOUR_GUIDE_REPORT.md](P7_PERSONAL_TOUR_GUIDE_REPORT.md).

## Phase P8 — Adventure Mode (P8.0–P8.8 IMPLEMENTED — AWAITING USER ACCEPTANCE)
- [x] **P8.0 Quest domain & state machine** — `Quest`, `QuestObjective`, `QuestCategory`,
      `QuestDifficulty`, `QuestValidationType`, `QuestStatus`, `QuestEvidence`,
      `AdventureProfile`, `Achievement`. Transitions `AVAILABLE → ACTIVE → COMPLETED /
      ABANDONED` enforced under a mutex; max 5 active; duplicate acceptance, duplicate
      objective completion and duplicate XP all refused. In-memory repository behind an
      interface, ready for Room in P9.
- [x] **P8.1 AI quest generation** — `POST /api/v1/ai/quests/generate`, at most five quests
      with objectives, evidence type and estimated duration. **The model may name a place;
      only Geoapify may say where it is**: model coordinates are discarded, at most 5 provider
      searches per request, and an unresolved GPS objective is downgraded to `self_reported`
      and disclosed. XP is assigned by the app from difficulty, never by the model. No
      generation on GPS updates.
- [x] **P8.2 GPS check-in** — explicit action, local Haversine, 100 m radius, ±50 m accuracy,
      60 s fix age. Refusals carry distance and accuracy. Selected map pins are never
      evidence; no background tracking or location upload.
- [x] **P8.3 AI photo evidence** — `POST /api/v1/ai/quests/validate-photo` through the Travel
      Lens sanitiser and capability-based vision routing. `MATCH`/`NO_MATCH`/`UNCERTAIN`;
      only MATCH completes, UNCERTAIN permits retry. Explicit submission, no permanent storage,
      no identity, location or food-safety inference.
- [x] **P8.4–P8.5 XP, levels, achievements** — 50/100/150 XP, `1 + XP / 250`, six derived
      achievements, award-once inside the completion lock. Abandoned quests earn nothing.
      Self-reported objectives are labelled as such. Local personal rewards only.
- [x] **P8.6 Adventure dashboard** — profile, level and XP progress, counters, four tabs,
      category/difficulty filters, interest and location opt-in, quest detail with requirements
      shown before acceptance, objective-level actions, completion feedback. Explicit loading,
      empty, error and dismissal states; no fabricated quests or dead buttons.
- [x] **P8.7 Integration** — Map / Add to trip / Guide for provider-backed destinations only.
      Reuses `ExploreRequest`, the authoritative trip draft (duplicate prevention and the
      10-waypoint ceiling still apply) and `GuideRequest`. Opening a guide is never a visit.
- [x] **P8.8 verification (automated)** — backend `pytest` 398 passed; Android
      `testDebugUnitTest` 384 passed; `assembleDebug` and `lintDebug` (0 errors) pass.
      Live: quest generation returned provider-grounded destinations for a real search area,
      and a non-sensitive sample image was correctly `no_match` through the vision model.
      Live verification found and fixed two real defects: Gemini's schema rejected
      `exclusiveMinimum` (breaking every generation), and model-authored coordinates were
      accepted without provider resolution.
- [ ] **P8.8 device acceptance** — pending the project owner. Quest progress is in memory and
      is lost on process death until P9 persistence.

P8 report: [P8_ADVENTURE_MODE_REPORT.md](P8_ADVENTURE_MODE_REPORT.md).

## Phase P9 — Travel Collection (P9.0–P9.7 IMPLEMENTED — AWAITING USER ACCEPTANCE)
- [x] **P9.0 Room foundation** — Room 2.8.5 + KSP, one `WanderLensDatabase`, nine tables, schema
      exported, schema-versioned without destructive migration, all DAO access off the main
      thread, trip stops and quest rewards written transactionally.
- [x] **P9.1 Saved places** — save/unsave/list/search/notes, duplicate refused by primary key,
      Save action in Explore details, nothing saved automatically.
- [x] **P9.2 Saved itineraries** — the active trip autosaves with stops, origin, transport,
      visit durations, departure time, budget, route snapshot, grounding and stale flag.
      Resume restores the stored snapshot and never triggers AI or routing.
- [x] **P9.3 Quest persistence** — `RoomQuestRepository` replacing the in-memory one: same
      state machine, ceiling, GPS rules and evidence distinctions; XP awarded once by primary
      key inside the completion transaction; levels/achievements derived from stored records.
- [x] **P9.4 Discoveries** — save Lens analyses, landmarks, food, translations and guide text
      with provenance and qualitative confidence; no images, EXIF, audio or coordinate traces.
- [x] **P9.5 Journal** — local CRUD and search, offline; `ai_summary` stored separately so AI
      text can never overwrite the user's own words.
- [x] **P9.6 Trips dashboard** — real tabs for trips, places, discoveries, journal and adventure
      history, with search, empty states and confirmed deletions; the placeholder is gone.
- [x] **P9.7 integration** — one shared database behind every screen; a saved place updates the
      dashboard through Flow; a resumed trip restores the editable itinerary.
- [x] **P9.9 Traveler profile & collection** — device-local profile (name, bio, avatar,
      interests, language, transport) with statistics derived from real records and an explicit
      profile-only reset; Trips gains an **All** default feed over every collection record;
      AI journal summarisation finished with a server-controlled instruction, explicit consent
      and a summary stored separately from the user's text.
- [ ] **P9.8 device acceptance** — automated tests pass (422 Android, 404 backend), build and
      lint clean, and the database was confirmed to survive a force-stop on-device. Interactive
      save/restore acceptance is **BLOCKED** by the device's MIUI input-injection restriction and
      is left to the project owner.

P9 report: [P9_TRAVEL_COLLECTION_REPORT.md](P9_TRAVEL_COLLECTION_REPORT.md).

## Phase P10.1 — Authentication (IMPLEMENTED — AWAITING USER ACCEPTANCE)
- [x] **P10.1 backend accounts** — a separate SQLite database (`backend_auth.sqlite3`, git-ignored,
      versioned schema, explicit migrations, foreign keys, no auto-reset) holding `users`,
      `auth_sessions` and `auth_throttle`. Accounts are independent of the provider quota file.
- [x] **P10.1 auth API** — `register`, `login`, `logout`, `me`, `change-password` with typed
      models, the existing error envelope and OpenAPI docs. No hash is ever returned.
- [x] **P10.1 password and session security** — Argon2id (19 MiB, t=2, p=1, library salts),
      15–128 characters with no composition rules, a common-password denylist, no truncation,
      normalized emails, 32-byte opaque tokens stored only as SHA-256, 30-day absolute expiry,
      typed 429 throttling on both IP and email, a dummy verification path for unknown accounts.
- [x] **P10.1 protected AI routes** — every `/api/v1/ai/*` endpoint requires a valid session and
      answers 401 before any provider work. `/health` and the auth endpoints stay public.
- [x] **P10.1 Android auth client** — `AuthApi`/DTOs, `AuthRepository`, `SessionManager`,
      `TokenVault` (Android Keystore AES-256-GCM, app-private, backup-excluded), `AuthViewModel`,
      Login/Register/ChangePassword screens, and account settings on the Traveler Profile.
- [x] **P10.1 account-scoped storage** — `Workspace` keys the Room file, the DataStore file and
      the avatar directory to the immutable account UUID (never the email). Logout closes the
      database, clears the ViewModel store and cancels its jobs. The P9 guest workspace keeps its
      original file and profile names and is reachable via **Continue as Guest**.
- [x] **P10.1 profile defaults** — interests seed Discover/Quest chips, the preferred language is
      a request default, and the preferred transport still applies only to an untouched draft.
      An explicit selection always wins; no AI call is made on login or session restore.
- [ ] **P10.1 device acceptance** — automated tests pass (backend and Android), build and lint
      clean, live endpoints verified with disposable accounts. Interactive sign-in acceptance is
      left to the project owner (the MIUI build rejects shell input injection).

P10.1 report: [P10_1_AUTHENTICATION_REPORT.md](P10_1_AUTHENTICATION_REPORT.md).



