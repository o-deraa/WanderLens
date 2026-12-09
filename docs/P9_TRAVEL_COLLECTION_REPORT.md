# P9 Travel Collection — Implementation Report

## P9.9 addendum — Traveler Profile, All category, AI journal summary

Implemented on `feat/p9-travel-collection` on top of the P9 work below, uncommitted.

- **Local Traveler Profile** (DataStore + Room statistics). Editable display name, bio, avatar
  (a copy in app-private `files/avatar`), interests, preferred language and transport, with an
  explicit **Reset profile** that clears only the profile and its avatar — never the collection.
  Every statistic (trips, places, discoveries, journal, active/completed quests, XP, level,
  achievements) is read from the repositories' own flows; nothing is hardcoded and an empty
  collection shows zeros. Reachable from the Profile tab / avatar action.
- **Preferences are defaults only.** The Planner applies the preferred transport only to an
  untouched draft; the journal summary uses the preferred language. An explicit setting in a
  request always wins.
- **No upload.** The profile, bio and avatar are never sent to an AI provider. There is no
  login, account, password or cloud sync, and none is offered in the UI.
- **Trips → All category.** Default tab, a unified feed built from the records already observed
  by the repositories (no second table, no extra query). Sorted newest-first with a stable
  tiebreak, each row names its category, search spans all categories, and each row opens the
  existing detail surface. Save/edit/delete show up immediately because the feed is derived
  from Flow state, not stored.
- **AI journal summarisation finished.** `POST /api/v1/ai/journal/summarise` with a
  server-controlled instruction; the request schema is `extra="forbid"` so a client cannot
  supply one. The Android side shows a consent dialog before anything leaves the device and
  writes the result to `ai_summary` only — the user's `body` is never touched.
- **Clear all vs reset** are separate, each behind its own confirmation, and neither touches
  provider credentials or backend quotas.

New tests: 8 feed/aggregation tests (`CollectionFeedTest`), 6 profile persistence tests
(`ProfileStoreTest`, real DataStore under Robolectric), and 6 backend tests (`test_journal.py`)
covering the forbidden instruction field, an empty-model-answer error and the "not modified"
message.

**Verification:** backend **404 passed**; Android **422 passed**; `assembleDebug` PASS;
`lintDebug` 0 errors. APK installed; app launches and the profile/DataStore/DB are present with
no `FATAL` in logcat. Interactive device acceptance remains **BLOCKED** (the MIUI build rejects
shell input injection) and is left to the project owner.

## P8 checkpoint and main merge

- P8 committed as `8c0cf36` — `feat: implement AI adventure quests and gamification` on
  `feat/p8-adventure-mode`, pushed to origin.
- `origin/main` was at `cbbf9d5` (P2), which is an **ancestor** of the P8 branch, so the merge
  was a clean **fast-forward** — no merge commit, no conflict, nothing discarded.
- `git log cbbf9d5..feat/p8-adventure-mode` lists all nine P3–P8 commits, so the merged `main`
  contains the complete P3 → P8 lineage.
- Quality gates re-run on `main` before pushing: backend 398 passed, Android build/tests/lint
  clean.
- `main` pushed as `cbbf9d5..8c0cf36`; local and remote `main` both resolve to
  `8c0cf36a068e53bf148df0fc73999393ffbabf3c`.
- P9 branch `feat/p9-travel-collection` created from that commit. Previous feature branches
  were left in place.
- No credentials, `local.properties`, `.venv`, quota SQLite files, build output, or IDE scratch
  directories are tracked; all are ignored and were verified as untracked before the commit.

## Database (P9.0)

Room 2.8.5 with KSP, one `WanderLensDatabase` (`wanderlens.db`), one process-wide instance via
`WanderLensDatabase.get(context)`.

| Table | Key | Notes |
|---|---|---|
| `saved_places` | `place_id` | `INSERT OR IGNORE` is the duplicate rule |
| `saved_trips` | `trip_id` | settings, origin, and the route snapshot JSON |
| `saved_trip_stops` | `(trip_id, position)` | FK cascade; position is the user's order |
| `quests` | `quest_id` | status, category, difficulty, provider destination |
| `quest_objectives` | `(quest_id, objective_id)` | FK cascade; evidence summary only |
| `quest_completions` | `quest_id` | **the reward**: a second insert cannot succeed |
| `quest_achievements` | `achievement_id` | `INSERT OR IGNORE` keeps the first unlock time |
| `discoveries` | `discovery_id` | kind, provenance, qualitative uncertainty |
| `journal_entries` | `entry_id` | `ai_summary` kept apart from `body` |

**Transactionality.** Trip stops are replaced inside `SavedTripDao.replace` (delete + insert in
one `@Transaction`). Quest completion and its reward insert run inside `db.withTransaction`, and
the objective update is conditional (`... WHERE is_completed = 0`), so a second caller changes
zero rows and cannot re-award.

**No main-thread IO.** Every DAO method is `suspend` or returns a `Flow`; Room dispatches on its
own executor.

**Migrations.** Version 1 exports a schema to `app/schemas`. Destructive migration is not
configured, so a future version bump without a `Migration` fails loudly rather than dropping
user data. The backend's SQLite quota file is untouched by all of this.

