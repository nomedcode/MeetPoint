# MeetPoint specification

## Objective and demo scope

MeetPoint helps a group of friends find a fair place to eat, drink or meet in Bandung or
Jabodetabek. It recommends the venue that minimizes the longest estimated trip and shows nearby
alternatives. The organizer selects one area per meetup and can enter everyone's starting point or
collect replies through WhatsApp. Friends choose their travel modes individually.

Deliver a working Android APK for a campus demo by **2026-12-31**. The target is a budget phone with
3–4 GB RAM. The demo supports motorbike and car in both areas. The app supports Bahasa Indonesia
and English. Routing and venue ranking run on the organizer's phone with bundled data. Use
free-tier infrastructure without a card or backend for meetup data. The product decisions and
dated research are in the [design brief](design.md).

## 1. Architecture

| Component | Responsibility and boundary |
| --- | --- |
| `engine/` | Pure Kotlin/JVM with the standard library. Owns fair search, venue ranking, place search, city file serialization and `LinkCodec`. Keep the core portable to KMP `commonMain` for a future iOS app. |
| `pipeline/` | PC-side Kotlin CLI that builds city assets from OSM. Depends on `engine` and uses its city file format. Use `org.openstreetmap.pbf:osmpbf:1.8.0` here only. |
| `app/` | Android app with Compose, Material 3, ViewModel and StateFlow, a sealed class for screen state, and manual dependency injection through `AppContainer`. Depends on `engine`. Host MapLibre Native Android `13.7.1` in `AndroidView`. Use `LocationManagerCompat.getCurrentLocation` for GPS. |
| `web/` | Vanilla JavaScript pages for `/j`, `/r` and `/x`, served through Firebase Hosting on its free `web.app` subdomain. Serve `/.well-known/assetlinks.json` for verified Android App Links. Pin the MapLibre GL JS CDN version at implementation time. |

The dependency arrows are `app → engine` and `pipeline → engine`. Use OpenFreeMap's Liberty
basemap on Android and web. Use `firebase-tools` only to deploy the static site. GPS uses AndroidX
and the app has no Play Services dependency or Firebase SDK. See the [design brief](design.md) for the dependency and tooling choices.

## 2. City data

