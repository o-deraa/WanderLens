# P7 — Personal Tour Guide: Implementation Report (P7.0–P7.8)

Branch `feat/p7-personal-tour-guide`, created from the P6 commit (see §1). Nothing was
committed, pushed, merged or otherwise changed on any branch — every P7 change is uncommitted
working-tree state, by scope.

---

## 1. P6 checkpoint (done before P7)

- P6 committed on `feat/p6-travel-lens` as `feat: implement contextual AI travel lens` (`5538467`).
- Branch pushed to `origin`.
- `.artifacts/` excluded from the commit; `backend/.env` confirmed git-ignored
  (`backend/.gitignore:2`), no credential in any tracked file.
- `feat/p7-personal-tour-guide` created **from the P6 commit**, not from `main`.
- User acceptance of P6 recorded in `P6_FINAL_VERIFICATION_REPORT.md` and `ROADMAP.md`
  without inventing runtime evidence. Documented P6 limitations preserved (landmark matching
  uncertainty, Gemini vision path unverified live).

---

## 2. API contracts (P7.0–P7.2)

**`POST /api/v1/ai/guide/generate`** — JSON `GuideGenerationRequest`:

| field | meaning |
|---|---|
| `place{place_id,name,point,origin,formatted_address,opening_hours,categories}` | the destination the app knows |
| `location`, `location_label` | only present when the user explicitly shared a fix |
| `language` | bounded to 20 chars; server maps it to the provider instruction |
| `depth` | `short` \| `standard` \| `detailed` |
| `interests[]` | subset of `history`,`culture`,`architecture`,`nature`,`food` |
| `itinerary{stops[],total_stops}` | the active trip, used only as context |

Returns `GuideResponse`:
`destination` (provider record, or `origin=claimed`), `guide` (`introduction`,
`history_and_culture`, `characteristics[]`, `things_to_observe[]`, `practical_tips[]`,
`narration[{title,text}]`, `uncertainty`), `sources`, `assumptions`, `warnings`,
`limitations`, `model`, `provider`, `fallback_used`, `request_id`.

**`POST /api/v1/ai/guide/follow-up`** — JSON `GuideFollowUpRequest` (`place`, `question`,
`language`, `depth`, `interests[]`, `history[≤10]`). Returns `GuideFollowUpResponse`
(`answer{answer,based_on[],uncertainty,limitations}`, provider metadata).

Both are registered in the shared request-deadline table and the OpenAPI path test.

**Discover Nearby** reuses the existing `POST /api/v1/ai/recommendations` (Smart Explore);
no second endpoint was added.

### Honesty enforced structurally

- The destination is **resolved** through `GeoapifyClient.get_place_details`. When the provider
  has no record (or the call fails), the destination is kept but stamped `origin="claimed"`
  with empty attribution, a warning, and a "not re-verified" limitation. The model never
  supplies a coordinate.
- Every historical/cultural statement is labelled `limitations[0]`:
  *"History, culture and visiting tips are AI explanations, not map-provider facts."*
- `opening_hours` is copied only from the provider record; when absent, a limitation says so.
  Prices, ratings, accessibility and current conditions are never produced.
- The system instruction is server-controlled (`build_guide_instruction`), composed from fixed
  rule blocks; a client can send only language, depth and interest tags. Extra fields are
  rejected (`model_config extra="forbid"`).
- Model output is untrusted: `GuideBody`/`GuideAnswer` coerce a list where a string was asked
  for, a dict-of-bullets where a list was asked for, a heading→paragraph map or a list of
  strings where narration sections were asked for, and truncate an extra bullet rather than
  rejecting the whole guide (the P6 "invalid analysis response" defect class).

---

## 3. Audio guide (P7.3)

- Android native `TextToSpeech` only. No external or paid voice service.
- `Narrator` is a tiny interface; `GuideSpeaker` is the platform implementation. The ViewModel
  owns playback state, so the state machine is JVM-testable and engine details stay out of it.
- Asynchronous init published through the speaker; a `speak()` before readiness reports an
  error instead of queueing into a dead engine.
