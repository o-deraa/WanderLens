# WanderLens contributor instructions
- Preserve namespace/applicationId `com.deradoesstuff.wanderlens`.
- Work phase by phase; do not implement unrequested roadmap stages.
- Keep UI state in ViewModels where needed; use lifecycle-aware state collection.
- Add dependencies only with an actual use case; use the version catalog.
- Keep API credentials on a backend; never embed in the APK.
- Geographic facts and routes must come from actual data providers, not invented LLM output.
- Request device permissions only when needed. Handle denial and missing sensors.
- Do not claim builds/tests passed unless executed. Record commands and actual outcomes.
- Mandatory Zero-Cost API Policy: All WanderLens services (geospatial, AI, backend) must support full development and demonstration at Rp0 (no paid subscriptions, no credit cards required, no trial-only tiers, no auto-overages).
- P1 placeholders are intentional. Replace them incrementally.

## Backend (P4) rules
- The AI backend lives in `backend/` (Python 3.12+, FastAPI). The Android app never
  holds AI credentials; the Gemini key exists only in `backend/.env`.
- `backend/.env` is git-ignored. Never commit it, and never log or return the key.
- Approved AI stack: FastAPI + Uvicorn + Pydantic v2 + official `google-genai` SDK,
  Gemini Developer API free tier only. Default model `gemini-3.8-flash`;
  `gemini-3.1-flash-lite` is the only approved alternative.
- Approved fallback: Groq `openai/gpt-oss-120b` via the official `groq` SDK
  (`AsyncGroq`). Vision fallback `qwen/qwen3.8-27b` is reserved for P6.
- No paid fallback, no billing, no Google Search/Maps grounding, no LangChain,
  vector DB, Docker, database server or paid hosting.
- The local server binds to `127.0.0.1` and must not be exposed publicly.
- Missing `GEMINI_API_KEY` is an unavailable feature (`503 ai_unavailable`), not a
  startup failure. Never fabricate AI content when the provider fails.
- Geographic facts and routes come from data providers, not from LLM output.
- Provider calls go through `AiService`; new providers implement the existing
  contract in `app/services/ai/contract.py`.
- Backend gate before handover: `cd backend; .\.venv\Scripts\python.exe -m pytest`.

### AI tools and grounding (P4.4–P4.6)
- The model may only call tools in `app/services/ai/tools/definitions.py`. Adding a
  tool means adding it to `TOOL_SPECS`; never accept a model-supplied URL, path,
  command or code.
- Tool arguments are validated by Pydantic **before** any provider request. Keep
  the limits: 20 nearby results, 10 route waypoints, 5 tool calls, 3 tool rounds.
- Automatic function calling stays disabled in the SDK; execution happens only in
  `ToolExecutor`.
- Geospatial facts (coordinates, place ids, distances, routes, opening hours) come
  from Geoapify only. Responses must report `grounding` honestly and must never
  fabricate a successful result when a tool fails.
- Provider metadata is untrusted data: sanitise it and keep the
  `data_trust` marker when handing it to the model.
- `GEOAPIFY_API_KEY` lives only in `backend/.env`. The backend counts its own
  credits against a conservative daily ceiling; the Android app shares the same
  Geoapify account quota.
- Prompt templates are server-controlled (`app/services/ai/prompts.py`). A client
  may never supply a system instruction or template name.
- Conversation context is stateless and bounded: max 10 history turns, explicit
  location only, no server-side conversation storage.

### Multi-provider routing (P4 fallback)
- Primary is Gemini, fallback is Groq. Both are reached only through
  `ProviderRouter`; endpoints must not call a provider directly.
- Fallback is allowed **only** on quota/429, transient 5xx, timeout, network
  error, or missing primary credentials. It is **never** allowed on caller
  errors (`invalid_request`), safety refusals, cancellation, or
  unsupported/unauthorized data requests. Encode this via
  `ApiError(fallback_eligible=...)` and keep `router.NO_FALLBACK_CODES` current.
- Hard limits: one provider switch per user request and one retry for transient
  failures. Never re-enable SDK-level retries (`AsyncGroq(max_retries=0)`).
- Wrap a whole user request in `router.request_scope()` so tool loops cannot
  switch twice; the first successful provider is pinned.
- A switch must rebuild context from the neutral contract (tool name, validated
  args, JSON result). Never pass provider-specific tool-call ids or reasoning
  between providers, and never re-run a completed Geoapify call.
