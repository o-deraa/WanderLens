# P8 Adventure Mode — Implementation Report

Branch: `feat/p8-adventure-mode`, created from the P7 commit `5bfa779`
(`feat: implement AI personal tour guide and audio narration`, pushed). Not merged into `main`.

## P7 checkpoint

The project owner confirmed overall P7 manual acceptance passed, including the corrected Tour
Guide action in `PlaceDetailsContent`. P7's recorded limitations are preserved unchanged:
landmark matching stays an uncertain hypothesis, and Gemini serving the vision path live was
not re-verified (free daily quota). Deferred P3 defects are untouched.

Credentials, quota databases, caches and IDE scratch artifacts stay out of Git: `backend/.env`,
`*.sqlite3`, `**/build/`, `/.gradle/`, `/.idea/` and now `/.artifacts/`.

## What was implemented

### Endpoints

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/v1/ai/quests/generate` | Up to five validated quests (P8.1) |
| POST | `/api/v1/ai/quests/validate-photo` | One photo against one objective (P8.3) |

Both reuse the existing structured-generation / multimodal paths, `ProviderRouter`,
capability-based vision routing, circuit breaker, deadline and persistent quota accounting.
No new provider, no new dependency, no paid tier.

### Quest state machine (P8.0)

`Quest`, `QuestObjective`, `QuestCategory`, `QuestDifficulty`, `QuestValidationType`,
`QuestStatus`, `QuestEvidence`, `QuestProgress`, `AdventureProfile`, `Achievement` live in
`domain/model/Quest.kt`. Transitions are enforced in `InMemoryQuestRepository` under a `Mutex`:

- `AVAILABLE → ACTIVE`, `ACTIVE → COMPLETED`, `ACTIVE → ABANDONED`; anything else is refused.
- Maximum 5 active quests; duplicate acceptance, duplicate objective completion and duplicate
  XP are all rejected because every mutation re-reads the current list inside the lock.
- Failed or uncertain evidence leaves the quest `ACTIVE`.
- The repository is an interface (`QuestRepository`) implemented in memory for P9/Room.

### Provider grounding (P8.1)

The model may name a place; only Geoapify may say where it is.

- Any `target_point` the model writes is discarded.
- A named place is resolved through at most **5** provider searches per request, 3 candidates
  each, best name overlap wins.
- A resolved objective gets the provider point, the provider name and the provider record as
  the quest destination.
- An **unresolved** GPS objective is downgraded to `self_reported` and disclosed in `warnings`,
  because a check-in with nothing to check in at is not a check-in.

### GPS check-in (P8.2)

Explicit user action only. `GeoPoint.distanceMetersTo` is local Haversine; the repository
enforces 100 m radius, ±50 m accuracy and a 60 s-old fix, and returns the reason when it
refuses. The ViewModel's `previewCheckIn` shows the measured distance and accuracy without
completing anything. Selected map pins are never evidence.

### Photo evidence (P8.3)

One sanitised image, one objective, same `ImageProcessing` pipeline as Travel Lens (EXIF/GPS
stripped by re-encode), submitted only on an explicit tap. Only `MATCH` completes; `NO_MATCH`
and `UNCERTAIN` keep the quest active and allow a retry, and the image is deleted only once a
verdict has been stored. No permanent storage, no automatic upload.

### Rewards (P8.4–P8.5)

Easy 50 / Normal 100 / Hard 150 XP, `level = 1 + totalXP / 250`. XP is awarded once, inside the
same lock as the completion, so concurrent completions cannot double-award. Abandoned quests
earn nothing. Six achievements are derived from completion records. Self-reported objectives
are labelled as such everywhere in the UI and never shown as GPS- or photo-verified.

### Dashboard (P8.6–P8.7)

`QuestScreen` replaces the placeholder: profile card with level and XP progress, counters,
Available/Active/Completed/Achievements tabs, category and difficulty filters, Discover card
with an opt-in location switch, quest detail with requirements shown **before** acceptance,
accept/abandon, per-objective actions, and Map / Add to trip / Guide for provider-backed
destinations only. Loading, empty, error and dismissal states are explicit; no invented quests
and no dead buttons. Provider and model names never appear in the UI.

Integration reuses the existing contracts: Explore's `ExploreRequest`, the authoritative trip
draft via `planner.addToTrip` (so duplicate prevention and the 10-waypoint ceiling still apply),
and `GuideRequest` — opening a guide never counts as a visit.

## Live verification

Against a locally running backend with real free-tier credentials:

1. **Generation** — `POST /quests/generate` for Yogyakarta returned 3 quests with objectives
   whose coordinates came from Geoapify records (`Taman Sari Water Castle`,
   `Museum Fort Vredeburg`, `Kraton`). Served by Groq after Gemini's circuit opened.
2. **Provider records** — each location-specific objective carried a real
   `provider_destination` with a provider `place_id` and coordinate; nothing was invented.
3. **Photo validation** — a synthetic, non-sensitive image scored `no_match` with a correct
   explanation and observations, reported `model=qwen/qwen3.8-27b`, `provider=groq`,
   `fallback_used=true` — the vision model, never the text model.

Two real defects were found and fixed by this verification:

- **Gemini rejected `exclusiveMinimum`** in the response schema, so *every* generation failed
  with `ai_provider_error`. `estimated_minutes` now uses `ge=1` (identical range).
- **Model-authored coordinates passed straight through**, and no destination was resolved at
  all. Fixed as described under Provider grounding, with tests pinning both rules.

## Test and build results

| Check | Result |
|---|---|
| Backend `pytest` | **398 passed**, 0 failed |
| `:app:testDebugUnitTest` | **384 passed**, 0 failed |
| `:app:assembleDebug` | PASS |
| `:app:lintDebug` | PASS — 0 errors |

New backend coverage: model coordinates discarded, provider resolution, unresolvable →
`self_reported` with a warning, bounded lookups, safe defaults, coercion, photo verdicts.
New Android coverage: opt-in location only, bounded trip context, distance preview, MATCH
completes and awards XP exactly once, UNCERTAIN and NO_MATCH award nothing, abandonment awards
nothing, no generation on open, empty generation disclosed, filters, plus the earlier
repository suite (transitions, 5-quest ceiling, GPS boundaries, XP, levels, achievements).

APK: `app/build/outputs/apk/debug/app-debug.apk` (installed on the connected device).

## Manual acceptance checklist

1. Quest tab shows level 1, 0 XP, and the starter quests — no AI request on open.
2. Discover New Quests with no interests generates quests; a duplicate press does not double-add.
3. A second discovery preserves an accepted quest.
4. Quest detail lists objectives and evidence types **before** Accept.
5. Accept → Active tab; a sixth accept is refused with a reason.
6. GPS check-in far from the target is refused with the measured distance.
7. At the target with a fresh, accurate fix it completes; if the quest has more objectives it
   stays Active.
8. Photo evidence: Cancel uploads nothing; a wrong photo keeps the quest active and allows retry.
9. Completing every objective shows the XP reward once; Achievements unlocks First Steps.
10. Abandon awards no XP.
11. Map / Add to trip / Guide appear only for provider-backed destinations; Add to trip respects
    duplicates and the 10-waypoint ceiling.
12. Airplane mode shows a typed error, not a fake quest.

## Remaining limitations

- **Quest state is in memory.** Accepted quests, XP and achievements are lost on process death
  until P9 persistence lands.
- **Check-in and photo evidence are best-effort.** Neither proves physical presence, neither is
  tamper-proof, and both are labelled as such in the UI.
- **A destination the provider cannot resolve degrades to a self-report** rather than a GPS
  check-in. This is deliberate, and disclosed in `warnings`.
- Personal local rewards only: no account, leaderboard, multiplayer or cloud sync.
- Gemini's circuit was open during live verification, so generation was served by Groq. Gemini's
  own quest path is covered by tests but was not observed live.
- Device acceptance is the owner's: MIUI blocked shell input injection
  (`INJECT_EVENTS` permission), so the checklist above is automated-test-backed and
  provider-live-verified, not device-accepted.

## Git status

All P8 work is uncommitted on `feat/p8-adventure-mode`. No commit, push, merge or destructive
operation was performed, per the phase boundaries.
