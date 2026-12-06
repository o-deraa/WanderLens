# WanderLens — P1 Foundation
Package: `com.deradoesstuff.wanderlens`.
Android-only starter, Kotlin + Compose, single app module. No real map, AI, GPS, camera, backend or storage yet.

## Setup (Windows / Android Studio)
1. Extract ZIP. Install JDK 17 (or configure an available JDK 17 in Android Studio) and Android SDK 36.
2. This archive lacks the Gradle wrapper JAR and scripts because the creation environment could not download them. With a trusted Gradle 8.13 installation, run `gradle wrapper --gradle-version 8.13 --distribution-type bin` in this directory. Alternatively copy the complete wrapper (gradlew, gradlew.bat, gradle/wrapper/) from a fresh Android Studio project using Gradle 8.13. Do not copy its app or settings files.
3. Open this directory in Android Studio, set Gradle JDK to 17, sync and run on a device/emulator API 26+.
4. In PowerShell: ` .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug `.

## Status
Source scaffold generated; Android build, Gradle sync, and tests NOT executed in creation environment (no Android SDK/Gradle/network). Validate locally before declaring P1 complete.
No API keys or permissions are needed for P1. Do not embed secret API keys in APK or commit local.properties.

## Scope
- Material 3 light/dark theme; Explore start page; Planner, Lens, Quest, Trips, Profile, Guide placeholders.
- Navigation Compose and an example lifecycle-aware ViewModel with StateFlow.
- Shared UiState; version catalog; basic navigation unit tests.
- Manual dependency wiring for now; Hilt, Retrofit, Room and backend deferred until first use.
- API 26 minimum, compile/target 36, AGP 8.13.0, Kotlin 2.2.21, Gradle 8.13, Java 17. Pinned baseline, not latest-version claim.

See docs/ROADMAP.md and AGENTS.md.
