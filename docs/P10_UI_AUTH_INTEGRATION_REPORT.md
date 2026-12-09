# P10 — UI/UX × Authentication Integration Report

## Branches and commits

| Role | Ref | Commit |
| --- | --- | --- |
| Common ancestor | `a248182` (P9 Travel Collection) | `feat: implement persistent travel collection and traveler profile` |
| Teammate UI/UX baseline (**visual source of truth**) | `origin/main` = `bbc63eb` | `feat: apply Figma monochrome theme, Figtree font, onboarding and animated Scout mascot` |
| Authentication branch (**security/functional source of truth**) | `feat/p10-finalization` = `5d7162e` | `chore: checkpoint P10.1 authentication before UI integration` |
| Safety checkpoint of auth work | `backup/p10-auth-pre-integration` = `5d7162e` | same commit, non-destructive |
| Integration branch | `feat/p10-ui-auth-integration` = `61dcf32` | `merge: integrate P10.1 authentication into polished UI baseline` |

Both source branches were identified unambiguously. No resets, force pushes, or `-X ours/theirs` were used.

## Integration strategy

1. `feat/p10-ui-auth-integration` was created from the teammate's polished tip (`bbc63eb`) so every polished screen, token and animation is inherited untouched by default.
2. P10.1 authentication (`5d7162e`) was merged in. Overlap between the two sides was only **3 files** — everything else merged cleanly.
3. The 3 conflicts were resolved **semantically**, keeping both intents:

| File | Resolution |
| --- | --- |
| `core/navigation/WanderLensApp.kt` | Kept the polished imports/theme/nav icons, transitions and onboarding gate; kept the whole P10 session lifecycle (`AppSession`, `DeferredAuthRepository`, `AuthViewModel`, `WorkspaceGate`, `WorkspaceOwner`, workspace-scoped `WanderLensDatabase`/`ProfileStore`, `releaseWorkspace()`). |
| `feature/profile/TravelerProfileScreen.kt` | Kept the P10 `AccountCard` + `account`/`workspace`/`onChangePassword`/`onSignOut` parameters and workspace-scoped avatar store; kept the teammate's `ScoutMascot` avatar fallback driven by `completedQuests`. |
| `feature/quest/QuestViewModel.kt` | Union of both: `initialInterests` (teammate, seeds onboarding chips) **and** `preferredLanguage` / `preferredInterests` (P10.9 preference defaults). |

Cross-cutting: `AuthScreens.kt` was rewritten as a monochrome WanderLens surface (Scout header, `WanderLensTheme` tokens, `shapes.medium`, 52 dp primary button) with the P10 forms, validation, password visibility toggle and duplicate-submit guard intact.

No feature was removed because the polished branch predated it.

## Visual decisions derived from `References/`

Read from `References/Foundations/Foundations.png`, `References/Components/*` and `References/UI and Pages/*`:

- **Monochrome only.** No accent colour; `primary` is near-black ink (light) / white (dark). Auth uses `colorScheme.background`, `onSurface`, `onSurfaceVariant`, `surfaceContainerHigh`, `outlineVariant`.
- **Typography** is the Figtree ramp from `Theme.kt` (`displaySmall` for the screen title, `bodyLarge` for subtitle, `labelLarge` for button text, `labelSmall`/`labelMedium` for micro-copy).
- **Shapes** come from `WanderLensShapes` — 12 dp (`shapes.medium`) for inputs, submit button and banners.
- **Scout mascot** fronts authentication exactly as it fronts onboarding and empty states: 64 dp circular `surfaceContainerHigh` chip, `ScoutMood.Happy` for login/register, `ScoutMood.Thinking` for change-password.
- **Spacing/rhythm**: 24 dp horizontal, 28 dp vertical, 16 dp inter-section, 10 dp header stack, 52 dp primary button height — matching the onboarding page metrics.
- **Feedback** is a filled monochrome banner instead of red error text, so errors read as in-family rather than as a generic Material alarm.
- Keyboard/small-screen safety kept: one scrollable column with `imePadding()` + `statusBarsPadding()` + `navigationBarsPadding()`.

