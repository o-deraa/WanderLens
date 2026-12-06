# WanderLens — P1 Audit Report & Context Handover

**Initial audit:** 2026-12-06
**Last revised:** 2026-12-06 (post-remediation revision)
**Application ID / namespace:** `com.deradoesstuff.wanderlens`
**Repository:** `https://github.com/o-deraa/WanderLens.git`

> [!NOTE]
> This document is retained as a historical record of the initial P1 audit.
> Sections marked **"Remediation status"** were added during the follow-up
> remediation pass and record what was fixed, what was re-verified, and what
> remains open. Original findings are preserved rather than deleted.

---

## 1. Executive Summary

WanderLens is an Android AI-powered open-world travel companion app. At the time
of the initial audit the project was an unversioned local directory; it has since
been initialised as a Git repository, published to GitHub, and audited.

**Initial audit verdict:** `READY FOR P2 WITH CONDITIONS`
**Post-remediation verdict:** `READY FOR P2` (with two open, non-blocking items — see §20)

Summary of the situation:

- The P1 scaffold compiles, passes its unit tests, and passes Android Lint with
  0 errors.
- The architecture (single-activity Compose + Navigation Compose + MVVM with
  `StateFlow`) is a sound foundation for P2.
- The initial audit's most serious finding — a missing Gradle Wrapper — has been
  **resolved and verified**.
- **No runtime (device/emulator) verification has been performed.** The initial
  audit incorrectly described static source inspection as a "UI smoke test"; that
  claim is retracted in §11.

---

## 2. Repository Information

| Field | Value |
|---|---|
| Repository URL | `https://github.com/o-deraa/WanderLens.git` |
| Default branch | `main` |
| Baseline commit | `d4d86e76d518b1025a867570eeb88265ee8b3aa1` (`feat: initialize WanderLens Android foundation`) |
| Baseline remote hash | `d4d86e76d518b1025a867570eeb88265ee8b3aa1` (identical) |
| Remote tracking | `main` → `origin/main`, up to date |
| Remote content before first push | Empty (no branches, no commits) |

**Remediation status — Git working tree.**

The initial audit stated both "working tree clean" *and* "`docs/P1_AUDIT_REPORT.md`
staged". Both statements were true at different moments and the report conflated
them. The precise sequence was:

1. Baseline commit `d4d86e7` created and pushed → working tree clean at that instant.
2. `docs/P1_AUDIT_REPORT.md` written and staged → working tree no longer clean.
3. The report was then published describing state (1).

At the start of the remediation pass the actual state was:

```
On branch main, up to date with 'origin/main'
Changes to be committed:  new file: docs/P1_AUDIT_REPORT.md
```

A remediation branch `fix/p1-foundation` was created from `main` without
discarding that staged file. No commits were created during remediation.

---

## 3. Development Environment

Confirmed at audit time:

| Item | Value |
|---|---|
| OS | Windows 11 (64-bit, `10.0 amd64`) |
| JDK | Oracle JDK 21 (`21+35-LTS-2513`) |
| Gradle JVM | JDK 21 (via `JAVA_HOME`; no `org.gradle.java.home` pin) |
| Gradle | 9.5.0 (Wrapper) |
| AGP | 9.3.3 |
| Kotlin (app) | 2.2.21 |
| Kotlin (Gradle-embedded, build scripts only) | 2.3.20 |
| Android Studio | 2026.1.3 |
| Android SDK Platform | 36 |
| Android SDK location | Configured locally in `local.properties` (not committed, not reproduced here) |
| Emulators / devices | **None attached** (`adb devices -l` → empty list) |

> Machine-specific paths (SDK location, JDK location, OS user name, Git author
> email) are deliberately omitted from this document.

---

## 4. Actual Technology Stack

