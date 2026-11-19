package com.example.meetpoint.pipeline

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityFiles
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.VenueCategory
import com.google.protobuf.ByteString
import crosby.binary.Fileformat
import crosby.binary.Osmformat
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.PriorityQueue
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

class OsmImporterTest {
    @TempDir
    lateinit var temporary: Path

    @Test
    fun preservesAttachmentsAndDirectedAccess() {
        val data = OsmImporter.import(City.JABODETABEK, fixture(), congestion = 1.0)
        val graph = data.roads
        val start = graph.nodeAt(-6_200_000, 106_800_000)
        val end = graph.nodeAt(-6_191_000, 106_800_000)
        val edge = graph.edge(start, end)
        assertEquals(100, graph.carSeconds[edge])
        assertEquals(100, graph.motorbikeSeconds[edge])
        assertEquals(-1, graph.nodeAt(-6_194_600, 106_800_100))
        assertContentEquals(intArrayOf(-6_194_600), graph.geometryLatitudes.copyOfRange(
            graph.geometryOffsets[edge], graph.geometryOffsets[edge + 1],
        ))
        val reverse = graph.edge(end, start)
        assertEquals(RoadGraph.BLOCKED, graph.carSeconds[reverse])
        assertTrue(graph.walkSeconds[reverse] > 0)
        val cafe = data.venues.single { it.name == "Kafé" }
        assertEquals(VenueCategory.CAFE, cafe.category)
        assertEquals(PointE6(-6_192_000, 106_810_000), graph.point(cafe.node))
        assertEquals(cafe.node, data.places.single { it.name == "Kafé" }.node)
        assertEquals(VenueCategory.MALL, data.venues.single { it.name == "Mall" }.category)
        assertTrue(data.places.any { it.name == "Stasiun" })
        assertFalse(data.places.any { it.name == "Outside" })
    }

    @Test
    fun importsNamedBarsAndPubs() {
        val data = OsmImporter.import(City.JABODETABEK, fixture(includeBarAndPub = true))
        val venues = data.venues.filter { it.category.name in setOf("BAR", "PUB") }.sortedBy { it.name }
        assertEquals(listOf("Corner Bar", "Corner Pub"), venues.map { it.name })
        assertEquals(listOf("BAR", "PUB"), venues.map { it.category.name })
        assertEquals(
            listOf(PointE6(-6_192_000, 106_810_100), PointE6(-6_192_000, 106_809_900)),
            venues.map { it.point },
        )
        assertEquals(List(2) { PointE6(-6_192_000, 106_810_000) }, venues.map { data.roads.point(it.node) })
    }

    @Test
    fun respectsModeAccessAndDoesNotBridgeTheCityBoundary() {
        val graph = OsmImporter.import(City.JABODETABEK, fixture()).roads
        val split = graph.nodeAt(-6_192_000, 106_810_000)
        val junction = graph.nodeAt(-6_191_000, 106_810_000)
        val first = graph.nodeAt(-6_193_000, 106_810_000)
        val motorway = graph.nodeAt(-6_190_000, 106_810_000)
        val trunk = graph.nodeAt(-6_191_000, 106_811_000)
        val reverseBranch = graph.nodeAt(-6_191_000, 106_812_000)
        val west = graph.nodeAt(-6_191_000, 106_809_000)
        val tollEdge = graph.edge(junction, motorway)
        assertTrue(graph.carSeconds[tollEdge] > 0)
        assertEquals(RoadGraph.BLOCKED, graph.motorbikeSeconds[tollEdge])
        assertEquals(RoadGraph.BLOCKED, graph.walkSeconds[tollEdge])
        assertEquals(RoadGraph.BLOCKED, graph.walkSeconds[graph.edge(junction, trunk)])
        assertEquals(RoadGraph.BLOCKED, graph.motorbikeSeconds[graph.edge(split, junction)])
        assertEquals(RoadGraph.BLOCKED, graph.carSeconds[graph.edge(junction, reverseBranch)])
        assertTrue(graph.carSeconds[graph.edge(reverseBranch, junction)] > 0)
        assertFalse(graph.targets.slice(graph.edges(west)).contains(first))
        assertEquals(-1, graph.nodeAt(-6_821_000, 106_810_000))
    }

