# P4.7–P4.8 Final Verification — Android AI Integration

Status: **implemented and verified on a physical device.**
Scope: Planner AI assistant, backend client, DTOs, tests, docs.
No commit, push or merge. No P3 remediation, no Explore UI change, no P5+ work.

---

## 1. What was built

The Android app talks only to the local FastAPI backend. It never holds a Gemini or
Groq key and never chooses a provider.

```
PlannerScreen ── PlannerViewModel ── AiRepository ── BackendAiRepository ── Retrofit
                                   (domain)          (DTO + error mapping)   │
                                                                            ▼
                                                              /api/v1/health
                                                              /api/v1/ai/status
                                                              /api/v1/ai/chat
                                                              /api/v1/ai/grounded
```

### New files

| File | Purpose |
|---|---|
| `data/api/AiBackendApi.kt` | Retrofit contract for the four endpoints |
| `data/api/AiBackendDto.kt` | Wire DTOs mirroring the OpenAPI schema |
| `data/api/AiBackendEndpoints.kt` | Base-URL candidates, normalisation, loopback detection |
| `data/api/AiBackendClientFactory.kt` | OkHttp + kotlinx.serialization Retrofit builder |
| `data/repository/BackendAiRepository.kt` | DTO→domain mapping, typed errors, URL probing |
| `domain/repository/AiRepository.kt` | Framework-free backend interface |
| `domain/model/AiModels.kt` | `AiProvider`, `AiGrounding`, `GroundedAnswer`, `AiStatus`, `AiError` |
| `feature/planner/PlannerScreen.kt` | Chat UI, place/route cards, grounding chips |
| `feature/planner/PlannerViewModel.kt` | Conversation state, send/cancel/retry, consent |
| `feature/planner/PlannerUiState.kt` | UI state + derived flags |
| `res/xml/network_security_config.xml` | Release default: cleartext blocked |
| `src/debug/res/xml/network_security_config.xml` | Debug: cleartext to loopback only |

### Modified

`app/build.gradle.kts` (`AI_BACKEND_BASE_URL` BuildConfig field), `AndroidManifest.xml`
(network security config), `core/navigation/WanderLensApp.kt` (Planner route now hosts
`PlannerScreen`), `backend/app/schemas/grounded.py` (`PlaceReference.point`),
`backend/app/services/ai/orchestrator.py` (seed known places; remove model name from
source text), `docs/ROADMAP.md`, `README.md`, `AGENTS.md`, `backend/README.md`.

### Reuse

Retrofit, OkHttp, `RedactingLoggingInterceptor`, the existing `GeoPoint`/`PlaceCategory`/
`TravelMode` domain models, `FusedLocationProviderImpl`, the MVVM + `viewModelFactory`
pattern, and the Material 3 theme were all reused. **No new dependency was added.**

---

## 2. Backend connectivity

| Concern | Decision |
|---|---|
| Base URL | `BuildConfig.AI_BACKEND_BASE_URL` (Gradle property / `local.properties` / env `AI_BACKEND_BASE_URL`), else auto-probe |
| Probe order | configured → `http://10.0.2.2:8000/` (emulator) → `http://127.0.0.1:8000/` (physical, `adb reverse`) |
| Emulator | `10.0.2.2` is the host loopback |
| Physical device | `adb reverse tcp:8000 tcp:8000`, then `127.0.0.1` on-device |
| Cleartext HTTP | **debug only**, restricted to `10.0.2.2`, `127.0.0.1`, `localhost`; release blocks all |
| Credentials in APK | none — Gemini/Groq keys remain in `backend/.env` |
| Provider selection | entirely backend-controlled; the app only displays what it is told |

---

## 3. Behaviour

* **Conversation** — bounded to 10 turns on the wire (backend limit) and 100 messages in
  memory; error and blank turns are never replayed as context.
* **Cancellation** — `CancellationException` is never swallowed; the user turn is kept and
  a "Request cancelled." notice is shown.