| Layer | Technology | Version | Status |
|---|---|---|---|
| Language | Kotlin | 2.2.21 | Implemented |
| Build | Gradle (Wrapper) + Kotlin DSL + version catalog | 9.5.0 | Implemented |
| Build plugin | Android Gradle Plugin | 9.3.3 | Implemented |
| UI toolkit | Jetpack Compose (BOM) | 2025.05.01 | Implemented |
| Design system | Material 3 | via BOM | Implemented |
| Navigation | Navigation Compose | 2.9.0 | Implemented |
| State | ViewModel + StateFlow + lifecycle-runtime-compose | 2.9.0 | Implemented |
| Unit test | JUnit 4 | 4.13.2 | Implemented |
| Instrumented test | — | — | Not present |
| Maps | — | — | Proposed (P2) |
| Location | — | — | Proposed (P2) |
| Sensors | — | — | Proposed (P2) |
| Camera | — | — | Proposed (P6) |
| Backend / AI | — | — | Proposed (P4/P5) |
| Persistence | — | — | Proposed (P9) |

**Declared vs. effective.** All versions above are *declared* in
`gradle/libs.versions.toml` / `app/build.gradle.kts`. The **effective** versions
were confirmed by a real build: `compileDebugKotlin` resolved the Compose BOM and
compiled against Material 3, Navigation 2.9.0 and Lifecycle 2.9.0 with no
resolution conflicts, and `lintDebug` reported no `GradleDependency` errors. No
`dependencyInsight` resolution report was captured, so exact resolved patch
versions of transitive Compose artifacts were not individually enumerated.

---

## 5. Project Directory Structure

```
WanderLens/
├── .gitignore
├── AGENTS.md
├── README.md
├── build.gradle.kts
├── gradle.properties
├── settings.gradle.kts
├── gradlew                      # restored during remediation
├── gradlew.bat                  # restored during remediation
├── docs/
│   ├── P1_AUDIT_REPORT.md
│   ├── P2_IMPLEMENTATION_PLAN.md
│   └── ROADMAP.md
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
│       ├── gradle-wrapper.jar        # restored during remediation
│       └── gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/com/deradoesstuff/wanderlens/
        │   │   ├── MainActivity.kt
        │   │   ├── core/
        │   │   │   ├── common/UiState.kt
        │   │   │   ├── designsystem/{FeatureScreen.kt, Theme.kt}
        │   │   │   └── navigation/{Destination.kt, WanderLensApp.kt}
        │   │   └── feature/explore/{ExploreScreen.kt, ExploreViewModel.kt}
        │   └── res/
        │       ├── drawable/ic_wanderlens.xml
        │       └── values/{strings.xml, themes.xml}
        └── test/java/com/deradoesstuff/wanderlens/DestinationTest.kt
```

There is no `androidTest` source set, no `domain/`, `data/`, `network/`, or
`database/` package. Those layers do not exist yet and must not be described as
implemented.

---

## 6. Important Files and Responsibilities

| File | Responsibility |
|---|---|
| `AGENTS.md` | Contributor rules: preserve namespace, work phase by phase, secrets server-side, no invented geographic data, record real build outcomes. |
| `README.md` | Setup + status. Corrected during remediation (§13). |
| `docs/ROADMAP.md` | Phase plan P1–P10 and the P1 acceptance checklist. |
| `settings.gradle.kts` | Repositories (`google`, `mavenCentral`, `gradlePluginPortal`), `FAIL_ON_PROJECT_REPOS`, Foojay toolchain resolver 0.10.0, `rootProject.name`, `include(":app")`. |
| `build.gradle.kts` (root) | Declares the three plugins with `apply false`. |
| `app/build.gradle.kts` | `namespace`/`applicationId` = `com.deradoesstuff.wanderlens`; `compileSdk 36`, `minSdk 26`, `targetSdk 36`; `versionCode 1`, `versionName "0.1.0"`; `buildFeatures { compose = true }`; Java 21 source/target; `kotlin { jvmToolchain(21) }`; dependency list. |
| `gradle.properties` | JVM args, AndroidX, `nonTransitiveRClass`, plus AGP 9 compatibility flags (`android.builtInKotlin=false`, `android.newDsl=false`, …). |
| `gradle/libs.versions.toml` | Single source of truth for versions. |
| `gradle/wrapper/gradle-wrapper.properties` | `gradle-9.5.0-bin.zip` + `distributionSha256Sum` + `validateDistributionUrl=true`. |
| `AndroidManifest.xml` | One exported `MainActivity` with `MAIN`/`LAUNCHER`; `allowBackup="false"`; `supportsRtl="true"`; **zero permissions**. |
| `MainActivity.kt` | `ComponentActivity`; `enableEdgeToEdge()`; `setContent { WanderLensTheme { WanderLensApp() } }`. |
| `Destination.kt` | 7 destinations; `tabs` = the 5 bottom-nav destinations starting with `EXPLORE`. |
| `WanderLensApp.kt` | `Scaffold` + `TopAppBar` (dynamic title, back button on non-tab destinations, profile action) + `NavigationBar` + `NavHost`. |
| `ExploreScreen.kt` | Scrollable Explore layout: label, headline, `OutlinedTextField` bound to the ViewModel, static "map workspace" card, two action buttons, footer. |
| `ExploreViewModel.kt` | `MutableStateFlow<String>` query, exposed as read-only `StateFlow`, `updateQuery()`. |
| `FeatureScreen.kt` | Shared placeholder composable ("Not implemented yet"). |
| `Theme.kt` | `lightColorScheme` / `darkColorScheme` (primary `#23634F` / `#9BD4B9`) + `WanderLensTheme(dark = isSystemInDarkTheme())`. |
| `UiState.kt` | `Idle` / `Loading` / `Empty` / `Success<T>` / `Error`. |
| `DestinationTest.kt` | Two JUnit tests: route uniqueness, tab list shape. |

