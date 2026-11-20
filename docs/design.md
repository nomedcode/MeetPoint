# MeetPoint — design (fair meetup finder, Kotlin, Android-first)

> The interviews and research date to 2026-11-19. Recheck time-sensitive details
> against the sources before relying on them.

## Context

**Idea source.** Instagram reel by @city_solved, episode #16 "Where Should 4 Friends Meet?" (Jakarta).
Four friends at Kota Tua, Museum MACAN, Lebak Bulus and Halim. One search run from all four at once
checks 58,540 roads, against 144,812 when searched one by one. The fair spot lands near Plaza Semanggi,
and nobody travels more than 10.0 km. Read via
https://www.instagram.com/reel/DflXKs1nIwS/embed/captioned/ (the main URL is login-walled, and the video
frames were not readable).

**Current demo scope.** Friends meet in Bandung or Jabodetabek and travel by motorbike or car.
Each meetup uses one area. The organizer can filter places to eat, drink or meet. The fairest
matching venue is the center dot, with up to four reachable alternatives less than 1 km away in
straight-line distance. The [specification](spec.md) defines the current requirements. The
interview answers, confirmed assumptions and verified facts below are kept as recorded.
The 1.44 road congestion factor from the Jabodetabek calibration is reused for Bandung as an
assumption.

**Why.** MeetPoint brings the meetup search to friend groups through a Kotlin Android app.

**Path.** Architectural: a new project with no existing code. `C:\Users\faiqh` is not a git repo, and
there are no existing Android projects.

**Toolchain found.** Android Studio at `C:\Program Files\Android\Android Studio`. Android SDK platforms
35, 36 and 36.1 at `C:\Users\faiqh\AppData\Local\Android\Sdk`. The machine runs Windows only, so iOS
cannot be built locally.

## Interview answers (user's choices, verbatim where typed)

| # | Topic | Answer |
|---|---|---|
| 1 | Purpose | Real app for users (Play Store) |
| 2 | Launch area | "jabodetabek / bandung" |
| 3 | Input flow | Both at launch: organizer enters spots, plus invite links |
| 4 | Travel modes | Motorbike, Car, Public transit |
| 5 | Wow factor | "not needed, but make a feature that can swap to visualize mode" |
| 6 | Platforms | Android first, iOS-ready core |
| 7 | Budget | $0, free tiers only |
| 8 | Experience | New to Android |
| 9 | Time | "deadline before jan 2027" |
| 10 | Deadline means | Working demo build; the store release comes later |
| 11 | Demo phone | "Not sure yet", so plan for a budget phone (3–4 GB RAM): lean data, one city loaded at a time |
| 12 | Name | "meetpoint or something niche". Working codename **MeetPoint** (`meetpoint`); a distinctive store brand is picked before launch (idea: *Titikumpul*, from "titik kumpul") |
| 13 | Demo audience | Class or campus project. Lecturers grade working features, code quality and documentation |
| 14 | Approach | "which is the most worth it free", so **A: the phone does the math** (see Approaches) |
| 15 | Invites | WhatsApp round-trip, no database |
| 16 | Transit gaps | Use what has open data; list the rest as "not covered yet" |
| 17 | Transit feeds | KRL + TransJakarta. MRT and LRT show "not covered yet"; Bandung has no transit |

## Verified constraints

- **Google Play.** A personal developer account created after 2023-11-13 needs a closed test with 12+
  testers opted in for 14 consecutive days before it can apply for production. That review "usually
  takes seven days or less". Sources: support.google.com/googleplay/android-developer/answer/14151465
  and /answer/9845334. Consequence: the store launch is a 2027 milestone and is not part of the
  December deadline.
- **Deadline.** A polished demo build by 2026-12-31, about 6 weeks from 2026-11-19.
- **Road data source.** Geofabrik `https://download.geofabrik.de/asia/indonesia/java-latest.osm.pbf`
  is 857 MB, covers all of Java (so both Jakarta and Bandung), is updated about daily, and is licensed
  ODbL 1.0. The app must credit "© OpenStreetMap contributors". BBBike custom extracts are free for end
  users but send commercial use to a paid tier, so use Geofabrik and cut the two metro areas locally.
  Source: download.geofabrik.de/asia/indonesia.html and /indonesia/java.html.

## Assumptions (confirmed by the user: "All correct")

1. "Fair" means the shortest *longest* trip (minimax, as in the reel), in estimated minutes. Ties go to
   the least total time.
2. Each friend picks their own mode. All friends are in the same metro, so there are no
   Jakarta↔Bandung groups in the demo.
3. The result is 3–5 real OpenStreetMap venues near the fair spot, with each friend's ETA. Tapping one
   opens Google Maps for live directions. There is no live traffic at $0, so ETAs are labelled
   "estimated".
