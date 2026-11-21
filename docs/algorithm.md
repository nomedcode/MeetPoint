# MeetPoint algorithm

## Road data for Bandung and Jabodetabek

The assets use Geofabrik's dated Java extract `java-261118.osm.pbf` (899,693,038 bytes).
Its PBF header gives a replication timestamp of **2026-11-18 21:21:02 UTC**. The
download matched the publisher's MD5 `1815a7b3eebaffa9613d8c4de1d522dd`. The
local SHA-256 is
`2D177B5DC2E348435F844B9C04ECC1D943CC555B147F2D57C845612974557F00`.
The source is © OpenStreetMap contributors under the ODbL.
[Geofabrik Java extracts](https://download.geofabrik.de/asia/indonesia/java.html) ·
[Publisher checksum](https://download.geofabrik.de/asia/indonesia/java-261118.osm.pbf.md5) ·
[OpenStreetMap copyright and license](https://www.openstreetmap.org/copyright)

The pipeline cuts each area to an inclusive rectangle. A way contributes edges
between consecutive in-bounds nodes. An outside or missing node breaks the chain.

| Area | Bounds | Graph nodes | Directed edges | Named venues | Searchable places |
| --- | --- | ---: | ---: | ---: | ---: |
| Bandung | 7.15° S to 6.72° S, 107.35° E to 107.95° E | 206,799 | 496,599 | 2,209 | 14,868 |
| Jabodetabek | 6.82° S to 5.90° S, 106.40° E to 107.25° E | 862,305 | 2,132,153 | 7,918 | 65,213 |

The importer handles named points, complete ways, and multipolygons with locally
available outer ways. Places and venues snap to the closest eligible road node
within approximately 750 m. In Jabodetabek that means a node with both walking and
motorized access among its incident edges. Snapped nodes, junctions, and changes in
the direction or allowed modes survive degree-two compression. Each compressed
edge sums the original segment distances and travel seconds per mode. Its drawing
geometry keeps bends more than about 4 m from the simplified line.

`roads.bin` stores the compressed sparse row graph in big-endian primitive arrays,
with coordinates in millionths of a degree, distances in metres, and costs in seconds.
The value `-1` marks a blocked mode. `venues.bin` and `places.bin` store UTF-8 names,
coordinates, and snapped node indices. Each file carries a version, city ID, part ID,
and the same content-derived generation ID.

## Estimated road times

| Road class | Car (km/h) | Motorbike (km/h) |
| --- | ---: | ---: |
| Motorway | 80 | Blocked |
| Trunk | 60 | 45 |
| Primary | 45 | 40 |
| Secondary | 35 | 35 |
| Tertiary | 30 | 30 |
| Other permitted roads | 20 | 20 |

Mapped speed limits cap these speeds. Walking uses 4.5 km/h and excludes motorways
and trunks. The graph follows way direction and mode-specific access, including
node barriers. The pipeline excludes destination-only edges from the routable graph.
Conditional access and turn-restriction relations are outside this model. Motorized travel seconds use
the static multiplier **1.44**. [OSM access tags](https://wiki.openstreetmap.org/wiki/Key:access) ·
[OSM one-way tags](https://wiki.openstreetmap.org/wiki/Key:oneway)

### November 19, 2026 driving spot checks

At 16:03–16:04 WIB, ten public landmark pairs were checked against the first car
route in Google Maps' public directions data. The table uses its route-duration
value. A reference Dijkstra search measured the same pairs on the downloaded
graph with the initial multiplier of 1.0. For both Monas trips, the nearest car
node to the pin was unreachable from the origin. The search used the closest
reachable approach, 327 m from the pin.

| Driving route | Google (m) | Google (s) | MeetPoint at 1.0 (m) | At 1.0 (s) | At 1.44 (s) | Start / end snap (m) | Included in fit |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| [Museum Sejarah Jakarta → Lippo Mall Nusantara](https://www.google.com/maps/dir/Museum%20Sejarah%20Jakarta/Lippo%20Mall%20Nusantara/data=!4m2!4m1!3e0) | 16669 | 1431 | 14017 | 966 | 1345 | 136 / 55 | Yes |
| [Museum MACAN → Blok M Plaza](https://www.google.com/maps/dir/Museum%20MACAN/Blok%20M%20Plaza/data=!4m2!4m1!3e0) | 8475 | 1354 | 8678 | 826 | 1171 | 29 / 54 | Yes |
| [Stasiun MRT Lebak Bulus Grab → Monumen Nasional Jakarta](https://www.google.com/maps/dir/Stasiun%20MRT%20Lebak%20Bulus%20Grab/Monumen%20Nasional%20Jakarta/data=!4m2!4m1!3e0) | 37233 | 2914 | 19598 | 1473 | 2016 | 9 / 327 | Route distance differs by over 25% |
| [Bandar Udara Halim Perdanakusuma → Taman Mini Indonesia Indah](https://www.google.com/maps/dir/Bandar%20Udara%20Halim%20Perdanakusuma/Taman%20Mini%20Indonesia%20Indah/data=!4m2!4m1!3e0) | 15554 | 1433 | 9993 | 786 | 1115 | 29 / 90 | Route distance differs by over 25% |
| [Kebun Binatang Ragunan → Blok M Plaza](https://www.google.com/maps/dir/Kebun%20Binatang%20Ragunan/Blok%20M%20Plaza/data=!4m2!4m1!3e0) | 10225 | 1824 | 9953 | 818 | 1147 | 151 / 54 | Yes |
| [Summarecon Mall Kelapa Gading → Monumen Nasional](https://www.google.com/maps/dir/Summarecon%20Mall%20Kelapa%20Gading/Monumen%20Nasional/data=!4m2!4m1!3e0) | 11466 | 1353 | 12814 | 1278 | 1775 | 61 / 327 | Yes |
| [Universitas Indonesia Depok → Kebun Binatang Ragunan](https://www.google.com/maps/dir/Universitas%20Indonesia%20Depok/Kebun%20Binatang%20Ragunan/data=!4m2!4m1!3e0) | 9906 | 1566 | 11580 | 1184 | 1673 | 107 / 151 | Yes |
| [Stasiun Bekasi → Mall Kelapa Gading](https://www.google.com/maps/dir/Stasiun%20Bekasi/Mall%20Kelapa%20Gading/data=!4m2!4m1!3e0) | 29602 | 2463 | 17729 | 1402 | 1941 | 18 / 61 | Route distance differs by over 25% |
| [AEON Mall BSD City → Museum MACAN](https://www.google.com/maps/dir/AEON%20Mall%20BSD%20City/Museum%20MACAN/data=!4m2!4m1!3e0) | 27959 | 2140 | 29115 | 1711 | 2442 | 173 / 29 | Yes |
| [Bintaro Jaya Xchange Mall → Stasiun MRT Lebak Bulus Grab](https://www.google.com/maps/dir/Bintaro%20Jaya%20Xchange%20Mall/Stasiun%20MRT%20Lebak%20Bulus%20Grab/data=!4m2!4m1!3e0) | 12439 | 1097 | 12685 | 760 | 1080 | 91 / 9 | Yes |

Seven pairs were within 25% of the Google route distance. For those seven, the
median of Google duration divided by the initial MeetPoint duration was 1.4434.
The pipeline uses that value rounded to two decimals. Rerunning the same pairs
reduced their median absolute time error from 429 s to 183 s. The multiplier
also applies to motorbikes. The calibration sample measured car travel.
Bandung uses the same multiplier as an assumption.

## Regenerate the assets

From the repo root on Windows, put the extract at `data/raw/java-261118.osm.pbf`
and verify the pinned SHA-256. Build the pipeline distribution, then generate both
copies from that input.

```powershell
Get-FileHash -LiteralPath 'data\raw\java-261118.osm.pbf' -Algorithm SHA256
.\gradlew.bat :pipeline:installDist --max-workers=1
$env:JAVA_OPTS = '-Xmx6g'
foreach ($city in 'bandung', 'jabodetabek') {
    .\pipeline\build\install\pipeline\bin\pipeline.bat roads --city $city --pbf data\raw\java-261118.osm.pbf --out "app\src\main\assets\cities\$city"
    .\pipeline\build\install\pipeline\bin\pipeline.bat roads --city $city --pbf data\raw\java-261118.osm.pbf --out "pipeline\build\tmp\asset-repro\$city"
}
```

All six packaged asset files matched both independently generated staging sets
by SHA-256.

| Asset | Size (bytes) | SHA-256 |
| --- | ---: | --- |
| `bandung/roads.bin` | 17,150,776 | `82333A5DEDA00CEDE6A0334395B80897397694176FA1B3CD0151F0ACE0E0D31D` |
| `bandung/venues.bin` | 85,291 | `3DD96A1627E0218DBF207FA8428E388ECE335F8A9E588EDC9E6B44B417BF29A3` |
| `bandung/places.bin` | 470,164 | `033B2FC1BCA44528DFFEA2848B7B05E21107F294B40E958984EF1F0E6C3C1741` |
| `jabodetabek/roads.bin` | 69,549,184 | `7D9C0338D2C287E144C06652338D1C201255DCCF2E587FEF123C9B64E36AC007` |
| `jabodetabek/venues.bin` | 318,869 | `CB1A5F7D6A0A9C4CFB5963B6BFEC5DBC7E47E300753B0E912DCD4062A611C52A` |
| `jabodetabek/places.bin` | 2,151,138 | `6E96320AB1C283A94E7EFD0298F9BEC8525CD73287286C6DD24F520412E2CDFB` |

The CLI stages a complete set inside the output directory and requires atomic
file replacement. If a failed rollback leaves `.meetpoint-staging`, it contains
the recovery files for that directory.

To rerun the reference routes on the current demo asset in PowerShell:

```powershell
$env:MEETPOINT_CALIBRATION_ASSETS = (Resolve-Path -LiteralPath 'app\src\main\assets\cities\jabodetabek').Path
.\gradlew.bat :pipeline:test --tests '*JabodetabekCalibrationTest' --rerun
Select-String -Path 'pipeline\build\test-results\test\TEST-*JabodetabekCalibrationTest.xml' -Pattern 'CALIBRATION [0-9]+'
```

## Fair venue search

Each meetup uses one city's data, either Jabodetabek or Bandung. Its origins and
venues snap to that city's graph. The road search supports car and motorbike per
friend. Transit search will use the transit graph once it is available.

Run one Dijkstra search per friend through a shared min-heap ordered by cost,
friend index, and node. A venue's longest trip becomes final when the last friend
settles its snapped node. Track whether any venue is jointly reachable so callers
can distinguish a category miss from a routing miss. Finish the whole cost bucket,
then sort its newly eligible category matches by total trip cost and stable venue ID.
The first match wins. An alternative qualifies when its venue coordinates are
strictly less than 1,000 m from the winner's venue coordinates. The search compares
unrounded great-circle distances and allows same-block alternatives. Stop after
accepting four alternatives from a complete bucket, or when the heap is empty.

The engine counts each permitted directed edge evaluated for one friend. A stale
heap entry contributes zero. The last bucket counts its permitted evaluations,
including edges that lead beyond that bucket. Time weights are estimated seconds.
The distance check uses metres and keeps the selected mode's access restrictions.

With `k` friends and `N` road nodes, the label arrays use `O(kN)` space. The
venue index uses `O(N + V)` for `V` venues. For `R` evaluated edges, `Q` inserted
heap entries, and a maximum heap size of `H`, the search spends
`O(kN + V + R + Q log(H + 1))` time before sorting completed venue buckets.
The radius adds at most one great-circle comparison per candidate.

### Winner routes and playback

After ranking, `Routes.fastest` runs one Dijkstra search per friend, one friend at a
time, from the friend's origin until the winner's snapped node is settled. It reuses
one cost array and one predecessor-edge array of `N` entries, about 10 MB for
Jabodetabek's road nodes, instead of adding a predecessor array per friend to the
lockstep search (about 21 MB more for six friends, over the 150 MB engine budget).
Each route's cost equals the friend's ETA for the winner. The app draws the routes
without animation and buckets each road by the time the friend starts it.

**Visualize search** replays the explored roads only when the ranking checked at most
200,000 roads. Four-friend searches checked 56,167 roads in Bandung and 434,954 in
Jabodetabek, and six Jabodetabek friends checked 834,666, so large searches animate
only the routes and never record the trace. Both animations and the static routes draw
each road once, in the color of the friend whose search reached it first.

### Search replay measurements

The renderer uses 30 line layers filtered by time bucket and reveals them by changing
their opacity. The cached MapLibre Native Android 13.7.1 AAR contains the style
global-state methods and `Expression.globalState`. The reason for choosing opacity
buckets was not recorded.

The engine replay benchmark ran on the Pixel_7 emulator on 2026-11-21. It
records the complete trace for both areas, including the Jabodetabek traces that the
interactive routes-only path skips. Prep measures trace recording. Geometry measures
the subsequent bucket geometry build.

| Area | Friends | Trace events | Prep (ms) | Geometry (ms) | Engine memory (bytes) | Peak app PSS (bytes) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Bandung | 4 | 56,167 | 317.7 | 97.7 | 47,146,160 | 293,552,128 |
| Bandung | 6 | 88,827 | 497.3 | 133.8 | 39,462,448 | 297,726,976 |
| Jabodetabek | 4 | 434,954 | 2,022.5 | 761.3 | 117,480,016 | 379,200,512 |
| Jabodetabek | 6 | 834,666 | 2,984.3 | 1,095.7 | 135,696,384 | 414,848,000 |

The interactive benchmark ran each case separately on Pixel_7 with 2,560 MiB of
emulated RAM. Ranking and route calculation finish before the Visualize action.
First road is the first completed
frame with a rendered feature from a revealed layer in the exposed map. Pulse timing
uses the completed frame where all 30 buckets are revealed, just before the winner
pulse. Playback measures from Visualize to the replay returning to its idle state. App
PSS is sampled every 250 ms during the scenario, including setup.

| Area | Friends | Playback mode | Checked roads | Rank (ms) | Routes (ms) | First road (ms) | Pulse proxy (ms) | Playback (ms) | Peak app PSS (bytes) |
| --- | ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Bandung | 4 | Spread | 56,167 | 253 | 138 | 3,626 | 6,636 | 7,147 | 347,706,368 |
| Bandung | 6 | Spread | 88,827 | 199 | 292 | 3,594 | 6,563 | 7,002 | 358,089,728 |
| Jabodetabek | 4 | Routes only | 434,954 | 582 | 487 | 914 | 3,888 | 4,402 | 340,160,512 |
| Jabodetabek | 6 | Routes only | 834,666 | 812 | 922 | 548 | 3,535 | 4,098 | 337,563,648 |

All four interactive runs met the five-second first-road target and stayed below
1 GB peak app PSS. All four engine replay runs stayed within the 150 MB engine
memory budget.

The full connected suite also passed all 29 tests on Pixel_7 with 3,072 MiB.
With four and six friends respectively, the first visible road took 1,465 and
1,766 ms in Bandung and 1,221 and 549 ms in Jabodetabek. The highest sampled
app PSS across those four cases was 508,884,992 bytes. The highest engine replay
memory measurement was 135,692,288 bytes.

### Jakarta reference check

The reel identifies Halim by name. Use the Halim passenger terminal as the proxy
and the mapped main car park as the car departure. The fixture uses the pinned
Jabodetabek asset and four car trips in distance mode. [Reel caption](https://imginn.com/p/DflXKs1nIwS/)

| Fixture | OSM feature | Coordinates | Snapped road node |
| --- | --- | --- | ---: |
| Kota Tua | [Taman Fatahillah, way 368542626](https://www.openstreetmap.org/way/368542626) | -6.134681, 106.813234 | 786967 |
| Museum MACAN | [Way 510896714](https://www.openstreetmap.org/way/510896714) | -6.191158, 106.767668 | 543091 |
| Lebak Bulus | [Stop node 4275411666](https://www.openstreetmap.org/node/4275411666) | -6.289383, 106.774015 | 551647 |
| Halim passenger car departure | [Main car park, way 28163632](https://www.openstreetmap.org/way/28163632) | -6.264536, 106.885508 | 324827 |
| Halim curbside comparison | [Departure terminal, node 10965050356](https://www.openstreetmap.org/node/10965050356) | -6.265133, 106.885904 | 324823 |
| Plaza Semanggi | [Way 119742886](https://www.openstreetmap.org/way/119742886) | -6.219811, 106.814487 | 778133 |

The winner is A&W, 69 m from Plaza Semanggi. The four trips are 11,915 m,
8,651 m, 11,370 m, and 11,770 m. The longest trip is **11,915 m** and the search
evaluates **429,189** permitted edges. This is within the original 2 km and
8–12 km fixture limits. Starting at the departure curb adds 293 m to the Halim
trip to A&W, making that trip 12,063 m. In the regenerated venue set, the curb
fixture instead ranks The Rosemary first with a **12,039 m** longest trip.
[A&W map](https://www.openstreetmap.org/node/6953845885) ·
[The Rosemary map](https://www.openstreetmap.org/node/6883918985)

### Bandung reference check

The Bandung fixture uses four car trips in distance mode. The ITB campus-center
snap reaches three nodes by car, so the fixture uses the connected ITB Ganesha A
road approach. The station uses its north entrance and both malls use their
mapped venue coordinates.

| Fixture | Coordinates | Snapped road node |
| --- | --- | ---: |
| ITB Ganesha A | -6.893348, 107.609567 | 1,592 |
| Pintu Utara Stasiun Bandung | -6.912681, 107.602582 | 186,076 |
| [Trans Studio Mall](https://www.openstreetmap.org/way/154204393) | -6.925637, 107.636612 | 169,258 |
| [Mall Festival Citylink](https://www.openstreetmap.org/way/608601118) | -6.929626, 107.586398 | 25,159 |

Food Court Alun-Alun Bandung wins at -6.921225, 107.606369. The four trips are
4,148 m, 3,029 m, 4,062 m, and 3,807 m. The longest trip is **4,148 m** and the
search evaluates **43,440** permitted edges. An independent shortest-path search
reproduced both areas' golden results. [Venue map](https://www.openstreetmap.org/node/11991070320)

### Android road-search baseline

The API 36 x86-64 Pixel_7 emulator ran with a temporary 3,072 MB RAM override.
Android reported 3,047,928 kB of guest RAM and a 192 MB managed heap growth
limit. The APK contains 72,015,195 uncompressed bytes of Jabodetabek assets.

The instrumentation starts with an unloaded city and measures asset decoding
and the first four-friend time search separately using elapsed realtime. The
search uses two car and two motorbike origins. Incremental engine memory is the
sampled peak managed heap above the pre-load baseline plus the largest observed
native heap increase at the phase boundaries. Sampling runs every 5 ms.

| Measurement | First run | Optimized search, run 1 | Optimized search, run 2 | Budget |
| --- | ---: | ---: | ---: | ---: |
| City load | 5,737 ms | 5,365 ms | 4,667 ms | ≤2,000 ms |
| Four-friend search | 1,298 ms | 793 ms | 714 ms | ≤1,000 ms |
| Incremental engine memory | 123.4 MB | 114.9 MB | 117.4 MB | ≤150 MB |

All three runs returned five venues and evaluated 465,132 permitted edges.
The optimized-search runs spent 445–464 ms reading the APK assets. The rest
of the load time went to decoding, validation, allocation, and setup. City load
was above budget until the decoding fixes below. The launcher passed the
separate activity start check.

#### Bulk decoding

Two decoding costs caused the slow load. Road arrays were decoded with one
`readInt()` per value, which makes four synchronized single-byte reads each.
On the device, `places.bin` (2.15 MB) took 665–675 ms, mostly in strict UTF-8
decoding of 73,031 short names. Over those names, the strict decoder took
615–894 ms against 84–229 ms for an ASCII path. Of those names, 72,859 are
ASCII. `CityFiles` now reads road arrays in 16,384-int chunks (`2b1292a`) and
decodes ASCII names directly (`aad6497`). Names with any byte at or above `0x80`
still use the strict decoder, and every name is still validated.

The same emulator and RAM override ran 15 times after a cold boot, one
instrumentation run each:

| Measurement | Minimum | Median | Maximum | Budget |
| --- | ---: | ---: | ---: | ---: |
| City load | 1,247 ms | 1,435 ms | 2,696 ms | ≤2,000 ms |
| Four-friend search | 294 ms | 411 ms | 621 ms | ≤1,000 ms |
| Incremental engine memory | 111.7 MB | 112.8 MB | 112.8 MB | ≤150 MB |

14 of 15 loads met the budget. The one exception, 2,696 ms, was the second run
of the first series. Its asset read took a normal 327 ms. Another process was
active on the host at that time, so host contention is the likely cause, but
this is unconfirmed. The next 10 consecutive runs took 1,320–1,459 ms. Asset
reads took 303–347 ms in every run.

### Two-area Android smoke checks

Task 3b used the API 36 x86-64 Pixel_7 emulator with a 3,072 MB override, 3,047,928 kB
of guest RAM, and a 192 MB managed heap growth limit. Each area ran separately.
Each filter loaded its own city data. Within an area, the all-category case ran
first and the café case followed in the same process. Peak incremental memory
uses the same 5 ms sampling method as the baseline. The first measurements
preceded the road decoder update.

| Area | Filter | Asset bytes | Load (ms) | Search (ms) | Peak engine memory (MB) | Winner | Alternatives |
| --- | --- | ---: | ---: | ---: | ---: | --- | ---: |
| Bandung | All | 17,706,231 | 1,327–1,362 | 182–194 | 27.0 | Eatalia | 4 |
| Bandung | Café | 17,706,231 | 468–492 | 53–57 | 31.9–32.0 | Korner | 4 |
| Jabodetabek | All | 72,019,191 | **2,466–4,595** | 492–652 | 112.4–112.5 | Cuppa Coffee | 4 |
| Jabodetabek | Café | 72,019,191 | 1,473–1,937 | 331–472 | 112.7–113.8 | Cuppa Coffee | 4 |

Every search met the 1 s and 150 MB budgets. The Bandung loads and the Jabodetabek
café loads met the 2 s budget. The first Jabodetabek load missed it in all four
runs, including the run immediately after a cold emulator boot. In the last
run, the first load took 2,487 ms, of which 1,982 ms was spent opening, reading,
decoding, and validating `roads.bin`. APK reads across all three files took
517 ms within that total.

#### Decoder update and final checks

The decoder now reads each road array in 16,384-integer chunks, reuses the byte
buffer within an array, and decodes each chunk directly as big-endian integers.
After every chunk has arrived, it copies the chunks into the final array once.
This cuts cumulative primitive-array copying for Jabodetabek by about 51 MB.
The binary format and validation rules stay the same.

An initial connected check with the new decoder took 2,611 ms for Jabodetabek's
first load. After installing the APKs once and letting installation settle,
the same test passed in two fresh app processes at 1,835 ms and 1,871 ms.
The final Gradle connected runs then passed separately for both areas.

| Area | Filter | Load (ms) | Search (ms) | Peak engine memory (MB) | Alternatives |
| --- | --- | ---: | ---: | ---: | ---: |
| Bandung | All | 1,199 | 193 | 28.2 | 4 |
| Bandung | Café | 361 | 60 | 27.5 | 4 |
| Jabodetabek | All | 1,903 | 505 | 112.4 | 4 |
| Jabodetabek | Café | 1,213 | 342 | 112.8 | 4 |