---

## 7. Current Application Architecture

- **Entry point:** single `MainActivity`. No `Application` subclass.
- **UI:** Jetpack Compose, Material 3, edge-to-edge.
- **Navigation:** Navigation Compose `NavHost` with a flat graph. Tab navigation
  uses `popUpTo(startDestination) { saveState = true }` +
  `launchSingleTop = true` + `restoreState = true`. Non-tab destinations use a
  plain `navigate(route)` so the system back stack returns to the previous tab.
- **State:** `ExploreViewModel` owns `MutableStateFlow`, exposed as `StateFlow`,
  collected with `collectAsStateWithLifecycle()`. `viewModel()` is used directly
  as the default parameter of `ExploreScreen` — no DI container.
- **Separation:** `core/` (common, designsystem, navigation) is independent of
  `feature/`. There is no data or domain layer.
- **Coroutines:** none yet beyond StateFlow; no `viewModelScope` usage.
- **Error handling:** `UiState.Error` exists but is unused; no error paths implemented.

**Suitability as a foundation:** good. The pieces P2 needs (a scrollable Explore
surface to host a map, a ViewModel to own location state, a `UiState` type for
loading/error) already exist and are correctly wired. What is missing is the
platform layer (map, location, sensors) and any abstraction over it.

---

## 8. Feature Implementation Matrix

| Feature | Status | Evidence |
|---|---|---|
| Explore screen | `PARTIALLY IMPLEMENTED` | `ExploreScreen.kt` — real layout, real text input, ViewModel-bound. Map area is a static card. |
| Explore search | `PLACEHOLDER` | Field updates `ExploreViewModel.query` only; supporting text says "Draft only". |
| AI Planner | `PLACEHOLDER` | `FeatureScreen("Plan your adventure", "P5 · AI Adventure Planner", …)` |
| Travel Lens | `PLACEHOLDER` | `FeatureScreen(… "P6 · Travel Lens" …)` |
| Side Quest | `PLACEHOLDER` | `FeatureScreen(… "P8 · Side Quest" …)` |
| Trips / Collection | `PLACEHOLDER` | `FeatureScreen(… "P9 · Travel Collection" …)` |
| Profile | `PLACEHOLDER` | `FeatureScreen(… "P9 · Preferences" …)` |
| Tour Guide | `PLACEHOLDER` | `FeatureScreen(… "P7 · Tour Guide" …)` |
| Bottom navigation | `IMPLEMENTED` | `WanderLensApp.kt`, 5 tabs, state save/restore. |
| Top bar / back / profile | `IMPLEMENTED` | `WanderLensApp.kt`. |
| Theme (light/dark) | `IMPLEMENTED` | `Theme.kt` follows `isSystemInDarkTheme()`. |
| Edge-to-edge | `IMPLEMENTED` | `enableEdgeToEdge()` in `MainActivity`. |
| Shared `UiState` | `IMPLEMENTED` (unused) | `UiState.kt`. |
| Navigation unit tests | `IMPLEMENTED` | `DestinationTest.kt`, 2 tests. |
| Maps / GPS / sensors / camera / AI / persistence | `NOT STARTED` | Out of P1 scope. |
| Device runtime behaviour | `UNVERIFIED` | No device attached — see §11. |