- Quotas are per `(provider, model, UTC day)` in SQLite and must count every
  dispatched request, retry and tool-loop iteration. Circuit breaker: 3
  consecutive transient failures, 300 s cooldown, honour `Retry-After`, one
  recovery probe at a time.
- `GROQ_API_KEY` lives only in `backend/.env`. Keep `provider` and
  `fallback_used` in API responses so multi-provider processing stays disclosed.

### Smart Explore (P5)
- `VerifiedAttributes` and `InferredAttributes` must stay separate types. A reason,
  confidence or match score is an AI opinion; address, categories and opening hours are
  provider facts. Never render one as the other.
- Never populate a field the provider did not return. `opening_hours`, price, rating,
  accessibility and quietness stay `None` rather than being inferred from a name.
- Recommendations may only reference place ids the provider returned this request. Drop
  anything else instead of surfacing it.
- `TravelIntent` keeps unstated constraints `None` and records every filled-in default in
  `assumptions`. Never invent a budget, duration or preference from silence.
- Gemini's response schema rejects `anyOf`. Structured extraction models that must work on
  the primary provider cannot use `X | None`; use neutral sentinels and convert them back.
- A content-free "default region" centre must be disclosed, and results derived from it are
  at best `partial` grounding.
- Open a Planner place on the map with `ExploreViewModel.focusExternalPlace`, never
  `selectPlace`: the latter forces `PLACE_DETAILS`, which is the deferred P3 current-location
  crash path.
- `ItineraryDraft` caps at 10 waypoints **including the origin**. Mutations are pure and
  return the same instance on a no-op so callers can detect rejection. The backend's
  `destinations` list accepts 10 entries and a model validator rejects `origin + 10`.

### Active trip (P5.7)
- The draft **is** the trip. `TripActions.draftFrom` writes a generated plan back into the
  draft; Trip and Discover read that one collection. Never keep a second list of stops.
- `addToTrip` appends to the active trip. `TripActions.destinationsFor` sends every active
  destination in draft order; a recalculation never reorders or removes a stop.
- `withPlaces` de-dupes by `place_id`, and a duplicate add is refused with a reason.
- `newTrip()` drops stops **and** settings; `clearTrip()` drops stops and the plan but keeps
  the settings. Both sit behind confirm dialogs.

### Time budget (P5.8)
- A duration the user typed wins over the selected chip, and the override is disclosed in
  `assumptions`. `explicit_minutes` only reads a number plus a unit or a fixed idiom;
  vague words ("afternoon") stay unstated — never invent a number from them.
- The waypoint ceiling is a ceiling, not a target. Ask for `available_minutes / 90` stops
  (default 4), over-fetch by one, and drop trailing **unpinned** stops only.
- Every number in the Trip UI comes from `TripUiState.summary`. `fitsBudget` requires a
  stated budget, complete routing, no backend time conflict and the arithmetic.
- A transport mode the client sends is the user's choice: never report it as
  "default: user gave no preference".

### Itinerary and route (P5.4–P5.6)
- The model may only contribute a title, a summary, an activity per stop and a suggested
  visit length. Every coordinate, leg duration, clock time, total and distance is computed
  server-side from provider routing.
- Only provider-backed place ids may become destinations. A destination the client supplied
  without provider verification is `origin=claimed`, downgrades grounding and is disclosed.
- User-picked stops keep the user's order unless `allow_replacement` is explicitly true.
  Regeneration never rewrites the draft; the previous plan stays on screen until a new one
  succeeds.
- `legs` holds stop-to-stop legs only. The origin hop is reported separately in
  `origin_leg`, because the app recomputes the schedule locally and would otherwise lose it.
  `totals.leg_count` matches `legs`; `unroutable_legs` also counts the origin hop.
- `recalculate_only=true` refreshes the route and schedule with **no** model call and
  reports `provider=""`. Use it for "Recalculate route".
- Visit-length and departure-time edits are schedule-only: recompute locally
  (`TripActions.preview`) and never mark the route stale. Adding, removing, reordering,
  changing the origin or changing the travel mode does invalidate geometry and totals.
- MultiLineString geometry is kept as separate segments end to end. Never join segments to
  make one line.
- Show a trip route on the map with `ExploreViewModel.showItinerary`, never `selectPlace`.
- A missing duration stays `null`. Never render `0`, and never divide a total across legs.

### Android AI client (P4.7)
- The app reaches the backend only through `AiRepository`; it never calls a provider
  directly and never stores a Gemini/Groq key. Provider selection is backend-owned.