    @Test
    fun commandProducesReadableRepeatableAssets() {
        val pbf = fixture()
        val first = temporary.resolve("first")
        val second = temporary.resolve("second")
        for (out in listOf(first, second, first)) {
            generateRoads(arrayOf("roads", "--city", "jabodetabek", "--pbf", pbf.toString(), "--out", out.toString()))
        }
        val data = CityFiles.read(City.JABODETABEK) { Files.newInputStream(first.resolve(it)) }
        assertTrue(data.roads.targets.isNotEmpty())
        assertEquals(4, data.venues.size)
        assertTrue(data.venues.any { it.name == "Mall Relation" })
        for (name in listOf("roads.bin", "venues.bin", "places.bin")) {
            assertContentEquals(Files.readAllBytes(first.resolve(name)), Files.readAllBytes(second.resolve(name)))
        }
    }

    @Test
    fun rejectsInvalidArgumentsAndTruncatedPbf() {
        val usage = assertFailsWith<IllegalArgumentException> { generateRoads(emptyArray()) }.message.orEmpty()
        assertTrue("bandung" in usage)
        assertTrue("jabodetabek" in usage)
        assertFailsWith<IllegalArgumentException> {
            generateRoads(arrayOf("roads", "--city", "unknown", "--pbf", "bad", "--out", temporary.toString()))
        }
        val path = fixture()
        val bytes = Files.readAllBytes(path)
        Files.write(path, bytes.copyOf(bytes.size - 1))
        assertFailsWith<java.io.IOException> { OsmImporter.import(City.JABODETABEK, path) }
    }

    @Test
    fun drivingCannotCrossABlockedNodeOrUseDestinationAccessAsAShortcut() {
        val graph = OsmImporter.import(City.JABODETABEK, fixture()).roads
        for (latitude in listOf(-6_220_000, -6_230_000)) {
            val start = graph.nodeAt(latitude, 106_800_000)
            assertTrue(start >= 0)
            assertTrue(graph.edges(start).all { graph.carSeconds[it] == RoadGraph.BLOCKED })
            assertTrue(graph.edges(start).all { graph.motorbikeSeconds[it] == RoadGraph.BLOCKED })
            assertTrue(graph.edges(start).any { graph.walkSeconds[it] > 0 })
        }
    }

    @Test
    fun snapsToSurfaceRoadsAndDropsOutOfReachFeatures() {
        val imported = OsmImporter.import(City.JABODETABEK, fixture())
        val venue = imported.venues.single { it.name == "Toll-side café" }
        assertEquals(PointE6(-6_190_000, 106_810_000), venue.point)
        assertEquals(PointE6(-6_191_000, 106_810_000), imported.roads.point(venue.node))
        assertFalse(imported.venues.any { it.name == "Remote café" })
    }

    @Test
    fun respectsDirectionalAndModeSpecificSpeedAndAccessTags() {
        val rates = checkNotNull(RoadSpeeds.profile(mapOf(
            "highway" to "secondary_link", "junction" to "roundabout", "oneway:motorcycle" to "no",
            "foot:forward" to "no", "maxspeed:forward" to "10 mph",
            "maxspeed:motorcycle:forward" to "12 km/h",
        )))
        assertEquals(16.09344, rates.forward.car, 0.00001)
        assertEquals(12.0, rates.forward.motorbike)
        assertEquals(0.0, rates.forward.walk)
        assertEquals(0.0, rates.backward.car)
        assertEquals(35.0, rates.backward.motorbike)
        assertEquals(4.5, rates.backward.walk)
        assertEquals(null, RoadSpeeds.profile(mapOf("highway" to "construction")))
        assertEquals(null, RoadSpeeds.profile(mapOf("highway" to "primary", "access" to "private")))
        assertEquals(null, RoadSpeeds.profile(mapOf("highway" to "pedestrian", "area" to "yes")))
        val steps = checkNotNull(RoadSpeeds.profile(mapOf("highway" to "steps", "oneway" to "yes")))
        assertEquals(4.5, steps.forward.walk)
        assertEquals(0.0, steps.backward.walk)
        val reversible = checkNotNull(RoadSpeeds.profile(mapOf("highway" to "primary", "oneway" to "reversible")))
        assertEquals(0.0, reversible.forward.car)
        assertEquals(0.0, reversible.backward.car)
    }