---

## 9. Dependencies and Compatibility

Declared in `gradle/libs.versions.toml`:

| Dependency | Version | Purpose | Used? |
|---|---|---|---|
| `androidx.core:core-ktx` | 1.16.0 | Kotlin extensions | Yes (transitively; no direct call in P1 source) |
| `androidx.activity:activity-compose` | 1.10.1 | `setContent`, `enableEdgeToEdge` | Yes |
| `androidx.compose:compose-bom` | 2025.05.01 | Aligns Compose artifacts | Yes |
| `androidx.compose.ui:ui` | BOM | Compose core | Yes |
| `androidx.compose.ui:ui-tooling-preview` | BOM | `@Preview` | Yes |
| `androidx.compose.material3:material3` | BOM | M3 components | Yes |
| `androidx.compose.material:material-icons-core` | BOM | `Icons.Default.*` | Yes |
| `androidx.navigation:navigation-compose` | 2.9.0 | NavHost | Yes |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | 2.9.0 | `viewModel()` | Yes |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.9.0 | `collectAsStateWithLifecycle` | Yes |
| `androidx.compose.ui:ui-tooling` (debug) | BOM | Preview tooling | Yes (debug) |
| `junit:junit` (test) | 4.13.2 | Unit tests | Yes |

Plugins: `com.android.application` 9.3.3, `org.jetbrains.kotlin.android` 2.2.21,
`org.jetbrains.kotlin.plugin.compose` 2.2.21, plus
`org.gradle.toolchains.foojay-resolver-convention` 0.10.0 in settings.

Findings:

- No duplicate, conflicting, or unused dependencies detected.
- `core-ktx` is declared but not directly referenced by P1 source; it is a
  standard baseline dependency and will be used in P2 (permission APIs). Keep.
- No dependency is missing for the current source.
- **Do not upgrade** anything during P1 remediation. Lint's "newer version
  available" warnings are informational only.

---

## 10. Permissions and Sensors

| Capability | Declared | Implemented |
|---|---|---|
| `INTERNET` | No | No |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` | No | No |
| `ACCESS_BACKGROUND_LOCATION` | No | No |
| `CAMERA` | No | No |
| `RECORD_AUDIO` | No | No |
| `ACTIVITY_RECOGNITION` | No | No |
| Fused Location Provider | — | No |
| `SensorManager` | — | No |
| Accelerometer / Gyroscope / Magnetometer / Rotation Vector / Step Counter | — | No |
| CameraX | — | No |

The manifest declares **no permissions at all**, which is correct for P1. Nothing
is prematurely declared.

---

## 11. Build, Test, and Lint Results

### 11.1 Initial audit (IDE/system Gradle — NOT the repository Wrapper)

The first audit ran the tasks through Android Studio's Gradle integration using a
locally installed Gradle, **not** `./gradlew`, because the wrapper did not exist.
Those results were real but not reproducible by a third party from the repository
alone. They are therefore recorded as **superseded**.

### 11.2 Remediation verification (Gradle Wrapper — authoritative)

Executed with `.\gradlew.bat` from the project root.

| Command | Exit code | Result | Notes |
|---|---|---|---|
| `.\gradlew.bat --version` | 0 | **PASS** | Gradle 9.5.0; Launcher JVM 21 (Oracle JDK 21); OS Windows 11 amd64 |
| `.\gradlew.bat :app:assembleDebug` | 0 | **PASS** | `BUILD SUCCESSFUL in 25s`, 36 tasks executed |
| `.\gradlew.bat :app:testDebugUnitTest` | 0 | **PASS** | `BUILD SUCCESSFUL`, **2 tests completed, 0 failures** |
| `.\gradlew.bat :app:lintDebug` | 0 | **PASS** | `BUILD SUCCESSFUL`; report `app/build/reports/lint-results-debug.html` |
| Device / emulator smoke test | — | **NOT RUN** | `adb devices -l` returned an empty device list |

**Lint detail — `0 errors, 13 warnings`.** Lint must not be described as
"clean". The 13 warnings break down as:

| Count | Issue | Nature |
|---|---|---|
| 1 | `OldTargetApi` (`targetSdk 36`) | Informational — a newer API level exists |
| 2 | `AndroidGradlePluginVersion` (Gradle 9.5.0, AGP 9.3.3) | Informational — newer versions exist |
| 6 | `GradleDependency` (compileSdk 36, core-ktx, activity-compose, compose-bom, navigation, lifecycle ×2) | Informational — newer versions exist |
| 2 | `NewerVersionAvailable` (kotlin.android, kotlin.plugin.compose) | Informational — newer versions exist |
| 1 | `DataExtractionRules` | **Actionable** — `android:allowBackup` is deprecated on Android 12+ |
| 1 | `DataExtractionRules` (explanation section counted separately in report) | — |

Only **one** warning is a genuine code/manifest concern (`DataExtractionRules`);
the other twelve are "a newer version exists" notices that must not trigger
upgrades on their own.

### 11.3 Compiler warnings observed

From `:app:compileDebugKotlin`:

```
w: WanderLensApp.kt:23: 'val Icons.Filled.ArrowBack' is deprecated.
   Use the AutoMirrored version at Icons.AutoMirrored.Filled.ArrowBack.