* **Retry** — offered only for retryable failures. Quota exhaustion and invalid requests
  are terminal.
* **Location consent** — off by default. The provider is not even *collected* while off;
  the switch is explicit, and a missing fix degrades to sending without location plus a notice.
* **Grounding** — green "Verified with map data", amber "Partly verified", red
  "Unverified — no map data". Unverified answers are visually distinct rather than hidden.
* **Attribution** — place cards carry provider attribution (© OpenStreetMap contributors).
* **Provider names hidden** — no model or provider name is rendered anywhere. The status
  line reads "AI assistant ready"; the backend may route to any approved model without a
  UI change. `/ai/status` still returns `provider`/`model` for logs.
* **Failure states** — offline banner with Reconnect, quota-exhausted message without a
  Retry button, "both providers down" (`ai_providers_unavailable`) surfaced as unavailable.

---

## 4. Defects found by device testing (all fixed)

These were **not** caught by unit tests; they were found by running the app.

1. **Follow-up distance requests failed.** Asking "how far is that place on foot?" after a
   search was rejected with *"place id … has not been verified"*. The backend is stateless:
   the client echoed the place id but not its coordinates, so the route tool had no point to
   route to. Fixed by adding `PlaceReference.point` and seeding the executor with it.
   Verified live: `calculate_route=ok`, `dist=1366.0m`, `mode=walk`.
2. **`/ai/status` failed to parse → "AI status unavailable".** `limits` and `geospatial` mix
   numbers, strings and booleans; typing them as `Map<String, Long>` / `Map<String, String?>`
   threw and discarded the whole status. Fixed with `Map<String, JsonElement>` plus safe
   accessors. A verbatim-payload regression test now locks this.
3. **Model name still shown.** Hiding it in the UI was not enough — the backend embedded it in
   a source string (`generated by gemini-3.8-flash`). Removed at the source.
4. **`.env` had `AI_FALLBACK_ENABLED` twice** (`true` then `false`), silently disabling the
   fallback. Reported, not overwritten; the user corrected it.

### Environment issue (not a code defect)

`ANDROID_PREFS_ROOT` and `ANDROID_USER_HOME` were both set to the same path. AGP 9 refuses
to build in that state:

```
AndroidLocationsException: Several environment variables and/or system properties
contain different paths to the Android Preferences folder.
```

Workaround for this session: `.gradlew.bat` run with `ANDROID_PREFS_ROOT` unset.
**Permanent fix:** remove `ANDROID_PREFS_ROOT` from the system environment.

---

## 5. Test results

| Gate | Command | Result |
|---|---|---|
| Backend | `cd backend; .\.venv\Scripts\python.exe -m pytest` | ✅ **250 passed** |
| Android unit | `.\gradlew.bat :app:testDebugUnitTest` | ✅ **200 passed** |
| Build | `.\gradlew.bat :app:assembleDebug` | ✅ APK 60.83 MB |
| Lint | `.\gradlew.bat :app:lintDebug` | ✅ **0 errors**, 22 warnings (all pre-existing: dependency updates, `ModifierParameter` and `UseKtx` in P3 code) |

Android test coverage added (21 tests across 4 files):

| File | Covers |
|---|---|
| `AiBackendEndpointsTest` | URL candidates, ordering, normalisation, loopback detection |
| `AiDtoMappingTest` | Real payload parsing, provenance, clamping, unknown values, verbatim status payload |
| `BackendAiRepositoryTest` | Success/failure mapping, history bounding, location consent, cancellation, transport errors |
| `PlannerViewModelTest` | Conversation, fallback transparency, consent, cancel, retry, quota handling |

`MainDispatcherRule` was required: without it `viewModelScope` never runs in a JVM test, so
state assertions silently observed the initial state.

---

## 6. On-device verification

Device: `X8W4RWSSTCQCSWKJ` (Xiaomi M2101K7BNY), Android via USB.