No separate visual identity was introduced for authentication; no reference functionality outside app scope was copied.

## Authentication surfaces redesigned

- **Login** — Scout header, "Welcome back", email + password, show/hide, inline validation, submit with spinner, "or" divider, Create Account, Continue as Guest.
- **Register** — same shell, "Create your account", password-confirmation and policy errors preserved.
- **Change Password** — in-place form (`AuthUiState.Screen.CHANGE_PASSWORD`), Scout `Thinking`, "changing your password signs out other devices" guidance kept.
- **Account Settings** — `AccountCard` inside the polished Traveler Profile (email, change password, sign out), guest variant unchanged.
- **Session initialisation / restoration** — `AuthState.Initializing` renders `FeatureScreen("WanderLens", "Loading", "Opening your workspace…")` inside the polished design system.
- **Session expired / unauthenticated** — routed to the redesigned auth entry screen.
- **Error and loading states** — monochrome banner + disabled/spinner submit; duplicate submissions blocked by `enabled = enabled && !loading`.

## Preserved features

Explore (map, GPS, search, POIs, routing, bottom sheets), Planner (recommendations + itinerary), Lens (camera/gallery/landmark/food/translate/Q&A), Personal Tour Guide (guide + native TTS), Quests (generation, GPS/photo validation, XP, achievements), Trips (All / Trips / Places / Discoveries / Journal / Adventure), Traveler Profile and preferences, saved places/trips/discoveries/guides, journal + AI summarisation, account management and local data isolation. Provider budgets and the Zero-Cost API Policy are untouched — no dependency or provider was added.

## Preserved security behaviour

Email/password auth, Argon2id backend hashing, opaque 32-byte session tokens (SHA-256 stored), 30-day absolute expiry + revocation, uniform 401 for wrong-password/unknown-email, per-IP **and** per-email throttling, `TokenVault` (Keystore AES-256-GCM) as the only token store, bearer token injected only on the backend OkHttp client, `require_authenticated` on every `/api/v1/ai/*` route, workspace-keyed Room/DataStore/avatar, `SessionExpired` only on an explicit 401, ViewModel store cleared and database closed before the next workspace opens.

The redesign touched presentation only — no auth, session, storage or authorization logic was altered.

## Changed files

Merge introduces P10.1 alongside the polished baseline. Highest-signal paths:

```
N  app/.../core/navigation/AppSession.kt
M  app/.../core/navigation/WanderLensApp.kt
AM app/.../feature/auth/AuthScreens.kt
N  app/.../feature/auth/AuthViewModel.kt
N  app/.../data/api/{AuthApi,AuthClientFactory}.kt, data/api/dto/AuthDto.kt
N  app/.../data/auth/{SessionManager,SessionStorage,TokenVault}.kt
N  app/.../data/local/Workspace.kt
M  app/.../data/local/WanderLensDatabase.kt
M  app/.../data/profile/ProfileStore.kt
M  app/.../data/api/AiBackendClientFactory.kt
M  app/.../data/repository/BackendAiRepository.kt
N  app/.../data/repository/{BackendAuthRepository,DeferredAuthRepository}.kt
N  app/.../domain/model/{AuthModels,AuthTime}.kt, domain/repository/AuthRepository.kt
M  app/.../feature/planner/PlannerViewModel.kt
M  app/.../feature/profile/TravelerProfileScreen.kt
M  app/.../feature/quest/QuestViewModel.kt
N  app/src/test/.../{SessionManagerTest,WorkspaceIsolationTest,AuthViewModelTest,FakeAuthRepository}.kt
N  backend/app/api/{auth_dependencies,routes/auth}.py, backend/app/schemas/auth.py
N  backend/app/services/auth/{db,security,service,throttle}.py
M  backend/app/{config,main,core/errors}.py, backend/requirements.txt
M  backend/tests/{conftest,test_grounded_endpoint}.py
N  backend/tests/test_auth.py
M  AGENTS.md, README.md, docs/ROADMAP.md
N  docs/P10_1_AUTHENTICATION_REPORT.md, docs/P10_UI_AUTH_INTEGRATION_REPORT.md
```