Cut Bandung and Jabodetabek by their bounding boxes from the Geofabrik Java extract. Package both
sets of generated files as APK assets and keep only the selected area's data in memory. Regenerate
city assets through the pipeline. [Geofabrik Java extract](https://download.geofabrik.de/asia/indonesia/java.html)

| File | Contents and behavior |
| --- | --- |
| `roads.bin` | A compressed sparse row graph in primitive arrays. Store node coordinates as E6 integers, and edge targets, lengths in metres, and travel seconds for car, motorbike and walking. Use a sentinel for a mode that cannot traverse an edge. Merge degree-two chains while preserving allowed routes and costs. Keep simplified drawing geometry separate. |
| `venues.bin` | Named OSM cafés, restaurants, fast-food eateries, food courts, bars, pubs and malls. Store the name, category, coordinates and snapped road node for each venue. |
| `places.bin` | An offline search index of named points of interest, stations, campuses and `place=*` entries. Try Android `Geocoder` when the local search has no match. Use its asynchronous API on API 33 and later. |

Honor OSM access tags and direction. Cars may use toll motorways where allowed. Block motorbikes
on motorways and `motorcycle=no` ways. Block walking on motorways and trunks. Estimate road times
from free-flow speeds by road class and a single tunable congestion factor. Spot-check about ten
routes against Google Maps by hand and document the results. Measure APK asset size, city load time
and engine memory on a 3 GB RAM emulator in week 1. Apply the attribution rules in §4.

## 3. Venue selection and estimated times

Search all supported venue categories by default. The organizer can narrow the search by category.
Among matching venues that every friend can reach in the selected area, rank by
`(longest trip, total trip time)` in ascending order using each friend's fastest estimated trip
to the venue. Break any remaining tie by stable venue ID. The top-ranked venue is the winner and
defines the map's center dot.

Show up to four other matching, jointly reachable venues strictly less than 1,000 metres in
straight-line distance from the winner. Measure between venue coordinates. Rank the alternatives
by the same rule and allow venues on the same block to appear together. Show the winner even when
there are no alternatives. Compare distances and travel times before rounding for display.

1. Start one Dijkstra search per friend. Maintain each friend's distances separately and advance
   the searches using one global min-heap ordered by travel time. Use the road edges permitted by
   that friend's mode.
2. A venue becomes eligible for ranking when every friend's shortest time to it is settled. The
   last settle gives its longest trip. Process each full group with the same longest trip in order
   of total trip time and then venue ID. The first matching venue is the winner.
3. After choosing the winner, consider the remaining venues in rank order and add those that match
   the category and radius. Continue until four alternatives are found or the search is exhausted.
   Process the full longest-trip score at the cutoff to preserve tie order.
4. Return the ranked venues, each friend's estimated ETA and the road-check count. On request,
   rerun deterministically for the replay trace `(edge, friend, time)`. Compute the comparison
   count for separate searches only in visualize mode.

## 4. Android flow and visualization

The organizer selects Bandung or Jabodetabek on Home before opening **Add a Friend**. Place the
map above the form. The form collects the friend's name and shows the selected starting point.
Searching places, tapping the map and using current location all update that same point. The
organizer then chooses the friend's travel mode and adds them to the Friends list. The Friends and
Results maps mark each starting point with that friend's replay color and show the friend's name
above it. No friend color matches the winner's center dot. At M3 the list also offers
**Invite via WhatsApp**.

**Compare Venues** opens a full-screen map fitted to the friend starts and the winning venue. Draw
each friend's fastest route to the winner without animation as soon as it is found. The
collapsed bar and each card show the venue name, with the street beneath it when available. Android
Geocoder receives only the ranked public venue coordinates for these street lookups. Ranking,
directions and replay are usable while the lookups run. Missing streets are omitted, and changing
categories or leaving Results discards outstanding street results. Tap **Show venues** or drag the bar up to
see the category filter and venue cards. The winner is the center dot and nearby alternatives have
their own pins. Each card shows every friend's estimated ETA and warns when a trip exceeds two
hours. Display the cards in the engine's order. Changing the category filter recomputes the winner and
its alternatives. Tapping a card or pin selects the same venue. **Directions** opens its Google Maps
URL. Keep the cards and ETAs usable when map tiles are unavailable. At M3, **Share result** shares
the selected venue with the group.
Use the map and panel structure as a layout reference for the Material 3 screens.
[Wannathis Taxi App UI Kit preview](https://taxi-kit.wannathis.one/preview)

At M2, the **Visualize search** button on the Results map plays the search once per tap. It is a
plain button that keeps one size and label; it is disabled while a playback loads or runs and
can be tapped again afterwards. Show loading and failure messages in a separate note below the
button. When the search checked at most 200,000 roads, reveal about 30 time buckets of the
explored roads in order at the user's current zoom, preserving short road segments at wide zoom.
Larger searches animate only each friend's route to the winner, bucketed by when the friend
starts each road. A road shared by several friends keeps the color of the friend who reached it
first, in both animations and in the static routes. Hide the static routes during playback, pulse
the winner when playback finishes, clear the animated roads and show the static routes again. The
routes use the same colors as the start markers. There is no friend-color legend; the names on
the map identify each friend. Keep the comparison counts internal.

Localize the UI through string resources. Show **© OpenStreetMap contributors** for ODbL 1.0 data and
the required OpenFreeMap attribution on the maps.

## 5. WhatsApp invites, validation and privacy

| Route | Version 1 behavior |
| --- | --- |
| `/j` | The organizer shares a join link with `v=1`, city `c` and group reference `g` in the URL fragment. An installed MeetPoint app opens the join flow via an App Link. Otherwise the web page lets the friend choose a location through browser geolocation or a map tap and enter their name and mode. |
| `/r` | The friend uses the share sheet to send a reply with `v=1`, name `n`, coordinates `ll` and mode `m` in the fragment. Round coordinates to three decimal places by default. The organizer opens the reply in MeetPoint, which validates it before adding the friend to the meetup. |
| `/x` | The organizer shares the chosen venue and participants' ETAs. The result page displays the venue, a map and a Google Maps directions button. Keep participants' starting coordinates out of the result link. |

Keep meetup payloads in URL fragments so Hosting receives the static page request without the
payload. The Android app routes each incoming link through `engine`'s `LinkCodec`. The web readers
apply equivalent validation from shared JSON test vectors. Require the version to match, strip
name control characters and enforce at most 30 characters, require finite coordinates within the
correct city box, and accept only the supported mode values. Reject malformed or out-of-scope
payloads before updating the meetup and show a clear message. Review the codec and web handling for security at M3.

MeetPoint keeps meetup data on the organizer's phone for at most 24 hours and removes the
locations when the session ends or expires. An expired meetup cannot be resumed through the app.
WhatsApp messages and links remain in the chat under WhatsApp's retention and user controls.
Explain both behaviors in `docs/privacy.md`. Routing and venue ranking use the local assets.
Basemap requests, optional geocoding, directions and WhatsApp sharing use external services.

## 6. Error behavior

| Condition | Expected behavior |
| --- | --- |
| A spot is outside the selected area | Ask the organizer to choose a starting point inside the selected area. |
| A starting spot snaps to a disconnected road fragment | Snap to the nearest node in the main connected component. |
| The winner has a longest trip over two hours | Show the winner with a warning that at least one trip will take more than two hours. |
| A venue is reachable by everyone, but none match the category filter | Show an empty result and let the organizer broaden the filter. |
| No venue is reachable by everyone | Show a clear empty result and let the organizer edit locations or modes. |
| The winner has no qualifying nearby alternatives | Show the winner and its ETAs. |
| Map tiles are unavailable | Keep the results list usable and show “Map unavailable” in the map area. |
| Location permission is denied | Offer search or map tapping. |
| Geocoder is unavailable | Use offline place search. |
| A link fails validation | Show a clear error and leave the friend list unchanged. |

## 7. Acceptance and verification

| Check | Pass condition |
| --- | --- |
| Search correctness | Hand-built graphs cover mixed modes, unreachable venues, category filtering, ties at the cutoff and a winner with no alternatives. Include two eligible alternatives on the same block, an eligible alternative just inside the radius and an otherwise eligible venue at exactly 1,000 metres that is excluded. Compare the lockstep result against independent shortest paths and brute-force ranking on random small graphs. |
| Golden tests in both areas | For each area, a distance-only test uses four friends at selected landmarks and pins the winning venue and longest trip after checking them against the map. Demo ranking continues to use estimated time. |
| Data and links | Run the same valid and invalid JSON link vectors through Kotlin and JavaScript. Verify on-device reply import and that session data expires by 24 hours. |
| Android behavior | Run ViewModel unit tests, a Compose UI test of the main flow, and the manual demo checklist on a 3 GB RAM emulator. Verify area selection, category changes that recompute the center dot and alternatives, bilingual strings, fallback behavior, visualization and the invite round trip. Repeat on a real phone if one is available. |
| Performance | On the 3 GB RAM emulator, verify both areas can load in at most 2 s, run a four-friend road search in at most 1 s, and keep engine memory at or below 150 MB. Visualize search shows its first animated road within 5 s of the tap, including trace or route preparation, with peak app PSS below 1 GB. Record the time to the winner pulse without a limit. Record measured results and both asset sets' sizes. |

Write tests first. Use JUnit 5 and `kotlin.test` for JVM tests and enforce at least 80% Kover
coverage on logic in `engine` and `pipeline`. Once the Gradle build exists, run these commands from
the repo root on Windows and run the Kover verification task configured in the Gradle build.

```powershell
.\gradlew.bat test
.\gradlew.bat assembleDebug
.\gradlew.bat lint
```

Include a README with setup, run instructions and an architecture diagram, `docs/algorithm.md`
with the search, complexity and golden-test comparison, `docs/privacy.md`, and the
coverage report. Give a short walkthrough at each milestone so the organizer can explain the
implementation to the lecturers. Before calling a code milestone done, show build, test and
coverage output, review the Kotlin code, and security-review `LinkCodec` changes.

## 8. Milestones and release boundaries

| Dates in 2026 | Deliverable |
| --- | --- |
| Nov 19–25 | Set up Gradle, build road data and the fair-search engine, test them, and measure size and memory. |
| Nov 26–Dec 2 | **M1** delivers city data and the Android road-mode flow for Bandung and Jabodetabek, including venue filtering, the center dot and nearby alternatives, the map and directions. |
| Dec 3–9 | **M2** adds the search replay and road-check comparison. |
| Dec 10–16 | **M3** adds WhatsApp round-trip invites, verified App Links and static web pages. |
| Dec 17–23 | **M4** is a buffer for demo hardening: fix defects found in M1–M3 and repeat the 3 GB performance checks. |
| Dec 24–31 | Polish both languages, finish documentation and rehearse the demo. Keep time for fixes. |

Produce a demo-ready APK at each numbered milestone. If the schedule slips, use the M4 buffer
first. Protect the road-mode core, visualization and invites.

The public Android release is a 2027 milestone. Choose a distinctive store name and recheck
Play Console's applicable testing requirements before scheduling release. The design records a
closed test of at least 12 testers for 14 consecutive days for qualifying personal accounts.
An offline PMTiles basemap, transit routing, optional live sessions and more cities are post-demo
work.

## Open implementation decisions

- Confirm both bounding boxes, the road speed table, and each area's golden-test landmarks and
  tolerances before fixing the corresponding fixtures.
- Define what counts as a road check and the stopping rule for the separate-search baseline
  before comparing it with the lockstep replay in M2.
- Finalize the version 1 link contract before M3. Decide how a reply identifies its target meetup,
  how repeat or stale replies are handled, which characters count toward the name limit, and the
  precise result payload and browser behavior for a reply opened without the app.
- Select the Firebase Hosting project and app signing identity for App Links and pin the web
  MapLibre version during M3. Verify that an installed app and a browser-only recipient can each
  finish the join and reply flow.