## Collection features (P9.1–P9.6)

- **Saved places** — save, unsave, list, search (name/address/notes), notes, delete. A Save
  action appears in Explore place details and reflects the real saved state via an observed id
  set. Nothing is saved automatically from a recommendation.
- **Saved trips** — the active trip autosaves on every draft mutation and on generation. Trip,
  origin, transport, visit durations, departure time, budget, generated title/summary, geometry,
  legs, totals, grounding and stale flag all persist. Duplicate, rename, delete and resume are
  supported. **Resume restores the stored snapshot and never triggers an AI or routing call.**
- **Quest persistence** — `RoomQuestRepository` implements the existing `QuestRepository`
  interface; the P8 state machine, five-active ceiling, GPS rules (±50 m accuracy, 60 s
  freshness, 100 m radius) and evidence distinctions are unchanged. XP, levels and achievements
  are derived from stored completion rows, so they survive a restart and cannot double-award.
- **Discoveries** — Lens analyses, landmarks, food, translations and guide text can be saved
  with structured text, provenance and qualitative confidence. Raw images, EXIF, audio and
  coordinate traces are never stored. Saved guide text stays readable offline.
- **Travel journal** — create, edit, search, delete, with optional trip linkage. An AI summary
  is written to `ai_summary` only; it can never overwrite the user's `body`. Manual journal
  works entirely offline.
- **Dashboard** — the Trips placeholder is replaced by real tabs (Trips / Places / Discoveries /
  Journal / Adventure), search, honest empty states, detail actions, and confirmed deletions.

## Privacy and data lifecycle

- Everything is in app-private storage; no cloud sync, no account, no external database.
- `android:allowBackup="false"` is already set, so these records are not auto-backed up.
- **Clear all local travel data** is one confirmed action, executed in a single transaction. It
  deletes only app content — provider credentials live in `backend/.env` and `local.properties`,
  and the backend quota counter lives in the backend's own SQLite file, so neither is touched.
- **Local data is lost on uninstall or on "clear app data"**, which deletes `wanderlens.db`.

## Test results

| Check | Result |
|---|---|
| Backend `pytest` | **398 passed**, 0 failed |
| Android `testDebugUnitTest` | **407 passed**, 0 failed (384 in P8 + 23 new persistence tests) |
| `:app:assembleDebug` | PASS |
| `:app:lintDebug` | PASS — **0 errors** |

The persistence tests run the real Room/SQLite stack under Robolectric (`CollectionRepositoryTest`,
23 tests): duplicate save refused, notes/search, stop order and settings restored, route snapshot
restored without regeneration, re-save replaces instead of duplicating, duplicate/rename/delete,
stale flag, quest progress surviving a reopen, XP awarded once, five concurrent completions
awarding exactly one, achievements restored from records, abandonment earning nothing, five-active
ceiling, self-reported provenance preserved, discovery provenance/notes, AI summary not replacing
body, journal CRUD, clear-all, and FK cascade.

## Device verification — PARTIAL / BLOCKED

- The APK installed and launched with no `FATAL`/`SQLiteException` in logcat.
- `wanderlens.db` was created on-device and **survived a force-stop + relaunch** (the file and its
  WAL were still present, Room reopened the existing schema without a destructive reset).
- **BLOCKED:** the connected device is a MIUI build that rejects shell input injection
  (`INJECT_EVENTS` permission), so no tap/text interaction is possible from the tooling. An
  interactive save → force-stop → relaunch persistence check could therefore **not** be performed
  by the agent. This is reported as BLOCKED, not PASS. The owner must confirm it manually.

## Manual acceptance checklist

1. Save a place from Explore details; the button reads "Saved"; it appears under Trips → Places.
2. Force-stop the app, relaunch: the saved place is still there (real persistence).
3. Build a trip, let it save, force-stop, relaunch: the trip is restored with its stored route.
4. Resume a saved trip from Trips: the draft and plan return with **no** network request.
5. Duplicate, rename and delete a trip; deletion asks first.
6. Accept and complete a quest, force-stop, relaunch: XP, level and achievements are intact.
7. Save a Lens analysis and a guide; find both under Discoveries and reopen the guide offline.
8. Write a journal entry; request an AI summary and confirm your own text is unchanged.
9. Clear all local travel data: everything disappears, and quests reset to none.
10. Confirm `backend/.env` and the backend quota file are untouched by step 9.

## Remaining limitations

- Quest generation and validation still require the backend; collection features do not.
- A saved route is a snapshot, not a claim about current road or opening conditions.
- The AI journal summary is implemented at the repository level (`setAiSummary`) but the
  dashboard exposes only write/edit/delete and the local fields; wiring the summarise button to
  the backend is the remaining piece of P9.5.
- No cloud sync, no accounts, no leaderboard — by design.
- Interactive on-device acceptance is blocked on this device; see above.

## Git status

P8 is committed, pushed and merged into `main` (fast-forward, pushed). All P9 work is
**uncommitted** on `feat/p9-travel-collection`, created from the updated `main`. No P9 commit,
push or merge was performed, per the phase boundaries.