| Check | Result |
|---|---|
| APK install + launch | ✅ |
| Backend connection through `adb reverse` | ✅ `GET /health`, `GET /ai/status` → 200 |
| Status line | ✅ "Backend online" · "AI assistant ready" |
| Grounded chat | ✅ `POST /ai/grounded` → 200, verified place cards |
| Grounding honesty (`hi`) | ✅ red "Unverified — no map data" |
| Location sharing toggle | ✅ on/off both exercised |
| Follow-up route | ✅ live-verified server-side (`1000 m`+ walking route) |
| Fallback transparency | ✅ previously observed `provider=groq fallback=true` |

Manual acceptance checklist: see §7. Items the user confirmed working: connection, status,
grounded search, place cards, grounding indicators, location toggle.

---

## 7. Manual acceptance checklist

**Backend**
- [ ] `cd backend; .\.venv\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000`
- [ ] `curl.exe -s http://127.0.0.1:8000/api/v1/health` → `"status":"ok"`
- [ ] `curl.exe -s http://127.0.0.1:8000/api/v1/ai/status` → `"status":"available"`, `"fallback_enabled":true`

**Device**
- [ ] `& "$env:ANDROID_HOME\platform-tools\adb.exe" reverse tcp:8000 tcp:8000`
- [ ] `& "$env:ANDROID_HOME\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk`
- [ ] Planner tab → "Backend online" · "AI assistant ready"

**Functional**
- [ ] `find cafes near me` → place cards, green "Verified with map data", OSM attribution
- [ ] `how far is the first one on foot?` → route card with routed **and** straight-line distance
- [ ] `hi` → red "Unverified — no map data", no invented geography
- [ ] Location switch off → "where am I" cannot resolve a position
- [ ] Location switch on → position resolves
- [ ] ✕ while loading → cancels, user turn kept, "Request cancelled."
- [ ] Backend stopped → red banner + offline dot + Reconnect
- [ ] Backend restarted → Reconnect returns to green
- [ ] **+** → conversation clears
- [ ] Long multi-line input → grows to 4 lines, Send reachable above keyboard
- [ ] Rotate mid-conversation → history survives

---

## 8. Trust boundary: `PlaceReference.point`

Adding coordinates to a place reference solved the follow-up route bug, but it opens a
trust question that must stay explicit.

### The boundary

| Data | Origin | Trust |
|---|---|---|
| `places[]` in a response | Geoapify tool result this request | **verified** |
| `route` | Geoapify routing API this request | **verified** (as a route) |
| `context.known_places[].point` | **The client** | **unverified** |
| `context.location` | **The client** | **user-supplied, not verified** |

### What is enforced

1. **Client places are marked `provider="client"`.** `VerifiedPlace.provider` is
   `Literal["geoapify", "client"]`; a validator forces the attribution string to
   *"Coordinates supplied by the client; not verified by the map provider."* so a client
   coordinate can never inherit the OpenStreetMap attribution.
2. **They are never reported as results.** Ids present in `context.known_places` are
   filtered out of `response.places`, so they cannot be counted as new verified data.
3. **They are never reported as a Geoapify source.** `_sources()` counts only
   `provider == "geoapify"` places; client places get a separate
   *"… place reference(s) reused from the app"* entry under the model provider.
4. **Routes built on them carry a warning.** When a route is produced and client-only ids
   were involved, the response includes *"This route starts or ends at a place whose
   coordinates were supplied by the app rather than re-verified by the map provider."*
5. **Bounds are enforced.** `GeoPoint` clamps latitude to ±90 and longitude to ±180 at the
   schema layer, so a nonsense coordinate is a 422, not a provider call.

A regression test (`test_client_supplied_coordinates_are_never_stamped_as_provider_data`)
asserts points 1–4.

### Remaining integrity risk (carry into P5)

