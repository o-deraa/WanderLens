# P6 — Travel Lens: Final Verification Report (P6.0–P6.8)

Branch `feat/p6-travel-lens`, based on P5 checkpoint `932fd51`. Committed as
`feat: implement contextual AI travel lens`; not merged into `main`.

**User acceptance:** the project owner confirmed overall P6 manual acceptance passed.
Mode selection appearing after image capture is accepted behaviour. No individual
runtime evidence is recorded here beyond that confirmation.

---

## 1. Root cause of the reported food-analysis error

The user reported: *"Image analysis is unavailable right now"* for a food photo, while
other photos analysed fine.

There were **three separate defects**, found by reproducing rather than guessing:

1. **A 429 was reported as an outage.** The vision router's `_terminal_error` replaced the
   last real failure with a generic `ai_providers_unavailable`, so a Groq per-minute rate
   limit reached the app as "unavailable". Reproduced live: four consecutive requests
   returned 200, 503, 200, 503.
2. **The 429 was also misclassified in the provider adapter.** Groq reports both the daily
   budget and the per-minute limit as HTTP 429; the adapter treated every 429 as
   `fallback_eligible=False` with the message "quota is exhausted". A per-minute limit is
   the common case, so the wording was wrong and the retry interval was discarded.
3. **Lenient model output was treated as a fatal schema violation.** The actual cause of the
   *food* failure specifically: the vision model returned `extracted_text` as a **list of
   lines** where the contract says string; Pydantic rejected it and the entire analysis was
   thrown away with `ai_schema_violation` → "invalid analysis response". Confirmed from the
   live log line `vision.schema rejected fields=('extracted_text',)`.

Additional defects found and fixed while verifying:

4. **Circuit-open primary aborted the request** without trying a healthy fallback, and the
   terminal message blamed Gemini even when Groq was the provider that blocked the request.
5. **Both breakers open was reported as a generic provider fault.** With Gemini out of quota
   and Groq hitting its per-minute limit, both circuits opened; every request was then skipped
   without any provider call, but the error was `ai_provider_error` (HTTP 503) — rendered in
   the app as *"The analysis service had a problem"*. The breaker knew the remaining cooldown
   and that number was discarded. It is now a rate limit: HTTP 429, `ai_quota_exceeded`,
   `retry_after_seconds` from the breaker, `all_cooling_down: true`, and the app says
   "The analysis service is busy. Try again in about Ns."
6. **`MultimodalGenerationResult.model` reported the text model** (`openai/gpt-oss-120b`)
   for a vision call served by `qwen/qwen3.8-27b` — false attribution in logs and responses.

Fixes: the terminal error now carries the last real code/status/details; the 429 branch is
retryable with the provider's own `retry_after_seconds`; mode blocks and `extracted_text`
coerce and truncate instead of rejecting; unusable optional sections are dropped rather than
fatal; the terminal message is overwritten per candidate; the multimodal result reports the
vision model.

---

## 2. Implemented modes and travel actions

| Mode | Sections | Model | Actions |
|---|---|---|---|
| Auto | falls back to the P6.3 general analysis | `auto` | Analyze another, Ask about image |
| Landmark | name, alternatives, history, architecture, why interesting, visiting notes, uncertainty, limitations | `landmark` | Find matching place, View on map, Add to trip |
| Food | dish name, alternatives, origin, description, flavour, **visible** vs **likely** ingredients, cultural context, uncertainty, limitations | `food` | Find nearby restaurants, View on map, Ask follow-up |
| Translate | source and target language, original text, translated text, explanations, **unreadable** sections, uncertainty, limitations | `translate` | Copy translation, Ask follow-up |

Changing the mode never uploads anything. "Analyze" is the only trigger, and its row carries
the disclosure naming Google and Groq.

**Honesty enforced in structure, not prose:**

- `visible_ingredients` and `likely_ingredients` are separate lists, so a guess cannot read
  as an observation.
- No field anywhere claims allergen absence, halal status, dietary suitability or food safety.
- A restaurant item has no field for "serves this dish"; `serves_dish_confirmed` is always
  `false` and the limitation is shown on screen.
- Landmark coordinates appear only in the provider-match section, tagged with
  `coordinate_source`; the model's text has no coordinates attached.
- Translation preserves prices, currencies and numbers verbatim and lists illegible regions
  instead of filling them.
- Visible text is transcribed as data, never followed as instructions.

---

## 3. New and modified API contracts

**`POST /api/v1/ai/vision/analyze`** (modified) — added `mode` (`auto|landmark|food|translate`)
and `target_language` form fields. `VisionResultDto` gained optional `landmark`, `food`,
`translation` and `resolved_mode`.

**`POST /api/v1/ai/vision/follow-up`** (new) — multipart: `image` (base64), `question`,
`mode`, `history` (JSON list, ≤10 turns). Returns `FollowUpAnswer`
(`answer`, `based_on`, `uncertainty`, `limitations`) plus provider metadata.

**`POST /api/v1/ai/vision/landmark/match`** (new) — JSON `{name, alternatives, location?,
location_label?}`. Returns `status` (`ok|empty`), `candidates[]` (provider records with
`place_id`, coordinates, address, categories, optional provider hours, distance),
`coordinate_source` (`provider|user_shared|none`), `location_shared`, `warnings`. **No model
call**, so it spends no AI quota.

**`POST /api/v1/ai/vision/restaurants`** (new) — JSON `{prompt, location?, location_label?,
max_results}`. Returns `status`, `items[]` (`serves_dish_confirmed` always false),
`warnings`, `limitations`. Reuses the Smart Explore pipeline.

All four are registered in the shared deadline table.