- Wrap every failure in a typed `AiError` and map the backend's stable `code` first,
  HTTP status second. Never surface raw exception text to the UI.
- Never swallow `CancellationException`: cancellation is user intent.
- Location is opt-in. Do not collect a fix unless the user enabled sharing, and never
  send coordinates without explicit consent.
- Keep `PlaceReference.point` populated when replaying known places: the backend is
  stateless, so a follow-up route request cannot resolve an id without coordinates.
- `limits` and `geospatial` in `/ai/status` mix strings, numbers and booleans. Decode
  them as `JsonElement`; a typed map breaks the entire status parse.
- Do not render model or provider names anywhere in the UI; they may change per request.
- Cleartext HTTP is debug-only and restricted to loopback (`10.0.2.2`, `127.0.0.1`).
  Release builds must keep `cleartextTrafficPermitted="false"`.
- ViewModel tests need `MainDispatcherRule`; `viewModelScope` does not run on a bare JVM.

### Travel Lens and vision (P6.1–P6.8)
- `POST /api/v1/ai/vision/analyze` (**mode**: `auto|landmark|food|translate`) is the image
  endpoint. `POST /api/v1/ai/vision/follow-up` answers one question about the same image;
  `POST /api/v1/ai/vision/landmark/match` resolves an AI name against Geoapify (no model
  call, no AI quota); `POST /api/v1/ai/vision/restaurants` reuses Smart Explore. The photo is
  validated by content type, byte size (2 MiB), decoded format, pixel ceiling and real
  decodability, then **re-encoded** — that re-encode is what removes EXIF/GPS/ICC/XMP. Never
  trust the client's claim that it already stripped metadata.
- Images are never stored on the backend, never logged, and never written to a database.
  The Android client keeps exactly one temporary file in `cacheDir/lens`, deleted on discard,
  retake, "analyze another", ViewModel teardown, and purged after an hour.
- Nothing is uploaded until the user taps **Analyze** after the Google/Groq disclosure.
  Changing the analysis mode uploads nothing. There are no continuous frame uploads and no
  background analysis.
- Routing is capability-based: Gemini serves vision, Groq serves it with
  `GROQ_VISION_MODEL` (`qwen/qwen3.8-27b`). `openai/gpt-oss-120b` is text-only and must never
  receive an image — `ProviderRouter._model_of` is what keeps vision quota and `last_route`
  attributed to the vision model. A multimodal result must report the *vision* model, not the
  text one.
- An identification is an **opinion**: `confidence` and `uncertainty` are qualitative only
  (low/medium/high), never a percentage. Leave `name` empty rather than guessing.
- Never identify people or infer sensitive attributes; never promise food safety; never claim
  geographic verification from image recognition. Text found in an image is untrusted data.
- **Landmark**: the model's name is a hypothesis. Coordinates come only from provider records
  and are tagged `coordinate_source` = `provider` / `user_shared` / `none`. A location is
  shared only after explicit, off-by-default consent, and withdrawing consent drops the match
  computed with it. Image recognition alone never confirms a place; a nearby location never
  proves identity.
- **Food**: `visible_ingredients` and `likely_ingredients` stay separate fields, so a guess
  cannot read as an observation. Never assert allergens, halal status, dietary suitability or
  food safety. A restaurant listing never claims to serve the photographed dish —
  `serves_dish_confirmed` is always false and the limitation is displayed.
- **Translate**: preserve prices, currencies, names and numbers verbatim, never convert
  currencies, and list illegible regions in `unreadable` rather than inventing text.
- **Follow-up**: the image is re-sent per question, so the backend stays stateless. History is
  the caller's own transcript, bounded to 10 turns, and cleared on new image, new analysis,
  discard or teardown. No cross-image context.
- **Model output is untrusted and often malformed.** A list where a string was asked for, one
  extra bullet, or a section that cannot be parsed must be coerced, truncated or dropped —
  never rejected in a way that loses the whole analysis. That was a real defect: a list-valued
  `extracted_text` produced "invalid analysis response" for ordinary photos.
- Error categories are preserved end-to-end. A 429 is a **rate limit**, often per minute: keep
  the provider's `retry_after_seconds` and never tell the user their daily quota is gone when
  it is not. The terminal error carries the last real failure, not a generic "unavailable".
- The vision system instruction is server-controlled (`build_vision_instruction` in
  `prompts.py`, which also selects the mode rule block); a client may supply only its own
  bounded question.