> [!WARNING]
> **The route distance itself is still provider-computed from client-supplied endpoints.**
> A client that sends a fabricated coordinate gets a genuine Geoapify route to *that*
> fabricated point. The distance is real, but what it is a distance *to* is not verified.
>
> `grounding` stays `verified` for such a response, because the route genuinely was
> computed by the provider. The disclosure is therefore a **warning string, not a
> downgraded grounding status**. A client that ignores warnings can still present a
> guessed location as routed.

Secondary risks:

* **Payload trust.** `place_id` is echoed verbatim; nothing verifies it belonged to a
  previous provider result. A deterministic server-side cache/registry of issued place ids
  would remove this (not built — the backend is intentionally stateless).
* **`/ai/grounded` is unauthenticated** and loopback-only. Anything able to reach the port
  can present client coordinates as context. Do not expose the backend.

### Recommended P5 follow-up

Either keep a short-lived server-side record of place ids the backend actually issued (and
only accept those in `known_places.point`), or downgrade `grounding` to `partial` whenever a
route endpoint came from the client. The second is a one-line change to
`_grounding_status` and is the cheaper option.

---

## 9. Remaining limitations

1. **Place cards are not tappable.** Opening a verified place on the Explore map requires an
   Explore-screen change, which is outside this phase's boundaries (no Explore UI changes).
2. **Gemini structured/grounded success is still live-unverified** — its free daily quota is
   exhausted. The failure path is covered by the Groq fallback and was verified live.
3. **Gradle environment**: `ANDROID_PREFS_ROOT` must be unset (see §4).
4. **No single global request deadline.** Each provider call has its own timeout; a
   pathological tool loop is bounded by `max_tool_calls`/`max_tool_iterations` instead.
5. **First answer is slow** (10–20 s): a real provider round-trip plus Geoapify lookups.
6. Backend quota counters assume one process; two instances sharing one SQLite file are not
   a supported setup.
7. **P3 deferred defect: current-location place-details crash.** The user reproduced a
   crash when opening place details for the current location; it was confirmed manually and
   then rolled back, so it is **absent from this tree**. This defect is real and deferred —
   it was verified by user observation at runtime, which authoritative evidence outranks the
   absence of a `TODO` marker or a failing automated test. It is **not** remediated in P4 or
   P5.0–P5.3, and any P5 feature must avoid that path (Smart Explore deliberately focuses a
   place by its provider coordinates rather than opening details for the current location).
   Two P3 lint warnings also remain (`ModifierParameter` at `WanderLensMap.kt:104`, `UseKtx`
   at `ExploreScreen.kt:1351`) and are untouched.

---

## 10. Git

Branch `feat/p4-ai-foundation`. **Nothing committed, pushed or merged.**

New Android files under `app/src/main/java/com/deradoesstuff/wanderlens/`:
`data/api/AiBackendApi.kt`, `AiBackendDto.kt`, `AiBackendEndpoints.kt`,
`AiBackendClientFactory.kt`; `data/repository/BackendAiRepository.kt`;
`domain/repository/AiRepository.kt`; `domain/model/AiModels.kt`;
`feature/planner/PlannerScreen.kt`, `PlannerViewModel.kt`, `PlannerUiState.kt`;
`app/src/main/res/xml/network_security_config.xml`;
`app/src/debug/res/xml/network_security_config.xml`.

Tests: `AiBackendEndpointsTest.kt`, `AiDtoMappingTest.kt`, `BackendAiRepositoryTest.kt`,
`PlannerViewModelTest.kt`, `MainDispatcherRule.kt`.

Modified: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`,
`core/navigation/WanderLensApp.kt`, `backend/app/schemas/grounded.py`,
`backend/app/services/ai/orchestrator.py`, `backend/tests/test_orchestrator.py`,
`docs/ROADMAP.md`, `README.md`, `AGENTS.md`, `backend/README.md`.

No credential appears in any tracked file; `backend/.env` is untracked.