    @Test
    fun rejectsMalformedZlibAndOversizedBlocks() {
        val badZlib = fixture(wrongRawSize = true)
        assertFailsWith<java.io.IOException> { OsmImporter.import(City.JABODETABEK, badZlib) }
        val oversize = temporary.resolve("oversized.osm.pbf")
        DataOutputStream(Files.newOutputStream(oversize)).use { it.writeInt(65_537) }
        assertFailsWith<java.io.IOException> { OsmImporter.import(City.JABODETABEK, oversize) }
    }

    @Test
    fun commandReportsFailuresAndPreservesExistingPathWhenReplacementIsInvalid() {
        val pbf = fixture()
        val output = Files.createDirectory(temporary.resolve("output"))
        val existing = Files.writeString(output.resolve("roads.bin"), "original")
        val collision = Files.createDirectory(output.resolve("venues.bin"))
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        val out = PrintStream(stdout)
        val errors = PrintStream(stderr)
        val args = arrayOf("roads", "--city", "jabodetabek", "--pbf", pbf.toString(), "--out", output.toString())
        assertEquals(1, runCommand(args, out, errors))
        assertTrue(stderr.toString().contains("Cannot replace"))
        assertEquals("original", Files.readString(existing))
        assertTrue(Files.isDirectory(collision))
        assertEquals(0, runCommand(args.dropLast(1).plus(temporary.resolve("other").toString()).toTypedArray(), out, errors))
        assertTrue(stdout.toString().contains("directed edges"))
        Files.createDirectory(output.resolve(".meetpoint-staging"))
        assertEquals(1, runCommand(args, out, errors))
        assertTrue(stderr.toString().contains("Could not generate city assets"))
    }

