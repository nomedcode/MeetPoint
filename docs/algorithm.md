# MeetPoint algorithm

## Jabodetabek road data

The assets use Geofabrik's dated Java extract `java-261118.osm.pbf` (899,693,038 bytes).
Its PBF header gives a replication timestamp of **2026-11-18 21:21:02 UTC**. The
download matched the publisher's MD5 `1815a7b3eebaffa9613d8c4de1d522dd`. The
local SHA-256 is
`2D177B5DC2E348435F844B9C04ECC1D943CC555B147F2D57C845612974557F00`.
The source is © OpenStreetMap contributors under the ODbL.
[Geofabrik Java extracts](https://download.geofabrik.de/asia/indonesia/java.html) ·
[Publisher checksum](https://download.geofabrik.de/asia/indonesia/java-261118.osm.pbf.md5) ·
[OpenStreetMap copyright and license](https://www.openstreetmap.org/copyright)

The pipeline cuts Jabodetabek to the inclusive rectangle 6.82° S to 5.90° S and
106.40° E to 107.25° E. A way contributes edges between consecutive in-bounds
nodes. An outside or missing node breaks the chain. There are 862,305 graph nodes,
2,132,153 directed edges, 7,818 named venues, and 65,213 searchable places in the
generated asset set.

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

## Regenerate the assets

From the repo root on Windows, put the extract at `data/raw/java-261118.osm.pbf`
and verify the pinned SHA-256. Build the pipeline distribution, then generate both
copies from that input.

```powershell
Get-FileHash -LiteralPath 'data\raw\java-261118.osm.pbf' -Algorithm SHA256
.\gradlew.bat :pipeline:installDist
$env:JAVA_OPTS = '-Xmx6g'
.\pipeline\build\install\pipeline\bin\pipeline.bat roads --city jabodetabek --pbf data\raw\java-261118.osm.pbf --out app\src\main\assets\cities\jabodetabek
.\pipeline\build\install\pipeline\bin\pipeline.bat roads --city jabodetabek --pbf data\raw\java-261118.osm.pbf --out pipeline\build\tmp\asset-repro
```

The two copies matched on SHA-256 for all three files.

| Asset | Size (bytes) | SHA-256 |
| --- | ---: | --- |
| `roads.bin` | 69,549,184 | `5DB0C25A1BBE674856012F7D98D339B5F863B621E6B01AAE4A28A5E6AF10CEB6` |
| `venues.bin` | 314,873 | `C3360F23C82382692ADAB361D490A8977D90E09C8AFC541428B4DA3A31D96A1C` |
| `places.bin` | 2,151,138 | `8C13B14BE92B378750D7939C7CF04A912EDF7246A1873E7730FEED3F403B0586` |

The CLI stages a complete set inside the output directory and requires atomic
file replacement. If a failed rollback leaves `.meetpoint-staging`, it contains
the recovery files for that directory.

To rerun the reference routes on the current demo asset in PowerShell:

```powershell
$env:MEETPOINT_CALIBRATION_ASSETS = (Resolve-Path -LiteralPath 'app\src\main\assets\cities\jabodetabek').Path
.\gradlew.bat :pipeline:test --tests '*JabodetabekCalibrationTest' --rerun
Select-String -Path 'pipeline\build\test-results\test\TEST-*JabodetabekCalibrationTest.xml' -Pattern 'CALIBRATION [0-9]+'
```