4. Build order, with every stage demo-able: core (motor/car, Jabodetabek) → visualize → invite links →
   transit + Bandung.
5. Locations are deleted after the session (24 h max). The UI is in Bahasa Indonesia + English.
   With the WhatsApp round-trip (row 15), this means no server stores anything. The organizer's
   phone clears the meetup after 24 h. Reply links stay in the WhatsApp chat itself, and
   `docs/privacy.md` says so.

## Verified $0 infrastructure facts (2026-11-19)

- **MapLibre Native Android:** the stable release is `org.maplibre.gl:android-sdk:13.7.1`
  (2026-10-15). Maven's "latest", `2026.11.2-globe`, is a pre-release, so pin the version explicitly.
  - Host it in Compose via `AndroidView`. MapLibre Compose 0.20.0 is beta with an unstable API.
  - `LineLayer.setFilter()` works at runtime. `Style.setGlobalStateProperty()` arrived in 13.7.1 and
    the spec allows it in filters, but no Android example of that is verified, so it needs a spike.
  - Per-frame updates of tens of thousands of lines are not verified.
  - Sources: github.com/maplibre/maplibre-native releases, maplibre.org/maplibre-style-spec/layers/
- **OpenFreeMap:** commercial use allowed, no key, "no limits on the number of map views or
  requests". Attribution is required. Provided AS-IS and may be discontinued without notice. Style
  URL: `https://tiles.openfreemap.org/styles/liberty`. Source: openfreemap.org, openfreemap.org/tos/
- **PMTiles fallback:** MapLibre Android reads `pmtiles://asset://name.pmtiles` (13.7.1).
  `pmtiles extract … --bbox=… --maxzoom=N` cuts a regional file. Source:
  maplibre.org/maplibre-native/android/examples/data/PMTiles/, docs.protomaps.com/pmtiles/cli
- **Firebase Spark:**
  - Firestore gives 50K reads, 20K writes and 20K deletes per day, plus 1 GiB storage.
  - **TTL auto-delete needs billing, so it is not free.** Anonymous Auth works on Spark.
  - Hosting gives 10 GB storage and 360 MB/day transfer, with free `*.web.app` subdomains.
  - Cloud Functions need Blaze.
  - Dynamic Links shut down on 2025-08-25. The replacement is Android App Links with
    `/.well-known/assetlinks.json`.
  - Sources: firebase.google.com/docs/firestore/quotas, /firestore/pricing, /pricing, /support/dynamic-links-faq
- **Google Maps SDK:** map loads are free, but "you must enable billing on each of your projects".
  Source: developers.google.com/maps/documentation/android-sdk/usage-and-billing
- **android.location.Geocoder:** no API key needed, but availability is not guaranteed
  ("no guarantee that any individual geocoding attempt will succeed"). Use the async API on 33+.
  Source: developer.android.com/reference/android/location/Geocoder
- **Oracle Always Free:** cut to 2 OCPU / 12 GB on A1 (reported effective 2026-06-15), with idle
  reclamation after 7 days below 20%. Source: docs.oracle.com FreeTier page, infoq.com/news/2026/07/

## Approaches

User asked "which is the most worth it free". **Chosen: A, the phone does the math.**

- **A (chosen).** The city data is built once on the PC and shipped in the app. The pure-Kotlin
  engine runs on the organizer's phone. Map tiles come from OpenFreeMap. Cost is $0 with no card.
  It works offline apart from the basemap, and the visualize mode replays the real search.
- **B (rejected).** A Ktor server on Oracle's free VM. The VM allowance was halved and idle machines
  are reclaimed, a beginner would have to run the server, and a down server kills the demo.
- **C (rejected).** Google Routes/Places. It needs a billing account and has overage risk, it can't
  show the real search in visualize mode, and it leaves little of the user's own algorithm to grade.

Invites: user chose the **WhatsApp round-trip** (no database). Firestore TTL is not free, so a live
session would leave friends' locations stored on Google's servers.

## Design

### 1. Architecture

One Gradle repo at `C:\Users\faiqh\AndroidStudioProjects\MeetPoint`.

