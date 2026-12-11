# P10 — Reference-Driven UI/UX Upgrade Report

Scope: enhance the existing polished UI with the five screenshots in `References/`. No
architectural rewrite, no new paid service, no destructive migration.

## 1. Reference mapping

The supplied screenshots are unordered and unnamed; each was identified by its content, not its
filename.

| Reference | Content | Target screen |
| --- | --- | --- |
| `Screenshot 2026-12-11 015653.png` | Map with circular photo pins over an illustrated city, pulsing "you" ring | Onboarding — location priming |
| `Screenshot 2026-12-11 015737.png` | Map with round photo markers, category chips, nearby card list | Explore — home and nearby |
| `Screenshot 2026-12-11 015821.png` | Numbered route stops, connected polyline, distance/duration header | Plan — route map |
| `Screenshot 2026-12-11 015916.png` | Card grid with image thumbnails, XP and progress bars | Quests board / Journal collection |

The fifth reference (`015851.png`) is the route/summary variant and shares the Plan treatment.

## 2. Implemented visual improvements

- **Onboarding** — the priming screen keeps its illustrated map; copy now states the four real
  benefits (nearby places, hidden gems, quests, location-aware recommendations) and the one
  privacy fact that is true (while the app is open, never background). Adds a working
  **Pick a city instead** path and persists the choice.
- **Explore** — circular photo markers on the map, image-backed nearby rows (thumbnail, name,
  address, category) and a cover photo + attribution line on place details.
- **Plan** — itinerary preview box that draws the *provider's* geometry fitted to the card with
  numbered stops, and stop thumbnails in the trip timeline.
- **Quests** — quest-row tiles now carry the destination photo when the backend resolved that
  place, falling back to the category glyph.
- **Journal / Travel Collection** — saved places and saved trips gained a 140 dp cover band.

## 3. Onboarding behaviour

- Runs before the main app on first entry for **both** authenticated and guest workspaces
  (existing `UserPrefs.onboarded` gate, unchanged).
- Permission is requested **only** after the user taps *Allow location*; both precise and
  approximate are requested and either answer is accepted.
- *Not now* and *Pick a city instead* finish onboarding without any permission.
- Denial never blocks the app: the map stays fully explorable, only the dot and Locate Me are
  unavailable.
- Completion is persisted in `UserPrefs` (SharedPreferences, per device). No DataStore change was
  needed: onboarding state is not account-scoped today and moving it would have split state across
  two stores.
- A chosen city is stored as `HomeCity(label, lat, lon)` and used **only** as the Explore initial
  viewport (`ExploreViewModel.initialCamera`). It is never a location fix, never drawn as a marker
  and never sent to a provider.

## 4. Image source strategy

Priority implemented:

1. Provider image metadata — **not available**: the Geoapify place records the app receives carry
   no photo field, so this rung is unused rather than fabricated.
2. Wikimedia/Wikipedia — implemented via `en.wikipedia.org/api/rest_v1/page/summary`.
3. Bundled illustration — the app's existing category glyphs, drawn as the fallback.

No image search engine, no scraping, no paid API, no AI-generated destination imagery.

## 5. Image matching and attribution

- Lookup is by **article title**, never by fuzzy search. A name with no article yields `null`, and
  the caller draws a placeholder. The city is deliberately *not* appended to the query: doing so
  would turn a miss into a plausible-looking wrong photo.
- `type = disambiguation` is rejected (its lead image is arbitrary).
- A summary with no thumbnail/original image yields `null`.
- `PlaceImage` carries `source`, `attribution`, `license`, `placeId` and `kind`
  (`PLACE_PHOTO` vs `REPRESENTATIVE`). Nothing renders a representative image as a photo: the
  attribution line says so explicitly.
- Place details show `"Photo: <article> · Wikipedia (CC BY-SA)"`. Quest tiles, map markers and
  collection covers reuse the same resolved `PlaceImage`, so credit and kind are never lost.

## 6. Image caching

- `PlaceImages` holds one `WikimediaImageRepository` per screen lifetime; that repository keeps an
  in-memory map (hits kept indefinitely, misses for 24 h, 512 entries) and a 3-permit semaphore, so
  a screenful of cards cannot flood the API.