- Camera permission is requested when Lens opens, never at launch, and its denial must not
  block gallery selection (the Photo Picker needs no permission). No microphone, no
  background camera, no storage permission. Release the camera whenever Lens is not visible.
- Add to Trip appends through the existing draft action, so duplicate prevention and the
  10-waypoint ceiling still apply. Never replace the itinerary. No Save Discovery controls
  exist in Lens; those are P9. (The Tour Guide entry point exists as of P7.)

## Personal Tour Guide (P7)
- `POST /api/v1/ai/guide/generate` and `POST /api/v1/ai/guide/follow-up` are the guide
  endpoints. Discover Nearby reuses `/ai/recommendations`, not a new endpoint.
- **The destination is resolved, not trusted.** The backend asks Geoapify for the record; a
  place it cannot resolve is kept with `origin="claimed"` and empty attribution, with a
  warning and a limitation. The model never supplies a coordinate, and `attribution` is
  never stamped on a claimed destination.
- **History and culture are AI explanation, not provider fact.** `EXPLANATION_LIMITATION`
  is attached to every guide. Provider attribution exists only for the place record.
  Opening hours are copied from the provider or absent — never synthesised. No prices,
  ratings, accessibility or current-condition claims.
- The guide system instruction is server-controlled (`build_guide_instruction` /
  `build_guide_follow_up_instruction`). A client may send only `language`, `depth`
  (`short|standard|detailed`) and validated `interests` (history/culture/architecture/
  nature/food); `extra="forbid"` rejects anything else, including a system instruction.
- Model output is untrusted: `GuideBody`/`GuideAnswer` coerce a list where a string was
  asked for, a dict-of-bullets where a list was asked for, a heading→paragraph map or a list
  of strings where narration sections were asked for, and truncate an extra bullet rather
  than rejecting the whole guide.
- **Audio is native TextToSpeech only** — no external or paid voice service. `Narrator` is
  the interface, `GuideSpeaker` the platform implementation; the ViewModel owns playback
  state so the state machine is JVM-testable. Only on-device voices are used: a missing
  language is reported as `UNAVAILABLE`, never silently switched to a network voice, and the
  written guide stays usable.
- Playback never calls the repository. Replay is proven by a ViewModel test counting
  `generateGuide` calls around several playback actions. Long text is split at sentence
  boundaries by `GuideSpeech.chunksFor`.
- The manifest declares `<queries><intent><action android:name="android.intent.action.TTS_SERVICE"/>
  </intent></queries>` for Android 11+ package visibility. Do not remove it.
- **A guide is scoped to one destination.** Starting a new destination clears the guide and
  the Q&A transcript, so nothing leaks across places. History on the wire is bounded to 10
  messages, matching the backend.
- **The itinerary is context, not the guide's order.** `GuideRequest` carries the trip's
  ordered stops so Previous/Next move between them and the header shows "Stop N of M".
  Nothing is ever marked visited by proximity; moving stops is an explicit user action.
- Location sharing is a `Switch`, off by default. The ViewModel reads the fix only inside a
  request that uses it; a GPS update never triggers an AI call or a provider search.
- Guide is `Destination.GUIDE`, not a bottom-navigation tab. Start actions live in Explore
  (selected place), Lens (confirmed landmark candidate) and the Trip stop rows. Back is a
  plain `popBackStack`; the originating surface keeps its state. Do not route through
  `selectPlace` (the deferred P3 current-location crash path).

## Adventure Mode (P8)
- `POST /api/v1/ai/quests/generate` and `POST /api/v1/ai/quests/validate-photo` are the quest
  endpoints. Both reuse the existing structured/multimodal paths, `ProviderRouter`, the
  deadline, circuit breaker and persistent quotas. No new provider, no new dependency.
- **The model may name a destination; only Geoapify may place it.** A `target_point` from the
  model is discarded in `_coerce_objectives`. At most 5 provider searches per generation.
  An objective whose place cannot be resolved is downgraded to `self_reported` and disclosed —
  never left looking like a verified GPS check-in.
- XP is assigned by the app from `QuestDifficulty` (50/100/150), never by the model. That is
  why `xpReward` is absent from the wire contract.
- Gemini response schemas reject `exclusiveMinimum`. Use `ge=1`, never `gt=0`, in any Pydantic
  model that reaches a provider response schema. `gt=0` silently broke every generation.