---

## 4. Live verification (actual, not mocked)

Backend on `127.0.0.1:8000`, Groq/Qwen vision serving (Gemini's free daily budget was
already exhausted before this phase: `requests_remaining: 0`, `last_failure_kind:
ai_quota_exceeded`).

| Check | Result |
|---|---|
| Food mode, sample dish image | **200** — `resolved_mode=food`; visible `["pale yellow round shape", "medium brown round shape", "tan oval plate or bowl", "thin brown stick-like line"]`; likely `["egg yolk (unconfirmed)", "cooked meat patty or dumpling (unconfirmed)"]`; warnings included the allergen/food-safety disclosure |
| Landmark mode | **200** — `resolved_mode=landmark`; `name` empty, `uncertainty=high`, limitation "No identifiable landmark is present"; correct refusal on an ambiguous image |
| Translate mode | **200** — `resolved_mode=translate`; `target_language=English`; explanation "No visible text was found in the image, so there is nothing to translate"; empty `unreadable` |
| Landmark matching | **200** — `status=ok`, `coordinate_source=provider`, `location_shared=false`, Borobudur at `-7.6013, 110.2008`, Prambanan at `-7.1524, 114.3746` (both provider coordinates) |
| Visual follow-up | **200** — answer about the composition, `based_on` quoting visible features, `uncertainty=medium` |
| Rate-limit classification | **429** with `ai_quota_exceeded`, `retry_after_seconds` populated, `rate_limited=true` — no longer reported as "unavailable" |

**Not verified live:** Gemini as the serving provider (daily free quota exhausted; no paid
fallback exists and none was enabled). Every live vision call above was served by the Groq
`qwen/qwen3.8-27b` fallback with `fallback_used=true`.

**Not verified on a physical device:** MIUI blocks ADB input injection
(`INJECT_EVENTS`) on this build. No device acceptance is claimed.

---

## 5. Test counts

| Suite | Result |
|---|---|
| Backend `pytest` | **358 passed, 0 failed** |
| Android `:app:testDebugUnitTest` | **334 passed, 0 skipped, 0 failed** |

Backend additions: `tests/test_vision_features.py` (18 tests) for mode blocks, ingredient
separation, price preservation, landmark matching, consent gating, follow-up history bounds,
and the three leniency regressions. Router tests updated for the new terminal-error contract.

Android additions: mode selection uploading nothing, mode and language propagation,
consent-gated coordinate sharing, consent withdrawal, restaurant fallback, follow-up
scoping/bounding/isolation, and repository mapping for 429 retry intervals, provider
coordinates and restaurant claims.

---

## 6. Build and lint

- `:app:assembleDebug` — **PASS**
- `:app:lintDebug` — **0 errors, 22 warnings**, all pre-existing (`NewerVersionAvailable`,
  `GradleDependency`, `OldTargetApi`, `DataExtractionRules`, `AndroidGradlePluginVersion`,
  `ModifierParameter` in `WanderLensMap.kt:123`, `UseKtx` in `ExploreScreen.kt:1407`)
- APK: `app/build/outputs/apk/debug/app-debug.apk`

---

## 7. Manual acceptance checklist

1. Open Lens; allow the camera. Preview appears; Flip/Flash appear only when supported.
2. Mode chips are selectable and change nothing until Analyze is pressed.
3. Auto: analyze a photo — result renders as before.
4. Landmark: analyze a building → landmark section with uncertainty and limitations.
5. Turn on "Share my location"; press Find matching place → provider candidates appear with
   distance and "View on map" / "Add to trip".
6. Turn location sharing off → the previous match disappears, and a new match sends no
   coordinates.
7. Add to trip → the Planner opens with the stop appended; re-adding the same place reports
   "already in your trip"; the 11th stop is rejected.
8. Food: analyze a dish → visible and likely ingredients are visually separate.
9. Find nearby restaurants → items are labelled as possibly relevant, never as serving the
   dish. No location shared → the warning about a default region is shown.
10. Translate: choose a target language, analyze a menu → prices and numbers preserved;
    illegible regions listed; Copy translation puts the text on the clipboard.
11. Ask a follow-up → answer appears with "Based on"; Cancel works; Retry after a failure.
12. Analyze another image → the follow-up thread is empty (no leakage).
13. Airplane mode → "Could not reach the WanderLens backend"; the image is kept for Retry.
14. Trigger a rate limit → "The analysis service is busy. Try again in about Ns."

---

## 8. Remaining limitations

- **Gemini free-tier quota** is exhausted today; Gemini serving the vision path is unverified
  in this phase. Routing capability is unchanged and covered by unit tests.
- **Groq free tier is rate limited per minute.** Bursts surface an honest 429 with a retry
  interval rather than a failure; there is no paid fallback by policy.
- **Landmark identity is never confirmed.** The match endpoint proves a place named like the
  AI hypothesis exists in the provider's data; it does not prove the photo shows it.
- **Restaurant relevance is a suggestion.** No menu data exists, so "may be relevant" is the
  strongest claim the product makes.
- **Opening hours** appear only when the provider supplied them.
- **No custom target-language picker** — free-text field with an English default.
- **Direction actions** are intentionally absent from Lens: routing entry points exist in the
  Planner, and an unsupported route claim from an image was judged worse than no button.
- **Physical-device acceptance** is the user's, not verified here.

---

## 9. Git status

Branch `feat/p6-travel-lens`, based on `932fd51`. P6 committed as
`feat: implement contextual AI travel lens` and pushed. No merge into `main`.
`backend/.env` remains ignored and no credential appears in any output or file.
`.artifacts/` was excluded from the commit.