- Installed **local** voice selection: `setLanguage` prefers a voice with
  `!isNetworkConnectionRequired && !KEY_FEATURE_NOT_INSTALLED`. A missing language is reported
  as `UNAVAILABLE` with a message; it never silently switches to a network voice, and the
  written guide stays fully usable.
- Play / stop / restart, previous/next section, pause + resume (playlist index is kept, so a
  resume continues the same section), speed control clamped to 0.5–2.0, utterance-progress
  callbacks, audio-focus handling (focus loss pauses), and `release()` on teardown.
- Long text is split at sentence boundaries by `GuideSpeech.chunksFor`, bounded by a
  conservative 3,800-char chunk, and each section is one logical utterance.
- Playback never calls the repository: replay is proven by a ViewModel test that counts
  `generateGuide` calls before and after several playback actions.
- Manifest `<queries>` declares `android.intent.action.TTS_SERVICE` for package visibility on
  Android 11+ (MIGRATED).
- No autoplay, no microphone permission, no background playback service, no continuous
  location. Leaving the screen pauses narration (`LifecycleStartEffect`).

### Audio limitations

- Voice quality and availability depend on the device's installed engine; an emulator image or
  a stripped AOSP build may have no voice data. The written guide is always displayed.
- Resume restarts the *current section*, not the exact word, because the platform exposes no
  word offset.
- Sentence splitting is regex-based; an abbreviation mid-sentence may split slightly early.
  Acceptable: it never cuts a sentence in half.

---

## 4. Interactive Q&A (P7.4)

- Destination-scoped: `TourGuideUiState.history` is cleared on `start()` for a new destination.
- On the wire the transcript is flattened to user/assistant `ChatMessage`s and bounded to 10,
  matching the backend's `MAX_HISTORY_MESSAGES`.
- Explicit Send; loading, cancel, retry, typed errors. A failed turn is marked `isError` and
  Retry re-sends that question only (never the whole guide).
- Reuses `ProviderRouter.request_scope()`, the shared deadline, the circuit breaker and
  SQLite-per-day quotas — no new provider code.

---

## 5. Itinerary & nearby context (P7.5–P7.6)

- The destination is opened from a trip row: `GuideRequest` carries the trip's ordered
  `GuideDestination`s plus the stop's `visitMinutes`.
- The header shows *"Stop N of M"*, and Previous/Next are explicit buttons. Moving loads the
  neighbouring stop's guide. **Nothing is ever marked visited by proximity.**
- Location sharing is a `Switch`, off by default. It is read only inside a request that uses
  it; the ViewModel test asserts `reads == 0` when sharing is off.
- Discover Nearby is an explicit button that reuses the Smart Explore pipeline with the
  destination point as the centre. No provider search happens on a GPS update.

---

## 6. Android integration (P7.7)

- `TourGuideScreen` + `TourGuideViewModel`, no new bottom-navigation tab.
- Start actions from:
  - **Explore**: "Tour Guide · `<place>`" in the selected-place panel (a provider-backed place).
  - **Lens**: "Tour guide" on each user-confirmed landmark candidate row.
  - **Planner/Trip**: a guide icon on each draft stop row (passes the whole trip as context).
- The guide destination is `Destination.GUIDE`; it is not in `Destination.tabs`, so no tab was
  added. Back is a plain `popBackStack`, and the originating surface keeps its saved state
  (`openTab`/`open` never popped it).
- Reuses the existing Material 3 theme, bounded `LazyColumn` scrolling, `imePadding`,
  `navigationBarsPadding`, and accessible content descriptions. Provider/model names are never
  shown in normal UI.
- The deferred P3 current-location details crash path is avoided: the guide reads the selected
  `Place` directly, and Explore's `onGuide` does not call `selectPlace`.

---

## 7. Test counts

| Suite | Result |
|---|---|
| Backend `pytest` | **376 passed, 0 failed** (was 357) |
| Android `:app:testDebugUnitTest` | **357 passed, 0 skipped, 0 failed** (was 334) |

New backend tests (`tests/test_guide.py`, 18): provider-record destination, claimed fallback,
AI-explanation label, missing hours stay absent, depth/language/interests reach the instruction,
list→string coercion, narration map/string coercion, extra-bullet truncation, answer-as-list
coercion, typed provider failure, destination-scoped follow-up, bounded data-only history,
`extra="forbid"` rejection of a client system instruction, blank-question caller error,
follow-up language.