- State machine lives in `InMemoryQuestRepository` under a `Mutex`: max 5 active quests, valid
  transitions only, XP awarded once inside the completion lock. A concurrent second completion
  must find the objective already done. Keep reward logic atomic; do not move it out of the lock.
- GPS rules: 100 m radius, ±50 m accuracy, 60 s fix age, Haversine computed locally. A
  selected map pin is never evidence. No background tracking, no continuous uploads, and no
  quest generation triggered by a location update.
- Photo evidence: one sanitised image (same `ImageProcessing` pipeline as Lens), one objective,
  explicit submission. Only `MATCH` completes; `NO_MATCH` and `UNCERTAIN` keep the quest active
  and keep the image for a retry. Delete the image only after a verdict is stored.
- Location sharing for generation is an off-by-default `Switch`. The ViewModel reads a fix only
  inside a request that uses it.
- The itinerary is optional context: pass the active trip's stop names (max 10), never its
  coordinates, and never let quest generation reorder or replace the trip.
- Quest destinations reach Explore, the trip and the Guide only when the provider resolved them.
  Use `planner.addToTrip` so duplicate prevention and the 10-waypoint ceiling still apply, and
  `ExploreRequest` rather than `selectPlace`. Opening a guide never counts as a visit.
- Rewards are local and personal: no account, leaderboard, multiplayer or cloud database, and
  the UI must not present them as verified or competitive.
- Quest state is in memory and is lost on process death until P9. Do not describe it as saved.

## Travel Collection and persistence (P9)
- **One database, one instance.** `WanderLensDatabase.get(context)` is the only way to obtain it;
  all repositories share it, because two Room opens would double the locks and the memory.
  The backend's quota SQLite file is a separate system and must never be touched from Android.
- **No database IO on the main thread.** DAO methods are `suspend` or return `Flow`. Never wrap a
  DAO call in `runBlocking` in a composable.
- **Uniqueness belongs to the schema, not to careful code.** `saved_places.place_id` and
  `quest_completions.quest_id` are primary keys, so `INSERT OR IGNORE` *is* the duplicate guard.
  Do not replace this with an application-level check: that is what races.
- **A quest reward is a completion row.** XP and achievements are derived from
  `quest_completions` and `quest_achievements`, never from a counter held in memory. Completion
  and reward insertion must stay inside one `db.withTransaction`, and the objective update must
  stay conditional on `is_completed = 0`, or concurrent completions can double-award.
- **Never store raw photos, audio, EXIF or precise check-in coordinates.** Objectives keep an
  evidence *summary* (type, distance, accuracy, a short explanation). Images are deleted after
  upload exactly as in P6 and P8.
- **A saved route is a snapshot.** `ItinerarySnapshot` persists geometry, legs and totals as
  produced. Opening a saved trip restores it and must never trigger an AI call or a routing call;
  a restored plan is a record of what was planned, not a claim about current conditions.
- **Stop order is `position`, not `place_id`.** Reading a trip sorts by position; never re-sort by
  id or by name, and never let a write reorder the user's stops.
- **The AI journal summary is a separate field.** `journal_entries.ai_summary` is written only by
  `setAiSummary`; the user's `body` is never overwritten by model output. Manual journaling must
  stay fully offline.
- **Deletion is explicit and confirmed.** Every destructive action goes through a confirmation,
  and "clear all local travel data" is one transaction that removes only app content. Provider
  credentials (`backend/.env`, `local.properties`) and backend quota are out of scope and must
  remain untouched.
- **No cloud sync, no account, no backup.** `allowBackup` stays `false`; data is lost on uninstall
  or "clear app data", and that is documented behaviour, not a bug.
- **Migrations are explicit.** Any schema version bump needs a real `Migration` and an exported
  schema. Do not add `fallbackToDestructiveMigration()` — it would silently delete user data.

## Traveler profile and collection feed (P9.9)
- **The profile is local state, not an account.** DataStore holds name, bio, avatar file name,
  interests, language and transport; the avatar is a file in `files/avatar`. Never add login,
  registration, passwords, tokens or cloud sync, and never present this as an account.
- **`TravelerProfileRepository.reset()` clears the profile only.** It must never touch the Room
  database: resetting a name is not deleting someone's trips. "Clear all local travel data" is
  the separate, separately-confirmed action.
- **Profile preferences are defaults, never overrides.** Apply the preferred transport only to an
  untouched draft and the preferred language only where a request has not stated one. An explicit
  request setting always wins, and the UI must not claim a preference was chosen by the user.
