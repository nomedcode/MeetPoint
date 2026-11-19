package com.example.meetpoint.pipeline

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityFiles
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.VenueCategory
import com.google.protobuf.ByteString
import crosby.binary.Fileformat
import crosby.binary.Osmformat
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class OsmImporterTest {
    @TempDir
    lateinit var temporary: Path

    @Test
    fun preservesAttachmentsAndDirectedAccess() {
        val data = OsmImporter.import(City.JABODETABEK, fixture())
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
        for (out in listOf(first, second)) {
            generateRoads(arrayOf("roads", "--city", "jabodetabek", "--pbf", pbf.toString(), "--out", out.toString()))
        }
        val data = CityFiles.read(City.JABODETABEK) { Files.newInputStream(first.resolve(it)) }
        assertTrue(data.roads.targets.isNotEmpty())
        assertEquals(2, data.venues.size)
        for (name in listOf("roads.bin", "venues.bin", "places.bin")) {
            assertContentEquals(Files.readAllBytes(first.resolve(name)), Files.readAllBytes(second.resolve(name)))
        }
    }

    @Test
    fun rejectsInvalidArgumentsAndTruncatedPbf() {
        assertFailsWith<IllegalArgumentException> { generateRoads(emptyArray()) }
        assertFailsWith<IllegalArgumentException> {
            generateRoads(arrayOf("roads", "--city", "unknown", "--pbf", "bad", "--out", temporary.toString()))
        }
        val path = fixture()
        val bytes = Files.readAllBytes(path)
        Files.write(path, bytes.copyOf(bytes.size - 1))
        assertFailsWith<java.io.IOException> { OsmImporter.import(City.JABODETABEK, path) }
    }

    private fun fixture(): Path {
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
        node(7, -6_190_000, 106_810_000)
        node(8, -6_191_000, 106_811_000)
        node(9, -6_191_000, 106_812_000)
        node(10, -6_191_000, 106_809_000)
        node(11, -6_821_000, 106_810_000, "place" to "suburb", "name" to "Outside")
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
        way(102, listOf(4, 5), "highway" to "residential")
        way(103, listOf(5, 6), "highway" to "residential", "motorcycle" to "no")
        way(104, listOf(6, 7), "highway" to "motorway", "toll" to "yes")
        way(105, listOf(6, 8), "highway" to "trunk")
        way(106, listOf(6, 9), "highway" to "secondary", "oneway" to "-1")
        way(107, listOf(10, 11, 4), "highway" to "residential")
        way(108, listOf(10, 6), "highway" to "residential")
        way(109, listOf(8, 9, 12, 8), "shop" to "mall", "name" to "Mall")
        val stringTable = Osmformat.StringTable.newBuilder()
        strings.forEach { stringTable.addS(ByteString.copyFromUtf8(it)) }
        val data = Osmformat.PrimitiveBlock.newBuilder().setStringtable(stringTable)
            .addPrimitivegroup(nodes)
            .addPrimitivegroup(Osmformat.PrimitiveGroup.newBuilder().setDense(station))
            .addPrimitivegroup(ways).build()
        val header = Osmformat.HeaderBlock.newBuilder()
            .addRequiredFeatures("OsmSchema-V0.6").addRequiredFeatures("DenseNodes").build()
        return temporary.resolve("fixture.osm.pbf").also { path ->
            DataOutputStream(Files.newOutputStream(path)).use { output ->
                output.writeBlock("OSMHeader", header.toByteString())
                output.writeBlock("OSMData", data.toByteString())
            }
        }
    }

    private fun DataOutputStream.writeBlock(kind: String, data: ByteString) {
        val blob = Fileformat.Blob.newBuilder().setRaw(data).build()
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