w: WanderLensApp.kt:28: 'val Icons.Filled.List' is deprecated.
   Use the AutoMirrored version at Icons.AutoMirrored.Filled.List.
```

From `:app:stripDebugDebugSymbols`:

```
Unable to strip the following libraries, packaging them as they are:
libandroidx.graphics.path.so
```

Both are non-fatal. The first is a real (low-severity) code issue; the second is a
benign packaging notice for a transitive native library.

### 11.4 Gradle / AGP deprecation warnings

The build emits a block of AGP 9 warnings for the compatibility flags in
`gradle.properties`:

- `android.usesSdkInManifest.disallowed=false`
- `android.sdk.defaultTargetSdkToCompileSdkIfUnset=false`
- `android.enableAppCompileTimeRClass=false`
- `android.builtInKotlin=false`
- `android.newDsl=false`
- `android.r8.optimizedResourceShrinking=false`
- `android.defaults.buildfeatures.resvalues=true`

Each says "…is deprecated. The current default is '…'. It will be removed in
version 10.0 of the Android Gradle plugin." Because `android.newDsl=false` is
set, the build also warns that `applicationVariants` / `testVariants` /
`unitTestVariants` are obsolete. These are **AGP 9 migration switches**; removing
them is an AGP 10 migration task, not a P1 task.

### 11.5 Static analysis vs. runtime — an explicit correction

The initial audit listed "UI Navigation Smoke Test — Visual & Layout Inspection —
PASS". **That was wrong.** Reading `WanderLensApp.kt` proves the navigation graph
is *defined*; it proves nothing about whether the app launches, renders, or
navigates at runtime. This has been reclassified:

- **Static source inspection:** performed (this document).
- **APK compilation:** performed — PASS.
- **Emulator runtime verification:** **NOT RUN** (no AVD running).
- **Physical-device runtime verification:** **NOT RUN** (no device attached).

---

## 12. Security and Privacy Findings

Current state — no vulnerabilities found:

1. **No secrets.** No API keys, tokens, passwords, keystores, or `.env` files in
   the working tree.
2. **`.gitignore` coverage** verified effective by `git status --ignored`:
   `.gradle/`, `.idea/`, `build/`, `app/build/`, `local.properties` are all
   ignored; `*.jks`, `*.keystore`, `.env*`, `*.iml`, `/captures/` are covered by
   rules.
3. **No machine-specific paths committed.** `org.gradle.java.home` was removed
   from `gradle.properties` before the baseline commit.
4. **Backup disabled.** `android:allowBackup="false"`.
5. **No exported components beyond the launcher activity**, which is correctly
   `android:exported="true"` with a `MAIN`/`LAUNCHER` intent filter (required).
6. **No cleartext/network configuration**, because no network code exists yet.
7. **No permission over-request.**

Future risks to plan for (not current defects):

- Location data must not be logged or persisted without explicit user intent.
- Camera frames sent to an AI provider need a documented retention policy.
- API credentials for maps/AI must live on a backend, never in the APK.

---

## 13. Documentation Findings

| Document | Initial issue | Remediation status |
|---|---|---|
| `README.md` | Claimed Gradle 8.13 / AGP 8.13.0 / Java 17; claimed the wrapper was missing and gave instructions to regenerate it; stated build/tests were never executed. | **FIXED** — rewritten against the verified toolchain (Gradle 9.5.0 / AGP 9.3.3 / JDK 21 / Kotlin 2.2.21), wrapper instructions removed, verification table added, status split into Implemented / Partially / Placeholder / Not implemented. |
| `AGENTS.md` | Accurate; no conflicts with the code. | **No change needed.** |
| `docs/ROADMAP.md` | Phase plan accurate. Its P1 acceptance checklist still shows unchecked boxes despite builds now passing, and it does not mention runtime verification. | **Deferred** — see §14 FINDING-05. |
| `docs/P1_AUDIT_REPORT.md` | Contained a Git author email, absolute SDK/JDK paths, an incorrect "clean tree" claim, an incorrect "UI smoke test PASS" claim, and undifferentiated declared/effective versions. | **FIXED** — this revision. |

---

## 14. Known Issues and Technical Debt

| ID | Severity | Description | Evidence | Affected files | Recommended action | Blocks P2? |
|---|---|---|---|---|---|---|
| **FINDING-01** | `HIGH` → **RESOLVED** | Gradle Wrapper binaries were missing, so the build was not reproducible from the repository. | `gradlew`, `gradlew.bat`, `gradle-wrapper.jar` absent; `README.md` told users to generate them. | root, `gradle/wrapper/` | Generated with a trusted Gradle 9.5.0 distribution; `distributionSha256Sum` pinned; `--version`, `assembleDebug`, `testDebugUnitTest`, `lintDebug` all re-run through the wrapper. | No — resolved |
| **FINDING-02** | `MEDIUM` → **RESOLVED** | `README.md` documented a different toolchain than the project actually used. | Gradle 8.13 / Java 17 in README vs. Gradle 9.5.0 / JDK 21 in config. | `README.md` | Rewritten against verified values. | No — resolved |
| **FINDING-03** | `MEDIUM` → **RESOLVED** | Audit report leaked machine-specific data and made two incorrect verification claims. | Author email, absolute SDK path, "clean tree", "smoke test PASS". | `docs/P1_AUDIT_REPORT.md` | Sanitised; claims corrected; declared vs. effective versions separated. | No — resolved |
| **FINDING-04** | `MEDIUM` | **No runtime verification exists.** Nobody has launched this app on a device or emulator. Navigation, theme switching, and edge-to-edge are unproven at runtime. | `adb devices -l` → empty. | — | Run the manual checklist in §11.5 on an API 26+ emulator, then a physical device. | **Yes** (soft) — P2.1 must be smoke-tested on a device anyway |
| **FINDING-05** | `LOW` | `docs/ROADMAP.md` P1 checklist still shows all boxes unchecked. | `docs/ROADMAP.md` | `docs/ROADMAP.md` | Update the checklist once runtime verification is done. Not changed during remediation to avoid editing roadmap scope. | No |
| **FINDING-06** | `LOW` | Deprecated Material icons. | `compileDebugKotlin` warnings at `WanderLensApp.kt:23,28`. | `core/navigation/WanderLensApp.kt` | Replace with `Icons.AutoMirrored.Filled.ArrowBack` / `.List`. Requires adding `material-icons-core` AutoMirrored access (already available). | No |
| **FINDING-07** | `LOW` | `android:allowBackup="false"` is deprecated on Android 12+; no `dataExtractionRules`. | Lint `DataExtractionRules`. | `AndroidManifest.xml` | Add `android:dataExtractionRules` + `fullBackupContent` XML when backup policy is decided. | No |
| **FINDING-08** | `LOW` | Seven AGP 9 compatibility flags in `gradle.properties` produce deprecation warnings and will be removed in AGP 10. | Build log warnings. | `gradle.properties` | Plan an AGP 10 migration after P2 stabilises. Do **not** remove them now — `android.builtInKotlin=false` and `android.newDsl=false` are load-bearing for the current plugin setup. | No |
| **FINDING-09** | `LOW` | `core-ktx` declared but not directly used yet. | No `androidx.core` import in P1 source. | `app/build.gradle.kts` | Keep — required by P2 permission APIs. | No |
| **FINDING-10** | `LOW` | `UiState` exists but is unused; there is no established loading/error UI pattern. | `core/common/UiState.kt`; `ExploreScreen` uses raw state. | `core/common/UiState.kt` | Adopt `UiState` for map/location state in P2 rather than inventing a second pattern. | No |

---

## 15. P1 Acceptance Criteria

Distinguishing *source-code completeness* from *verified behaviour*:

| Criterion | Source complete | Verified |
|---|---|---|
| Gradle sync succeeds | Yes | **Yes** (Wrapper-based configure + build) |
| Debug build succeeds | Yes | **Yes** (`:app:assembleDebug`, exit 0) |
| Unit tests run | Yes | **Yes** (2/2 pass) |
| Lint runs | Yes | **Yes** (0 errors, 13 warnings — 1 actionable) |
| App launches on device/emulator | Yes (in theory) | **No — NOT RUN** |
| 5 tabs + Profile + Guide open, Back works | Yes | **No — NOT RUN** |
| Light/dark theme renders correctly | Yes | **No — NOT RUN** |
| Edge-to-edge layout correct | Yes | **No — NOT RUN** |
| No permissions requested at launch | Yes | Yes (manifest has zero permissions) |
| No secrets tracked by Git | Yes | **Yes** (verified via `git status --ignored`) |
| Baseline published to GitHub | Yes | **Yes** (hashes match) |

P1 is **code-complete and build-verified**, and **runtime-unverified**.

---

## 16. P2 Readiness Assessment

### Reusable as-is
- `MainActivity` (single activity — the map lives inside a Compose destination).
- `WanderLensApp` navigation graph — the Explore destination already exists.
- `WanderLensTheme` — map controls and overlays can use M3 tokens.
- `ExploreViewModel` + `collectAsStateWithLifecycle` pattern.
- `UiState` — reuse for map/location loading and error.
- Version catalog — the single place to add MapLibre and Play Services Location.

### Must be created
- `core/map/` — Compose `AndroidView` host for `MapView`, lifecycle bridge,
  camera state holder.
- `core/location/` — Fused Location Provider wrapper + permission state model.
- `core/sensor/` — rotation-vector heading provider with accelerometer/magnetometer
  fallback.
- `core/permissions/` — a single place to model permission state, avoiding
  duplicated `rememberLauncherForActivityResult` logic.
- `domain/model/` — `GeoPoint`, `UserLocation`, `Heading`, `MapCamera`.
- `data/location/`, `data/sensor/` — implementations behind the `core` interfaces.

### Must be modified
- `ExploreScreen.kt` — replace the static map card with the real map host.
- `ExploreViewModel.kt` — own map/location/heading state.
- `AndroidManifest.xml` — add `INTERNET`, `ACCESS_COARSE_LOCATION`,
  `ACCESS_FINE_LOCATION` (P2.1/P2.2 only, not now).
- `gradle/libs.versions.toml` + `app/build.gradle.kts` — add two dependencies.
- `README.md`, `docs/ROADMAP.md` — record P2 status.

### Architectural prerequisites
- Decide how `MapView` lifecycle is bridged to a Compose destination
  (recommended: `DisposableEffect` + `LifecycleEventObserver`, **not** Activity
  forwarding — the map only exists while Explore is composed).
- Establish that ViewModels never hold `MapView`, `Context`-bound views, or
  `Location` callbacks across configuration changes.
- Keep "device location" and "map camera" as separate state; a fallback region
  must never be presented as the user's location.

### Dependency prerequisites
- `org.maplibre.gl:android-sdk` and `com.google.android.gms:play-services-location`
  — both added only in P2.1/P2.2.

### Build blockers
None. The wrapper is restored and the build is green.

### Risks
1. MapLibre 13.x compatibility with AGP 9.3.3 / compileSdk 36 is **not yet proven**
   in this project — must be validated by the first P2.1 build.
2. MapLibre `MapView` inside a Compose destination is a known lifecycle hazard;
   a wrong bridge produces blank maps after returning from background.
3. Google Play Services is absent on some emulator images — location must degrade
   gracefully, not crash.
4. Rotation-vector sensors are missing on some devices; a fallback is mandatory.
5. Attribution must stay visible or OpenFreeMap usage terms are violated.

### Permissions required in P2
- `INTERNET` (map tiles).
- `ACCESS_COARSE_LOCATION` + `ACCESS_FINE_LOCATION` (runtime-requested).
- **Not** `ACCESS_BACKGROUND_LOCATION` (decision D11: foreground only).

### Decisions still needed
- None blocking. All P2 technical decisions (D01–D12) are settled in
  `docs/P2_IMPLEMENTATION_PLAN.md`.

---

## 17. Recommended Next Actions

Ordered:

1. **Run the runtime checklist** (FINDING-04) on an API 26+ emulator: launch, all
   5 tabs, Profile, Guide, Back, light/dark, Logcat clean.
2. Review and commit the remediation branch `fix/p1-foundation` (wrapper files,
   `README.md`, this report, the P2 plan).
3. Merge `fix/p1-foundation` into `main` after review.
4. Create `feat/p2-maps-location-sensors`.
5. Execute **P2.1 — Map Foundation** only (see the plan), verify the build, then
   stop and review before P2.2.
6. Optionally clear FINDING-06/07 as small hygiene commits.

---

## 18. Decisions Requiring User Approval

| # | Decision | Status |
|---|---|---|
| 1 | Map SDK: MapLibre Native Android | **Approved** (D01) |
| 2 | Map provider: OpenFreeMap | **Approved** (D02) |
| 3 | Style: Liberty (`https://tiles.openfreemap.org/styles/liberty`) | **Approved** (D03) |
| 4 | Integration: `MapView` in `AndroidView` with explicit lifecycle | **Approved** (D04) |
| 5 | Location: Fused Location Provider | **Approved** (D05) |
| 6 | Orientation: Rotation Vector with accel/magnetometer fallback | **Approved** (D06) |
| 7 | DI: manual, no Hilt | **Approved** (D09) |
| 8 | Fallback camera region: Surabaya, Indonesia | **Approved** (D10) |
| 9 | Foreground-only location | **Approved** (D11) |