    private fun fixture(wrongRawSize: Boolean = false, includeBarAndPub: Boolean = false): Path {
        val strings = mutableListOf("")
        fun index(text: String): Int {
            if (text !in strings) strings.add(text)
            return strings.indexOf(text)
        }
        val nodes = Osmformat.PrimitiveGroup.newBuilder()
        fun node(id: Long, lat: Int, lon: Int, vararg tags: Pair<String, String>) {
            val value = Osmformat.Node.newBuilder().setId(id).setLat(lat * 10L).setLon(lon * 10L)
            for ((key, text) in tags) value.addKeys(index(key)).addVals(index(text))
            nodes.addNodes(value)
        }
        node(1, -6_200_000, 106_800_000)
        node(2, -6_194_600, 106_800_100)
        node(3, -6_191_000, 106_800_000)
        node(4, -6_193_000, 106_810_000)
        node(5, -6_192_000, 106_810_000, "amenity" to "cafe", "name" to "Kafé")
        node(6, -6_191_000, 106_810_000)
        node(7, -6_190_000, 106_810_000, "amenity" to "cafe", "name" to "Toll-side café")
        node(8, -6_191_000, 106_811_000)
        node(9, -6_191_000, 106_812_000)
        node(10, -6_191_000, 106_809_000)
        node(11, -6_821_000, 106_810_000, "place" to "suburb", "name" to "Outside")
        node(21, -6_220_000, 106_800_000)
        node(22, -6_221_000, 106_800_000, "barrier" to "bollard", "motor_vehicle" to "no")
        node(23, -6_222_000, 106_800_000)
        node(24, -6_230_000, 106_800_000)
        node(25, -6_231_000, 106_800_000)
        node(26, -6_300_000, 106_889_000, "amenity" to "cafe", "name" to "Remote café")
        if (includeBarAndPub) {
            node(27, -6_192_000, 106_810_100, "amenity" to "bar", "name" to "Corner Bar")
            node(28, -6_192_000, 106_809_900, "amenity" to "pub", "name" to "Corner Pub")
            node(29, -6_192_000, 106_810_200, "amenity" to "bar")
        }
        val station = Osmformat.DenseNodes.newBuilder().addId(12).addLat(-61_899_000).addLon(1_068_120_000)
            .addKeysVals(index("railway")).addKeysVals(index("station"))
            .addKeysVals(index("name")).addKeysVals(index("Stasiun")).addKeysVals(0)
        val ways = Osmformat.PrimitiveGroup.newBuilder()
        fun way(id: Long, refs: List<Long>, vararg tags: Pair<String, String>) {
            val value = Osmformat.Way.newBuilder().setId(id)
            var previous = 0L
            for (ref in refs) {
                value.addRefs(ref - previous)
                previous = ref
            }
            for ((key, text) in tags) value.addKeys(index(key)).addVals(index(text))
            ways.addWays(value)
        }
        way(101, listOf(1, 2, 3), "highway" to "primary", "maxspeed" to "36", "oneway" to "yes")
        way(102, listOf(4, 5), "highway" to "residential", "motorcycle" to "no")
        way(103, listOf(5, 6), "highway" to "residential", "motorcycle" to "no")
        way(104, listOf(6, 7), "highway" to "motorway", "toll" to "yes")
        way(105, listOf(6, 8), "highway" to "trunk")
        way(106, listOf(6, 9), "highway" to "secondary", "oneway" to "-1")
        way(107, listOf(10, 11, 4), "highway" to "residential")
        way(108, listOf(10, 6), "highway" to "residential")
        way(109, listOf(8, 9, 12, 8), "shop" to "mall", "name" to "Mall")
        way(110, listOf(21, 22, 23), "highway" to "residential")
        way(111, listOf(24, 25), "highway" to "residential", "motor_vehicle" to "destination")
        val relation = Osmformat.Relation.newBuilder().setId(201)
            .addMemids(109).addRolesSid(index("outer")).addTypes(Osmformat.Relation.MemberType.WAY)
        for ((key, text) in listOf("type" to "multipolygon", "shop" to "mall", "name" to "Mall Relation")) {
            relation.addKeys(index(key)).addVals(index(text))
        }
        val stringTable = Osmformat.StringTable.newBuilder()
        strings.forEach { stringTable.addS(ByteString.copyFromUtf8(it)) }
        val data = Osmformat.PrimitiveBlock.newBuilder().setStringtable(stringTable)
            .addPrimitivegroup(nodes)
            .addPrimitivegroup(Osmformat.PrimitiveGroup.newBuilder().setDense(station))
            .addPrimitivegroup(ways)
            .addPrimitivegroup(Osmformat.PrimitiveGroup.newBuilder().addRelations(relation)).build()
        val header = Osmformat.HeaderBlock.newBuilder()
            .addRequiredFeatures("OsmSchema-V0.6").addRequiredFeatures("DenseNodes").build()
        return temporary.resolve("fixture.osm.pbf").also { path ->
            DataOutputStream(Files.newOutputStream(path)).use { output ->
                output.writeBlock("OSMHeader", header.toByteString())
                output.writeBlock("OSMData", data.toByteString(), compress = true, wrongRawSize = wrongRawSize)
            }
        }
    }

    private fun DataOutputStream.writeBlock(
        kind: String,
        data: ByteString,
        compress: Boolean = false,
        wrongRawSize: Boolean = false,
    ) {
        val body = Fileformat.Blob.newBuilder()
        if (compress) {
            val compressed = ByteArrayOutputStream()
            DeflaterOutputStream(compressed).use { data.writeTo(it) }
            body.setZlibData(ByteString.copyFrom(compressed.toByteArray()))
                .setRawSize(data.size() - if (wrongRawSize) 1 else 0)
        } else {
            body.setRaw(data)
        }
        val blob = body.build()
        val header = Fileformat.BlobHeader.newBuilder().setType(kind).setDatasize(blob.serializedSize).build()
        writeInt(header.serializedSize)
        header.writeTo(this)
        blob.writeTo(this)
    }

    private fun RoadGraph.nodeAt(lat: Int, lon: Int): Int =
        latitudes.indices.firstOrNull { latitudes[it] == lat && longitudes[it] == lon } ?: -1

    private fun RoadGraph.edges(node: Int): IntRange = offsets[node] until offsets[node + 1]

    private fun RoadGraph.edge(from: Int, to: Int): Int =
        edges(from).single { targets[it] == to }
}