New Android tests: `GuideSpeechTest` (8) and `TourGuideViewModelTest` (~19) covering
destination scoping, selector propagation, prior-guide retention on failure, location consent,
itinerary Previous/Next, destination-scoped Q&A, 10-message history bound, retryable error,
audio replay without a repository call, pause/resume, missing-voice keeps written guide,
lifecycle stop, and speed clamping.

---

## 8. Build and lint

- `:app:assembleDebug` — **PASS**
- `:app:lintDebug` — **0 errors, 22 warnings** (all pre-existing `NewerVersionAvailable` /
  `GradleDependency` / `OldTargetApi` / `DataExtractionRules` / `ModifierParameter` /
  `UseKtx` from earlier phases)
- APK: `app/build/outputs/apk/debug/app-debug.apk`

---

## 9. Live verification (actual, not mocked)

Backend on `127.0.0.1:8000`. Gemini's free daily budget was already exhausted
(`requests_remaining: 0`, `last_failure_kind: ai_quota_exceeded`), so both live requests were
served by the Groq fallback with `fallback_used=true` — honest and expected.

| Check | Result |
|---|---|
| `POST /guide/generate` (Borobudur, short, history) | **200** — structure complete: intro, history, 3 characteristics, 3 things to observe, 3 tips, 3 narration sections. `warnings`/`limitations` present, incl. "History … are AI explanations". Destination `origin=claimed` because the provider `/v2/place-details` call for this id failed live, and the response said so in a warning + limitation. |
| `POST /guide/follow-up` | **200** — a sensible answer with `based_on` naming the destination, `uncertainty=low`, `limitations` (`No opening hours or ticket info provided`). |

**Not verified:** Gemini serving the guide (daily quota exhausted; no paid fallback by policy).
**Not verified on a physical device:** live narration (device TTS voice), UI interactions. No
device acceptance is claimed — Android tests are JVM/mocked.

---

## 10. Manual acceptance checklist

1. Open Explore, select a searched place → "Tour Guide · `<name>`" → guide screen with the
   place name and provider/claimed position note.
2. Generate guide → sections appear; scroll; language, depth and interest chips change the
   next generation only.
3. Audio: Play reads the sections; screen section title follows; Previous/Next move; Pause then
   Play resumes; speed button cycles.
4. Device without the voice installed → a clear "voice not available" message; the text stays.
5. Ask Your Guide → question bubbles, answer arrives; Cancel; Retry after a forced failure.
6. Start a guide for a different place → the previous transcript is gone.
7. Open the guide from a Trip stop row → header shows "Stop N of M"; Previous/Next move between
   trip stops; no stop is auto-marked visited.
8. Toggle "Share my location" off → a new generation sends no coordinates.
9. Discover Nearby → provider-backed places near the destination; empty state is honest.
10. Back → returns to the originating surface with its state intact.

---

## 11. Remaining limitations

- **Gemini is not verified live** for the guide. Routing capability is unchanged and covered by
  unit tests; today the fallback serves it and says so.
- **Cheap correctness over rich narration:** narration sections are AI text read verbatim; the
  device may need a language pack download and narration is paused when the device loses audio
  focus or the screen is backgrounded.
- **Previous/Next restart the current section**, not the exact spoken word.
- **Discover Nearby has no explicit cancel** — it is a short Smart Explore call; the button is
  disabled while it runs.
- **No permanent persistence:** a generated guide and its audio position live in the ViewModel
  and vanish on teardown, by design.
- **Physical-device acceptance**: The project owner confirmed overall P7 manual acceptance passed on a physical device, including guide generation, narration, Q&A, itinerary navigation, location switch, Discover Nearby, View on Map, and Add to Trip.

---

## 12. Git status

Branch `feat/p7-personal-tour-guide`, created from the P6 commit `5538467`. All P7 changes are
committed as `feat: implement AI personal tour guide and audio narration` and pushed to origin.
`backend/.env` remains git-ignored and no credential appears in any tracked file. `.artifacts/` stays
untracked and is excluded from any staging.