- Coil 2.7 owns byte-level memory + disk caching; map markers downsample to 96 px before decode
  (`PhotoMarkerBitmap`) and cards request the `thumbnailUrl` first.
- Lookups run only for the currently relevant list (place ids or quest ids), never per visible map
  feature and never on recomposition.

## 7. Added dependencies

| Dependency | Version | Why |
| --- | --- | --- |
| `io.coil-kt:coil-compose` | 2.7.0 | Compose image loading with memory/disk cache |

Coil **3.7 was rejected**: it requires `compileSdk 37` and this project compiles against 36. Coil 2
is the compatible stable line. No other dependency was added.

## 8. Route visualisation changes

- **Itinerary preview** (`ItineraryRouteCard`): a 120 dp `Canvas` projection of
  `ItineraryOverlay.segments`, fitted to the box, drawing each segment separately and stamping the
  ordered stop numbers. When no geometry exists it prints "Route geometry unavailable" — no
  straight-line stand-in.
- **Route map**: unchanged MapLibre polyline and numbered `SymbolLayer` stops; the numbered pills
  in the card now match the map's numbering because both read `ItineraryOverlay.stops.order`.
- **Stop cards**: each timeline row shows the destination thumbnail beside the numbered pill,
  with the existing arrival/departure, visit length, travel leg and actions untouched.
- **Route progress panel** (§4.4): shows the trip title, "Stop N of M", the destination name and
  thumbnail, the leg into it and the visit length. The current stop is set **only** by tapping a
  timeline row — there is no GPS proximity detection, no automatic arrival and no turn-by-turn.
  Every number comes from the same `TripTimelineRow` list the timeline draws, so the panel cannot
  disagree with the rows.
- Routing itself is untouched: no fake turn-by-turn, no automatic arrival detection.

## 9. Quest and Journal improvements

- Quest rows: photo tile from `quest.providerDestination`, glyph when unresolved. XP, progress bar,
  category/difficulty line and the "about N min" line are unchanged. XP, state machine, GPS, photo
  validation, achievements and Room persistence are untouched.
- Journal/Collection: `CollectionCover` band on `TripCard` and only when an image resolved.
- **Collection grid** (§6.2): saved places render as a two-column `PlaceTile` grid — image first,
  title, category and provider-verified caption, one-tap delete. The last odd tile keeps its
  width via a spacer. Trips, discoveries, journal and adventure keep their list layout, because
  those rows carry text that a two-column tile would truncate.
- **Destination stamps** (§6.3): in the Achievements tab, one round stamp per **completed quest
  whose destination the provider resolved**, using that destination's own photo and falling back
  to the category glyph. Stamps are derived from `state.completed` — nothing is granted, no new
  achievement exists, and a quest that was never completed has no stamp.
- There is intentionally no statistics band: every number the brief mentions (quests,
  discoveries, distances) already exists elsewhere on these screens, and inventing a new
  aggregation would risk showing a fake figure.

## 10. Database migrations

None. No Room schema change was made; images are resolved lazily and cached in memory/Coil.

## 11. Changed files

New:
- `domain/model/PlaceImage.kt`
- `domain/repository/PlaceImageRepository.kt`
- `data/image/WikimediaImageRepository.kt`
- `data/image/PlaceImages.kt`
- `core/designsystem/PlaceImageViews.kt`
- `core/map/PhotoMarkerBitmap.kt`
- `app/src/test/.../data/image/WikimediaImageRepositoryTest.kt`

Modified:
- `core/map/WanderLensMap.kt` (photo marker source/layer + loader)
- `core/prefs/UserPrefs.kt` (`HomeCity`)
- `core/navigation/WanderLensApp.kt` (city lookup + persistence)
- `feature/onboarding/OnboardingScreen.kt` (city picker, copy)
- `feature/explore/{ExploreScreen, ExploreViewModel, NearbyDiscoveryContent, PlaceDetailsContent, ItineraryRouteCard}.kt`
- `feature/planner/TripContent.kt` (stop thumbnails)
- `feature/quest/QuestScreen.kt` (quest tiles)
- `feature/trips/TripsScreen.kt` (cover bands)
- `app/build.gradle.kts`, `gradle/libs.versions.toml`
- `app/src/test/.../core/prefs/UserPrefsTest.kt`

