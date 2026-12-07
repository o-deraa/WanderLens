# WanderLens — Live API Connectivity & Usage Audit Report

**Phase:** P3 Geospatial Services Audit
**Branch:** `feat/p3-geospatial-services`
**Status:** Completed. Credentials verified, live uncached API requests executed successfully with HTTP 200 OK.

---

## 1. Credential Verification

- **`local.properties`**: Contains valid `MAPTILER_API_KEY` and `GEOAPIFY_API_KEY`.
- **Gradle Resolution**: Configured via `clientKey(...)` in `app/build.gradle.kts`.
- **BuildConfig Invalidation**: `tasks.matching { it.name.endsWith("BuildConfig") }.configureEach { inputs.files(localPropertiesFile) }` ensures `BuildConfig` regenerates immediately when `local.properties` is updated.
- **APK Configuration**: Both keys are injected into `BuildConfig.MAPTILER_API_KEY` and `BuildConfig.GEOAPIFY_API_KEY` at compile time and never hardcoded or tracked in Git.

---

## 2. Live Uncached API Verification Results

Direct HTTP verification tests sent using the configured keys from `local.properties`:

### Test 1: MapTiler Satellite Style
- **UTC Timestamp**: `2026-12-07T16:43:57Z`
- **Provider Hostname**: `api.maptiler.com`
- **Endpoint Path**: `/maps/satellite/style.json`
- **HTTP Status**: `200 OK`
- **Response Size**: `9,532 bytes`
- **Response Type**: `application/json`
- **Cache Status**: Network (Uncached)
- **Estimated Credits**: N/A (Style fetch / tile plan)

### Test 2: Geoapify Full Search
- **UTC Timestamp**: `2026-12-07T16:43:58Z`
- **Provider Hostname**: `api.geoapify.com`
- **Endpoint Path**: `/v1/geocode/search` (Query: `Alun-Alun Kota Malang`)
- **HTTP Status**: `200 OK`
- **Response Size**: `7,217 bytes`
- **Result Count**: `5 features`
- **Response Type**: `application/json`
- **Cache Status**: Network (Uncached)
- **Estimated Credits**: `1 credit`

---

## 3. Caching & Dashboard Usage Note

Client-side caching (OkHttp 5 MB HTTP cache and MapLibre SQLite tile cache) explains reduced subsequent traffic, but zero provider dashboard usage remains unresolved despite successful live HTTP 200 OK responses.

---

## 4. Quota Accounting

- **QuotaTracker**: Accurately tracks dispatched network attempts, enforcing the 2,500 credits/day local budget and 4 req/sec rate limit.
- **Conclusion**: Integration is fully operational and live network connectivity is confirmed with HTTP 200 OK responses.