| Module | What it is | Depends on |
|---|---|---|
| `engine/` | Pure Kotlin/JVM library with no Android imports. Holds fair search, venue ranking, place search, the link codec and the city-file reader/writer. Becomes KMP `commonMain` when iOS arrives. | stdlib only |
| `pipeline/` | Kotlin CLI run on the PC. Turns the Geofabrik Java `.osm.pbf` into per-city data files. Reuses `engine`'s file-format code so the reader and writer can't drift apart. | `engine`, 1 PBF reader |
| `app/` | The Android app: Jetpack Compose + Material 3, ViewModel + StateFlow, manual DI via an `AppContainer`. Screen state lives in a sealed class, so there's no navigation library. | `engine`, MapLibre |
| `web/` | Static pages (`/j` join, `/r` reply, `/x` result) plus `/.well-known/assetlinks.json`, on Firebase Hosting's free `*.web.app`. Vanilla JS, MapLibre GL JS from a CDN, OpenFreeMap tiles. | CDN only |

Dependency rule: `app → engine`, `pipeline → engine`, and `engine` depends on nothing.

**Dependencies and tools**
1. MapLibre Native Android, pinned to `13.7.1` (not the `-globe` pre-release) and hosted via `AndroidView`.
2. MapLibre GL JS from a CDN for the web pages, with the exact version pinned at build time.
3. Tests: JUnit 5 + `kotlin.test`. Coverage: Kover.
4. `org.openstreetmap.pbf:osmpbf:1.8.0`, the official OSM-binary reader, for `pipeline` only. It was
   last published 2026-09-14 and the Java code is LGPL-3.0. It never ships in the APK.
   - Rejected: `com.wolt.osm:parallelpbf` (GPL-3.0, last release 2020) and `osmosis-pbf` (light
     maintenance, last release 2023).
   - Sources: repo1.maven.org metadata, github.com/openstreetmap/OSM-binary
5. The `firebase-tools` CLI (npm), only to deploy `web/` to Hosting. The app has no Firebase SDK.

Location comes from `LocationManagerCompat.getCurrentLocation` in `androidx.core`, which the Compose
template already includes. No Play Services.

### 2. City data

`pipeline` builds one set of these files for each of `bandung` and `jabodetabek` using the Java
extract and the area's bounding box. Both sets ship in the demo APK.

- **`roads.bin`:** a CSR graph stored in primitive arrays.
  - Nodes are lat/lon as E6 ints. Each edge has a target, a length in metres, and travel seconds per
    mode (car, motor, walk) with a "not allowed" sentinel.
  - Degree-2 chains are merged, and drawing geometry is stored separately in simplified form.
  - Access per mode follows OSM tags. Cars may use toll roads (`motorway`). Motorbikes may not use
    `motorway` or ways tagged `motorcycle=no`. Walking is blocked on `motorway` and `trunk`.
  - Speeds are free-flow by road class, times one tunable congestion factor, and ETAs say "estimated".
    The factor is calibrated by spot-checking about 10 routes against Google Maps by hand, with the
    results recorded in the docs.
- **`venues.bin`:** Named OSM malls, cafés, restaurants, fast-food eateries, food courts, bars and
  pubs. Each venue has a name, category, coordinates and a snapped node.
- **`places.bin`:** an offline gazetteer of named POIs, stations, campuses and `place=*` for search.
  Android `Geocoder` is the fallback when there's no match.
- **Spike:** size and load time are measured on a 3 GB-RAM emulator in week 1. Only one city is in
  memory at a time.

### 3. Engine: fair search

- **Objective.** Rank matching venues that everyone can reach by the shortest longest estimated
  trip, then by total trip time and stable venue ID. The winner marks the center dot.
- **Nearby alternatives.** Apply the same category and ranking rules. Show up to four additional
  venues strictly under 1 km from the winner, measured between their venue coordinates. Venues on
  the same block can appear together.
- **Road search.** Run one Dijkstra per friend in lockstep from a single global min-heap.
  - A node is complete once every friend's search has settled it. Its score is the last settle time.
  - Process all venues with the same score before choosing results at that score. Stop after the
    full score that yields four eligible alternatives, or when the search is exhausted.
  - The "one by one" count (k separate searches) is computed only in visualize mode, for the
    comparison stat.
- **Output.** Venues with each friend's ETA, plus stats (roads checked). When visualize mode opens,
  a deterministic re-run records a trace of (edge, friend, time).

### 4. App screens and visualize mode

- **Flow.** Choose Bandung or Jabodetabek on Home, then add friends by search, map tap or GPS.
  Pick a travel mode for each friend. The Friends list offers WhatsApp invites at M3.
  Compare Venues offers a category filter, a map with the center dot and nearby venue pins, and
  ranked venue cards with each friend's ETA. Directions opens a Google Maps URL. Share result
  sends the selected venue at M3.
- **Visualize toggle** on the Result screen:
  - It replays the trace over about 3 seconds, one colour per friend.
  - The winning venue pulses when all the waves arrive.
  - A counter shows "roads checked: all at once vs one by one".