## 12. Test results

| Check | Command | Result |
| --- | --- | --- |
| Android unit tests | `gradlew app:testDebugUnitTest` | **471 passed, 0 failed** |
| Android build | `gradlew app:assembleDebug` | **success** |
| Android lint | `gradlew app:lintDebug` | **success, no errors** |
| Backend pytest | `cd backend; .\.venv\Scripts\python.exe -m pytest` | **419 passed** |

New tests cover:

- **Image resolution** — blank name issues no request, a real article keeps original + thumbnail
  as `PLACE_PHOTO`, a disambiguation page yields no image, a summary without a thumbnail yields
  no image, thumbnail-only payloads map to the marker URL, and the legacy `in` locale resolves to
  the `id` wiki instead of the non-existent `in.wikipedia.org`.
- **Image cache** — a hit is looked up once, a **miss is cached** (so recomposition does not
  re-ask), an empty URL is never returned as a usable image, and distinct places are resolved
  independently.
- **Route numbering** — rows keep the provider `order` rather than the list index (so the map
  markers and the timeline agree), every stop gets exactly one row, a routed leg reports minutes
  and distance, and an unrouted leg stays `null` with "unavailable" rather than becoming `0`.
- **Onboarding persistence** — `HomeCity` round-trips and clears to `null` through `UserPrefs`.

## 13. APK

`app/build/outputs/apk/debug/app-debug.apk` — installed on `X8W4RWSSTCQCSWKJ`.

## 14. Screenshots

Not captured: MIUI on this device blocks `input` injection (`SecurityException:
INJECT_EVENTS`), so the app cannot be driven to each screen from here. No screenshot is presented
as evidence of a screen that was never rendered.

## 15. Remaining limitations

- **On-device verification was limited to logcat and cache contents.** MIUI blocks input
  injection on this device, so the rendered screens were not driven or photographed. What was
  confirmed: no crashes, no image load errors, and real JPEGs (32 KB and 41 KB) written to
  `cache/image_cache`.
- Provider-supplied photo fields do not exist in the current Geoapify contract, so the first
  image rung is unimplemented rather than faked.
- Photo markers cap at 30 places per frame and are drawn at fixed zoom-independent size; no
  clustering is implemented (the cap plus the fixed-size icon keeps density acceptable).
- The itinerary preview is a fitted projection, not a live map: it has no pan/zoom and no basemap.
- Quest and collection photos resolve by place/article title only; a place whose Wikipedia title
  differs from its provider name will show a placeholder.
- Destination stamps exist only for completed quests with a provider-resolved destination, so a
  completed quest with a claimed (unresolved) destination shows no stamp.
- The route progress panel has no "next" navigation: moving stops is a tap, and the panel resets
  to the first stop when the itinerary changes.

## 16. Manual acceptance checklist

1. Fresh install → onboarding appears; **Allow location** shows the system dialog; both answers
   continue. *(interactive verification BLOCKED on this MIUI build)*
2. **Pick a city instead** → type a city → **Use city** → app opens with the map centred there, no
   "you are here" marker.
3. **Not now** → app opens on the disclosed default region.
4. Explore → a place with a Wikipedia article shows a circular photo marker and a thumbnail in the
   nearby list; a place without one keeps its dot and its placeholder row.
5. Place details → cover photo + credit line; a place with no image shows the labelled placeholder.
6. Plan → generate an itinerary → **View route** → numbered stops on the map and the preview box
   drawing the real geometry; trip timeline rows show thumbnails.
7. Quests → rows with a provider-resolved destination show a photo; others show the category glyph.
8. Journal → saved places and trips show cover bands; entries without a resolved image look
   unchanged.
9. Sign out and sign in as another account → collections are still account-scoped.

## 17. Git status

Branch `feat/p10-ui-auth-integration`, **2 commits ahead** of `origin` before this work. Nothing
from this change has been committed, pushed or merged — approval is required first.

Note: `git status` also reports deleted `References/**` files; those deletions predate this task
and were not performed by it.