## Verification

All commands were actually executed on this working tree.

| Gate | Command | Result |
| --- | --- | --- |
| Backend pytest | `cd backend; .\.venv\Scripts\python.exe -m pytest` | **444 passed** in 75.89 s |
| Android compile | `:app:compileDebugKotlin` | **success** |
| Android unit tests | `:app:testDebugUnitTest` | **455 passed, 0 failed, 0 skipped** |
| Android lint | `:app:lintDebug` | **success, zero errors** |
| Debug APK | `:app:assembleDebug` | **success** |

APK: `app/build/outputs/apk/debug/app-debug.apk`

### Regression coverage

No new test was needed for the merge itself — the three resolved files are exercised by existing suites (`AuthViewModelTest`, `SessionManagerTest`, `WorkspaceIsolationTest`, `QuestViewModelTest` including the teammate's `preferredInterests`/`preferredLanguage` cases), all green.

## Device install (agent-performed)

A physical device (`X8W4RWSSTCQCSWKJ`) was connected and the integrated build was installed and launched:

```
adb install -r app/build/outputs/apk/debug/app-debug.apk   -> Success
adb reverse tcp:8000 tcp:8000                              -> UsbFfs tcp:8000 tcp:8000
backend: uvicorn app.main:app --port 8000                 -> /api/v1/health = 200
from the device: curl http://127.0.0.1:8000/api/v1/health -> 200
```

The app process is alive (`pidof com.deradoesstuff.wanderlens` -> 8656) with no new crash-buffer entries after launch. **Screen capture was blocked:** the device was locked on its always-on display and this device denies `INJECT_EVENTS` to `adb shell input` (`java.lang.SecurityException: Injecting input events requires ... INJECT_EVENTS permission`), so the login screen could not be woken, unlocked or photographed from here.

## Manual verification still required (user)

Runtime and visual acceptance is not claimed. AGENTS.md assigns physical-device testing to the user.

- Unlock the phone and confirm the rendered Login / Register / Change Password / Account Settings against `References/`.
- Keep `adb reverse tcp:8000 tcp:8000` alive (or run the backend) while testing sign-in; the reverse tunnel drops on USB reconnect.
- Confirm no auth screen briefly exposes another account's cached content on restore or account switch.
- Confirm keyboard-open layout on a small screen keeps the submit button reachable.
- Confirm light and dark themes both read correctly.
- Confirm guest entry, logout, session expiry and offline (backend unreachable) behaviour.
- Walk all main tabs for visual regressions.

## Known limitations

- Automated verification covers build, unit tests, lint and backend tests. **Runtime acceptance is not claimed.**
- Screenshot capture of the redesigned auth screens is still pending: the device refused input injection while locked (see above).
- The backend run used the checked-in `backend/.env` and serves `/api/v1/health`; AI endpoints additionally need valid `GEMINI_API_KEY` / `GROQ_API_KEY` / `GEOAPIFY_API_KEY` values there.
- Inherited, unchanged technical debt from both branches is kept as documented (e.g. deferred P3 `selectPlace` current-location crash path; quest state in memory until P9 directory store).
- Offline revocation cannot be checked; `Authenticated(offline = true)` is deliberate and documented.

## Git status

```
Branch: feat/p10-ui-auth-integration  (HEAD 61dcf32, merge commit)
Base:   bbc63eb (origin/main) + 5d7162e (feat/p10-finalization)
Unmerged paths: 0
Working tree: clean
```

`backup/p10-auth-pre-integration` and `feat/p10-finalization` still point at `5d7162e`, so the pre-integration authentication work is recoverable.

**Not pushed and not merged into `main`** — awaiting approval.