**Open items for the user:**

- Whether to run the device smoke test before merging remediation (recommended).
- Whether OpenFreeMap's public instance is acceptable long-term, or whether a
  self-hosted/paid tile provider should be planned before public release.

---

## 19. Assumptions and Limitations

- **No runtime verification.** No device or emulator was attached. Everything in
  §8 about *behaviour* is inferred from source, not observed.
- **No `dependencyInsight` capture.** Effective transitive patch versions of
  Compose/Material3 artifacts were not individually enumerated; only the
  BOM-managed declarations and a successful resolution were confirmed.
- **MapLibre 13.8.0 compatibility is unverified** in this project. It is the
  current stable per published metadata, but no build has consumed it yet. This
  can only be proven by adding the dependency — which is out of P1 scope.
- **Lint was run on `debug` only.** No `lintRelease` was executed.
- **No instrumented tests exist**, so `connectedAndroidTest` was not applicable.
- **Repository history is a single commit.** No branch protection or CI exists.
- **Environment facts** (JDK 21, Windows 11) describe the auditing machine; other
  machines must satisfy the same JDK 21 / SDK 36 requirements.

---

## 20. Final Verdict

### Initial audit verdict (historical)

`READY FOR P2 WITH CONDITIONS` — condition: restore the Gradle Wrapper and correct
the documentation.

### Post-remediation verdict

**`READY FOR P2`**

Evidence:

- Gradle Wrapper restored and integrity-pinned; `--version` reports Gradle 9.5.0
  on JVM 21.
- `:app:assembleDebug` → **PASS** through the wrapper.
- `:app:testDebugUnitTest` → **PASS**, 2/2 tests.
- `:app:lintDebug` → **PASS**, 0 errors / 13 warnings (1 actionable).
- Documentation corrected to match the verified toolchain.
- Audit report sanitised; incorrect verification claims retracted.
- P2 technical plan produced with all decisions settled.

Remaining caveats (non-blocking, tracked):

- FINDING-04 — no runtime smoke test has been performed.
- MapLibre 13.8.0 compatibility with AGP 9.3.3 / compileSdk 36 remains to be
  proven by the first P2.1 build.