- **Rendering spike (milestone 2):** drive a `LineLayer` filter on each edge's `t` via
  `Style.setGlobalStateProperty` (13.7.1). If that's unsupported or slow, fall back to about 30
  time-bucket layers revealed in sequence.
- **Strings and attribution:** Bahasa Indonesia + English via string resources. The map shows the
  OpenStreetMap and OpenFreeMap attribution.

### 5. Invites: WhatsApp round-trip, no database

1. The organizer taps Invite, and the share sheet sends this to WhatsApp:
   `https://<project>.web.app/j#v=1&c=<area>&g=<group>`, with `bandung` or `jabodetabek` as the
   area.
2. The friend opens it. An App Link opens MeetPoint if it's installed, otherwise the static page
   loads. They pick a spot (browser geolocation or a tap on the map) and a travel mode.
3. The page shares a reply link back through the share sheet:
   `https://<project>.web.app/r#v=1&n=<name>&ll=<lat>,<lon>&m=<mode>`
   Coordinates are rounded to 3 decimals (about 100 m) by default.
4. The organizer taps the reply. The App Link opens MeetPoint and the friend is added. After the
   search, Share result sends `/x#…` (venue + ETAs) to the group, and that page shows a map and a
   Google Maps directions button.

All data rides in the URL fragment, which browsers never send to the server, so nothing is stored
anywhere.

**Trust boundary.** Every incoming link goes through `engine`'s `LinkCodec`, and anything that fails
these checks is rejected with a message:
- the version matches
- the name is at most 30 characters, with control characters stripped
- lat/lon are finite and inside the city box
- the mode is one of the fixed list

Shared JSON test vectors keep the Kotlin codec and the web page's JS in sync. This code gets a
security review.

### 6. Errors

| Case | Behaviour |
|---|---|
| Spot outside the selected area | Ask for a starting point inside the selected area |
| Spot on a disconnected road piece | Snap to the nearest node in the main connected component |
| The winner has a longest trip over 2 h | Show the winner with a warning |
| Venues are jointly reachable but none match the filter | Offer to broaden the filter |
| No venue is jointly reachable | Offer to edit starting points or modes |
| The winner has no nearby alternatives | Show the winner and its ETAs |
| Map tiles fail (offline) | The results list still works; the map area shows "Map unavailable" |
| Location permission denied | Fall back to search or tap-the-map |
| `Geocoder` missing | Offline place search only |
| Bad or tampered link | `LinkCodec` rejects it with a clear message |

### 7. Testing and docs (graded)

- **Engine tests:**
  - hand-built graphs for category filtering, strict radius, same-block alternatives and a winner
    without alternatives
  - minimax cross-checked by brute force on random small graphs
  - `LinkCodec` test vectors, also run by the web page's JS test
- **Golden tests (both areas).** Use four friends at landmarks chosen for each area and the
  distance metric. Check the engine's venue and longest trip against the map before pinning them.
- **Coverage:** tests first, with 80%+ coverage on `engine` and `pipeline` logic via Kover.
- **App:** ViewModel unit tests, a Compose UI test of the main flow, and a manual demo checklist on a
  3 GB-RAM emulator (plus a real phone if one is available).
- **Spike performance targets:** city load ≤ 2 s, a 4-friend road search ≤ 1 s, engine memory
  ≤ 150 MB.
- **Docs:** README (setup, how to run, architecture diagram), `docs/algorithm.md` (lockstep minimax,
  complexity, the golden-test comparison), `docs/privacy.md`, and the coverage report.
- **Walkthroughs:** each milestone ends with a short walkthrough so you can explain the code to
  lecturers.

### 8. Milestones (each one ends with a demo-able APK)

| Week | Dates | Deliverable |
|---|---|---|
| 1 | Nov 19–25 | Repo + Gradle; `pipeline` for roads; `engine` fair search + tests; size/memory spike |
| 2 | Nov 26–Dec 2 | Both area data sets, app area and category selectors, fair venue and nearby alternatives, map and directions → **M1** |
| 3 | Dec 3–9 | Visualize mode → **M2** |
| 4 | Dec 10–16 | WhatsApp round-trip invites + web pages → **M3** |
| 5 | Dec 17–23 | Buffer for demo hardening: fix M1–M3 defects, repeat the 3 GB checks → **M4** |
| 6 | Dec 24–31 | Polish, strings, docs, demo rehearsal, buffer for the holidays |

This schedule is aggressive for 6 weeks. If it slips, the week 5 buffer absorbs it first. Core,
visualize mode and invites are protected.

**After the demo (2027):** Play Console account → closed test (12 testers × 14 days) → production. A
distinctive store name. An offline PMTiles basemap, since OpenFreeMap can disappear without notice.
Optionally, live sessions. Later options: transit routing and more cities.
