# MeetPoint specification

## Objective and demo scope

MeetPoint helps a group of friends choose a real venue in their metro area where the person with
the longest estimated trip travels for the least time. The organizer can enter everyone's
starting point or collect replies through WhatsApp. Friends choose their travel modes individually.

Deliver a working Android APK for a campus demo by **2026-12-31**. The target is a budget phone with
3–4 GB RAM. The planned demo covers motorbike and car in Jabodetabek and Bandung, and public transit
in Jabodetabek using KRL and TransJakarta. The app supports Bahasa Indonesia and English. Routing
and venue ranking run on the organizer's phone with bundled data. Use free-tier infrastructure
without a card or backend for meetup data. The product decisions and dated research are in the
[design brief](design.md).

## 1. Architecture

| Component | Responsibility and boundary |
| --- | --- |
| `engine/` | Pure Kotlin/JVM with the standard library. Owns fair search, venue ranking, place search, transit graph logic, city file serialization and `LinkCodec`. Keep the core portable to KMP `commonMain` for a future iOS app. |
| `pipeline/` | PC-side Kotlin CLI that builds city assets from OSM and GTFS. Depends on `engine` and uses its city file format. Use `org.openstreetmap.pbf:osmpbf:1.8.0` here only. |
| `app/` | Android app with Compose, Material 3, ViewModel and StateFlow, a sealed class for screen state, and manual dependency injection through `AppContainer`. Depends on `engine`. Host MapLibre Native Android `13.7.1` in `AndroidView`. Use `LocationManagerCompat.getCurrentLocation` for GPS. |
| `web/` | Vanilla JavaScript pages for `/j`, `/r` and `/x`, served through Firebase Hosting on its free `web.app` subdomain. Serve `/.well-known/assetlinks.json` for verified Android App Links. Pin the MapLibre GL JS CDN version at implementation time. |

The dependency arrows are `app → engine` and `pipeline → engine`. Use OpenFreeMap's Liberty
basemap on Android and web. Use `firebase-tools` only to deploy the static site. GPS uses AndroidX
and the app has no Play Services dependency or Firebase SDK. See the [design brief](design.md) for the dependency and tooling choices.

## 2. City data