/** Opt-in measurement on the pinned asset. The production fair-search engine arrives in Task 3. */
@EnabledIfEnvironmentVariable(named = "MEETPOINT_CALIBRATION_ASSETS", matches = ".+")
class JabodetabekCalibrationTest {
    @Test
    fun measuresReferenceRoutes() {
        val directory = Path.of(checkNotNull(System.getenv("MEETPOINT_CALIBRATION_ASSETS")))
        val graph = CityFiles.read(City.JABODETABEK) { Files.newInputStream(directory.resolve(it)) }.roads
        val canArrive = BooleanArray(graph.nodeCount)
        for (edge in 0 until graph.edgeCount) {
            if (graph.carSeconds[edge] != RoadGraph.BLOCKED) canArrive[graph.targets[edge]] = true
        }
        val oldTown = PointE6(-6_135_183, 106_813_350)
        val semanggi = PointE6(-6_219_712, 106_814_375)
        val macan = PointE6(-6_191_000, 106_767_930)
        val blokM = PointE6(-6_244_119, 106_797_640)
        val lebakBulus = PointE6(-6_289_283, 106_774_991)
        val monas = PointE6(-6_175_308, 106_827_111)
        val halim = PointE6(-6_265_338, 106_885_553)
        val tamanMini = PointE6(-6_304_493, 106_889_339)
        val ragunan = PointE6(-6_306_882, 106_819_252)
        val kelapaGading = PointE6(-6_157_444, 106_908_460)
        val routes = listOf(
            oldTown to semanggi,
            macan to blokM,
            lebakBulus to monas,
            halim to tamanMini,
            ragunan to blokM,
            kelapaGading to monas,
            PointE6(-6_360_623, 106_827_234) to ragunan,
            PointE6(-6_236_609, 107_000_473) to kelapaGading,
            PointE6(-6_304_861, 106_643_263) to macan,
            PointE6(-6_285_448, 106_728_545) to lebakBulus,
        )
        for ((index, endpoints) in routes.withIndex()) {
            val start = nearest(graph, endpoints.first) { node ->
                canArrive[node] && graph.edgesFrom(node).any { graph.carSeconds[it] > 0 }
            }
            val end = nearest(graph, endpoints.second) { canArrive[it] }
            val result = assertNotNull(
                route(graph, start, end, endpoints.second),
                "Route ${index + 1} has no reachable approach within 500 metres",
            )
            println(
                "CALIBRATION ${index + 1} ${result.seconds} ${result.metres} " +
                    "${endpoints.first.metresTo(graph.point(start)).toInt()} " +
                    "${endpoints.second.metresTo(graph.point(result.node)).toInt()}",
            )
        }
    }

    private fun nearest(graph: RoadGraph, point: PointE6, eligible: (Int) -> Boolean): Int =
        (0 until graph.nodeCount).asSequence().filter(eligible).minBy { graph.point(it).metresTo(point) }

    private fun route(graph: RoadGraph, start: Int, end: Int, destination: PointE6): Label? {
        val times = IntArray(graph.nodeCount) { Int.MAX_VALUE }
        val queue = PriorityQueue(compareBy<Label>({ it.seconds }, { it.metres }, { it.node }))
        var approach: Label? = null
        var approachDistance = 500.0
        times[start] = 0
        queue.add(Label(start, 0, 0))
        while (queue.isNotEmpty()) {
            val next = queue.remove()
            if (next.seconds != times[next.node]) continue
            if (next.node == end) return next
            if (next.node != start &&
                abs(graph.latitudes[next.node] - destination.latitude) <= 4_600 &&
                abs(graph.longitudes[next.node] - destination.longitude) <= 4_600
            ) {
                val separation = destination.metresTo(graph.point(next.node))
                if (separation < approachDistance) {
                    approachDistance = separation
                    approach = next
                }
            }
            for (edge in graph.edgesFrom(next.node)) {
                val cost = graph.carSeconds[edge]
                if (cost == RoadGraph.BLOCKED) continue
                val target = graph.targets[edge]
                val duration = next.seconds + cost
                if (duration >= times[target]) continue
                times[target] = duration
                queue.add(Label(target, duration, next.metres + graph.metres[edge]))
            }
        }
        return approach
    }

    private data class Label(val node: Int, val seconds: Int, val metres: Int)
}