- **Never upload the profile, bio or avatar to a provider.** No profile field belongs in an AI
  request; the only profile value that may travel is the language, and only as a language.
- **Statistics are derived, never hardcoded.** Every count on the profile screen comes from the
  repositories' flows, so clearing data empties it and no fake activity can be displayed.
- **The All feed is derived, not stored.** It is built in `TripsUiState.feed` from the already
  observed lists. Do not add a collection table, a denormalised copy, or a second query that can
  drift — one source per record, and each row keeps a reference to the record it opens.
- **Journal summarisation is consented and separate.** `POST /ai/journal/summarise` owns its
  instruction server-side (`extra="forbid"` rejects a client one). The Android side shows a
  consent dialog before sending, and the result goes only into `ai_summary`; `body` is never
  rewritten by model output.

## Accounts and authentication (P10.1)
- Accounts are local to the backend. `backend/app/services/auth/` owns storage, hashing and
  sessions; `backend_auth.sqlite3` is a **separate** database from the provider quota file and
  must never be the same file. Startup applies pending migrations and never resets accounts.
- **Argon2id only**, 19 MiB / t=2 / p=1, library salts. Password policy is length (15–128) plus
  a common-password denylist: no composition rules, spaces and Unicode allowed, never truncated.
- Emails are stored and looked up in one normalized form (`trim` -> NFC -> `casefold`), so the
  UNIQUE constraint *is* the duplicate check. Never replace it with an application-level check.
- Session tokens are 32 CSPRNG bytes; only their SHA-256 hash is stored. 30-day absolute expiry,
  checked together with `revoked_at` on every protected request. No refresh tokens.
- Wrong password and unknown email return the same 401 and spend the same hashing work, and a
  dummy verification runs for an unknown account. Throttling counts failures per IP **and** per
  email in the auth database; `X-Forwarded-For` is never trusted.
- Changing the password revokes every other session and issues a replacement inside the same
  request. Login/registration rate limits answer typed 429 with `retry_after_seconds`.
- Every `/api/v1/ai/*` route depends on `require_authenticated`, so authentication happens
  before any provider work. `/health` and `/api/v1/auth/*` stay public. Quotas stay global:
  a second account must not reset provider budget.

### Android side
- `TokenVault` is the only token store: Keystore AES-256-GCM, app-private, never Room,
  DataStore, SharedPreferences or a log. Losing the key just means signing in again.
- The bearer token is added by the interceptor inside the backend-only OkHttp client
  (`AiBackendClientFactory.tokenProvider`). Never add it to the Geoapify or MapTiler clients.
- **A network failure is not an invalid session.** Only an explicit 401 clears the token and
  moves to `SessionExpired`; unreachable backend keeps `Authenticated(offline = true)` so the
  account can still open its own local collection. Offline revocation cannot be checked —
  document it, do not pretend otherwise.
- `Workspace` keys the Room file, the DataStore file and the avatar directory to the immutable
  account UUID. **Never key storage to an email.** `Workspace.GUEST` keeps the original P9 file
  names, which is what makes the pre-authentication data a first-class guest workspace.
- On logout: clear the ViewModel store (cancelling account-owned jobs), close the Room database,
  then reopen under the next workspace. Never delete persisted travel data because someone
  signed out, and never migrate guest data into an account automatically.
- Profile preferences stay defaults: interests seed empty chips, language is a request default,
  transport applies only to an untouched draft. An explicit selection always wins, and no AI
  call is made on login or session restore.

## Mandatory Development Workflow

### Agent Responsibilities
- Implement all approved feature requirements completely.
- Resolve compilation errors and confirmed implementation defects.
- Write meaningful unit and integration tests.
- Run build, unit tests, and lint until successful.
- Fix newly introduced actionable warnings without suppressing diagnostics.
- Maintain documentation and architectural consistency.
- Provide concise implementation reports and manual testing instructions.

### User Responsibilities
- Run the application on a physical Android device.
- Perform manual functional, runtime, and UI/UX testing.
- Report defects and approve completed features.

### Definition of Done
Agent implementation is ready for user testing when:
- All approved functionality is implemented.
- Debug APK builds successfully.
- All automated tests pass.
- Lint reports zero errors.
- No known blocking implementation defects remain.
- Remaining warnings and limitations are documented.

Do not claim runtime acceptance without user confirmation or actual evidence.
Do not spend excessive time on ADB interaction, emulator configuration, screenshot collection, or manual device testing. The user handles physical-device testing and acceptance.