Cut Jabodetabek and Bandung by bounding box from the Geofabrik Java extract. Package the generated
files as APK assets and keep only one city's data in memory at a time. Regenerate city assets
through the pipeline. [Geofabrik Java extract](https://download.geofabrik.de/asia/indonesia/java.html)

| File | Contents and behavior |
| --- | --- |
| `roads.bin` | A compressed sparse row graph in primitive arrays. Store node coordinates as E6 integers, and edge targets, lengths in metres, and travel seconds for car, motorbike and walking. Use a sentinel for a mode that cannot traverse an edge. Merge degree-two chains while preserving allowed routes and costs. Keep simplified drawing geometry separate. |
| `venues.bin` | Named OSM malls, cafés, restaurants, fast-food places and food courts. Store the name, category and snapped road node for each venue. |
| `places.bin` | An offline search index of named points of interest, stations, campuses and `place=*` entries. Try Android `Geocoder` when the local search has no match. Use its asynchronous API on API 33 and later. |
| `transit.bin` | Jabodetabek stops, walking links to streets, ride edges with in-vehicle times from GTFS `stop_times`, and boarding edges with a cost of half the headway. Use TransJakarta's published headways and derive an average KRL headway per line from the timetable. |

Honor OSM access tags and direction. Cars may use toll motorways where allowed. Block motorbikes
on motorways and `motorcycle=no` ways. Block walking on motorways and trunks. Estimate road times
from free-flow speeds by road class and a single tunable congestion factor. Spot-check about ten
routes against Google Maps by hand and document the results. Measure APK asset size, city load time
and engine memory on a 3 GB RAM emulator in week 1.

The demo uses the open-krl v0.1.0 weekday pattern independent of the feed calendar and labels it
**KRL timetable as of Sep 2026**. TransJakarta covers BRT, non-BRT and Mikrotrans and is limited to
demo use pending written permission. Mark MRT and LRT as **not covered yet**. Bandung uses the road
modes. Apply the licensing and attribution rules in §4 and §8.
[open-krl v0.1.0 GTFS archive](https://github.com/open-krl/pipeline/releases/download/v0.1.0/krl_gtfs_v1.zip) ·
[TransJakarta feed](https://mobilitydatabase.org/feeds/gtfs/mdb-1909)

## 3. Venue selection and estimated times

Rank venues that every friend can reach by `(longest trip, total trip time)` in ascending order,
using each friend's fastest estimated trip to the venue. Return up to five venues, accepting each
in rank order only if it is at least about 300 metres from every venue already accepted. Return
at least three when three or more venues survive these rules. Display the available venues if
fewer qualify. Compare travel times at engine precision before rounding for display.

1. Start one Dijkstra search per friend. Maintain each friend's distances separately and advance
   the searches using one global min-heap ordered by travel time. Use road edges permitted by that
   friend's mode, or walk and transit edges for a transit friend. Cap a walk to a transit stop at
   1 km. The transit weights model expected waiting and are independent of departure time.
2. A venue becomes eligible for ranking when every friend's shortest time to it is settled. The
   last settle gives its longest trip. Process all venues with that score and order them by total
   trip time before applying the spacing rule. Use a consistent tie order when both scores match.
3. Stop when five venues have been accepted after processing the full cutoff score, or when the
   search is exhausted. Venues that violate spacing or are unreachable for anyone do not count
   toward five. This permits an early stop while preserving the total-time tie-break.
4. Return the ranked venues, each friend's estimated ETA and the road-check count. On request,
   rerun deterministically for the replay trace `(edge, friend, time)`. Compute the comparison
   count for separate searches only in visualize mode.

## 4. Android flow and visualization

The organizer starts on Home and opens **Add a Friend**. Place the map above the form. The form
collects the friend's name and shows the selected starting point. Searching places, tapping the map
and using current location all update that same point. The organizer then chooses the friend's
travel mode and adds them to the Friends list. At M3 the list also offers **Invite via WhatsApp**.

**Compare Venues** shows a map with ranked venue pins above the venue cards. Lead each card with the
longest estimated trip, then show the venue name and each friend's ETA. Label the times as estimated
and display the cards in the engine's order, including its total-time tie-break. Tapping a card or
pin selects the same venue. **Directions** opens its Google Maps URL. Keep the cards and ETAs usable
when map tiles are unavailable. At M3, **Share result** shares the selected venue with the group.
Use the map and panel structure as a layout reference for the Material 3 screens.
[Wannathis Taxi App UI Kit preview](https://taxi-kit.wannathis.one/preview)

At M2, the **Visualize** toggle on Compare Venues replays the actual search in about three seconds.
Use one color per friend, pulse the winning venue when all waves arrive, and show road checks for
**all at once vs one by one**. Test a `LineLayer` filter driven by `Style.setGlobalStateProperty` and
the edge's time value. If that approach is unsupported or too slow, reveal about 30 time buckets
in order. Use the same inputs and road-counting rule for both comparison runs.

Localize the UI through string resources. Show **© OpenStreetMap contributors** for ODbL 1.0 data and
the required OpenFreeMap attribution on the maps. The About screen credits open-krl under CC-BY
4.0 and TransJakarta when its data is used.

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
| A spot is outside both metros | Show “MeetPoint covers Jabodetabek and Bandung for now.” |
| Friends are in different metros | Show “Everyone needs to be in the same city.” |
| A starting spot snaps to a disconnected road fragment | Snap to the nearest node in the main connected component. |
| The best jointly reachable venue has a longest trip over two hours | Show the best venue with a warning that at least one trip will take more than two hours. This covers cases where a friend is more than two hours from every venue. |
| No venue is reachable by everyone | Show a clear empty result and let the organizer edit locations or modes. |
| Map tiles are unavailable | Keep the results list usable and show “Map unavailable” in the map area. |
| Location permission is denied | Offer search or map tapping. |
| Geocoder is unavailable | Use offline place search. |
| Someone selects transit in Bandung | Show “Transit isn't covered in Bandung yet” and prompt for motorbike or car. |
| A link fails validation | Show a clear error and leave the friend list unchanged. |

## 7. Acceptance and verification

| Check | Pass condition |
| --- | --- |
| Search correctness | Hand-built graphs cover mixed modes, unreachable venues, spacing and ties at the cutoff. Compare the lockstep result against independent shortest paths and brute-force ranking on random small graphs. |
| Jakarta golden test | In a distance-only test, Kota Tua, Museum MACAN, Lebak Bulus and Halim produce a result near Plaza Semanggi with a longest trip of about 10 km. Demo ranking continues to use estimated time. |
| Data and links | A hand-built GTFS fixture with frequencies and `stop_times` verifies transit graph generation. Run the same valid and invalid JSON link vectors through Kotlin and JavaScript. Verify on-device reply import and that session data expires by 24 hours. |
| Android behavior | Run ViewModel unit tests, a Compose UI test of the main flow, and the manual demo checklist on a 3 GB RAM emulator. Repeat on a real phone if one is available. Verify bilingual strings, fallback behavior, visualization and the invite round trip. |
| Performance | On the 3 GB RAM emulator, load a city in at most 2 s, run a four-friend road search in at most 1 s, and keep engine memory at or below 150 MB. Record measured results and the demo assets' size. |

Write tests first. Use JUnit 5 and `kotlin.test` for JVM tests and enforce at least 80% Kover
coverage on logic in `engine` and `pipeline`. Once the Gradle build exists, run these commands from
the repo root on Windows and run the Kover verification task configured in the Gradle build.

```powershell
.\gradlew.bat test
.\gradlew.bat assembleDebug
.\gradlew.bat lint
```

Include a README with setup, run instructions and an architecture diagram, `docs/algorithm.md`
with the search, transit model, complexity and reel comparison, `docs/privacy.md`, and the
coverage report. Give a short walkthrough at each milestone so the organizer can explain the
implementation to the lecturers. Before calling a code milestone done, show build, test and
coverage output, review the Kotlin code, and security-review `LinkCodec` changes.

## 8. Milestones and release boundaries

| Dates in 2026 | Deliverable |
| --- | --- |
| Nov 19–25 | Set up Gradle, build Jabodetabek road data and the fair-search engine, test them, and measure size and memory. |
| Nov 26–Dec 2 | **M1** delivers the Android road-mode flow for Jabodetabek, including results, map and directions. |
| Dec 3–9 | **M2** adds the search replay and road-check comparison. |
| Dec 10–16 | **M3** adds WhatsApp round-trip invites, verified App Links and static web pages. |
| Dec 17–23 | **M4** adds Jabodetabek transit and Bandung road routing. |
| Dec 24–31 | Polish both languages, finish documentation and rehearse the demo. Keep time for fixes. |

Produce a demo-ready APK at each numbered milestone. If the schedule slips, cut transit first and
then Bandung. Protect the road-mode core, visualization and invites.

The public Android release is a 2027 milestone. Choose a distinctive store name and recheck
Play Console's applicable testing requirements before scheduling release. The design records a
closed test of at least 12 testers for 14 consecutive days for qualifying personal accounts.
Before public release with TransJakarta data, obtain written permission from
`ppid@transjakarta.co.id`. Refresh the KRL feed once open-krl publishes the GAPEKA 2026 timetable.
Exclude the MRT Jakarta and LRT Jabodebek community feeds from shipped builds. An offline PMTiles
basemap, timetable-based RAPTOR, optional live sessions and cross-metro routing are post-demo work.

## Open implementation decisions

- Set the two city bounding boxes, road speed table, venue spacing measurement, and numeric
  tolerances for “near Plaza Semanggi” and “about 10 km” before fixing the corresponding fixtures.
- Define what counts as a road check and the stopping rule for the separate-search baseline
  before comparing it with the lockstep replay in M2.
- Finalize the version 1 link contract before M3. Decide how a reply identifies its target meetup,
  how repeat or stale replies are handled, which characters count toward the name limit, and the
  precise result payload and browser behavior for a reply opened without the app.
- Select the Firebase Hosting project and app signing identity for App Links and pin the web
  MapLibre version during M3. Verify that an installed app and a browser-only recipient can each
  finish the join and reply flow.
