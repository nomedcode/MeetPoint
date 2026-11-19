package com.example.meetpoint.engine.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CityFilesTest {
    private val first = PointE6(-6_200_000, 106_800_000)
    private val second = PointE6(-6_200_100, 106_800_000)
    private val graph = RoadGraph(
        latitudes = intArrayOf(first.latitude, second.latitude),
        longitudes = intArrayOf(first.longitude, second.longitude),
        offsets = intArrayOf(0, 1, 1),
        targets = intArrayOf(1),
        metres = intArrayOf(11),
        carSeconds = intArrayOf(2),
        motorbikeSeconds = intArrayOf(RoadGraph.BLOCKED),
        walkSeconds = intArrayOf(9),
        geometryOffsets = intArrayOf(0, 1),
        geometryLatitudes = intArrayOf(-6_200_050),
        geometryLongitudes = intArrayOf(106_800_020),
    )
    private val data = CityData(
        City.JABODETABEK,
        graph,
        listOf(Venue(12, "Kafé", VenueCategory.CAFE, first, 0)),
        listOf(Place("Kafé", first, 0), Place("Stasiun", second, 1)),
    )

    @Test
    fun roundTripsAndRejectsTruncatedData() {
        val files = write(data)
        val decoded = read(files)
        assertEquals(data.city, decoded.city)
        assertEquals(data.venues, decoded.venues)
        assertEquals(data.places, decoded.places)
        assertEquals(first, decoded.roads.point(0))
        assertEquals(second, decoded.roads.point(1))
        assertContentEquals(graph.carSeconds, decoded.roads.carSeconds)
        assertContentEquals(graph.geometryLatitudes, decoded.roads.geometryLatitudes)
        val repeated = write(decoded)
        assertEquals(setOf("roads.bin", "venues.bin", "places.bin"), files.keys)
        for ((name, bytes) in files) {
            assertContentEquals(bytes, repeated.getValue(name))
            assertFails { read(files + (name to bytes.copyOf(bytes.size - 1))) }
            assertFails { read(files + (name to (bytes + 0.toByte()))) }
        }
    }

    @Test
    fun roundTripsBarAndPubWithStableExistingCategoryIds() {
        val legacyCategories = listOf("MALL", "CAFE", "RESTAURANT", "FAST_FOOD", "FOOD_COURT")
        assertEquals(legacyCategories, VenueCategory.entries.take(legacyCategories.size).map { it.name })
        val venues = listOf(
            Venue(13, "Bar", VenueCategory.valueOf("BAR"), first, 0),
            Venue(14, "Pub", VenueCategory.valueOf("PUB"), second, 1),
        )
        assertEquals(venues, read(write(data.copy(venues = venues))).venues)
    }

    @Test
    fun rejectsWrongCityPartVersionAndOversizedCount() {
        val files = write(data)
        assertFails { CityFiles.read(City.BANDUNG) { ByteArrayInputStream(files.getValue(it)) } }
        assertFails { read(files + ("places.bin" to files.getValue("venues.bin"))) }
        val roads = files.getValue("roads.bin")
        for ((offset, value) in listOf(0 to 0, 4 to 0)) {
            val altered = roads.copyOf()
            ByteBuffer.wrap(altered).putInt(offset, value)
            assertFails { read(files + ("roads.bin" to altered)) }
        }
        for (count in listOf(Int.MAX_VALUE, -1)) {
            val altered = roads.copyOf()
            ByteBuffer.wrap(altered).putInt(24, count)
            val failure = assertFailsWith<IllegalArgumentException> { read(files + ("roads.bin" to altered)) }
            assertEquals("Invalid city file count: $count", failure.message)
        }
        val short = roads.copyOf(36)
        ByteBuffer.wrap(short).putInt(24, 4_000_000)
        assertFailsWith<java.io.EOFException> { read(files + ("roads.bin" to short)) }
    }

    @Test
    fun roundTripsRoadArraysSpanningSeveralReadChunks() {
        val decoded = read(write(largeData))
        val expected = largeData.roads
        for ((original, copy) in roadArrays(expected).zip(roadArrays(decoded.roads))) {
            assertContentEquals(original, copy)
        }
        assertEquals(largeData.venues, decoded.venues)
    }

    @Test
    fun rejectsRoadFileTruncatedInsideAReadChunk() {
        val files = write(largeData)
        val roads = files.getValue("roads.bin")
        // Header and three counts, then 20,000 whole latitudes and half of the next one.
        val short = roads.copyOf(36 + 20_000 * Int.SIZE_BYTES + 2)
        assertFailsWith<java.io.EOFException> { read(files + ("roads.bin" to short)) }
    }

    @Test
    fun namesAreLimitedByUtf8BytesAndMustDecodeStrictly() {
        // 512 two-byte characters fill the byte limit exactly.
        val longest = "é".repeat(512)
        val decoded = read(write(data.copy(places = listOf(Place(longest, first, 0)))))
        assertEquals(longest, decoded.places.single().name)
        assertFailsWith<IllegalArgumentException> { write(data.copy(places = listOf(Place(longest + "a", first, 0)))) }

        val files = write(data)
        val places = files.getValue("places.bin").copyOf()
        places[nameStart(places)] = 0xFF.toByte()
        assertFailsWith<CharacterCodingException> { read(files + ("places.bin" to places)) }

        // 24-byte header and the entry count, then the first name's declared byte length.
        val oversized = files.getValue("places.bin").copyOf()
        ByteBuffer.wrap(oversized).putInt(28, CityFiles.MAX_NAME_BYTES + 1)
        val failure = assertFailsWith<IllegalArgumentException> { read(files + ("places.bin" to oversized)) }
        assertEquals("Invalid city file count: 1025", failure.message)
    }

    @Test
    fun readRejectsControlBytesBlankNamesAndInvalidUtf8Forms() {
        val files = write(data)
        fun withName(vararg replacement: Int): Map<String, ByteArray> {
            val places = files.getValue("places.bin").copyOf()
            val start = nameStart(places)
            replacement.forEachIndexed { index, byte -> places[start + index] = byte.toByte() }
            return files + ("places.bin" to places)
        }
        for (control in listOf(0x00, 0x0A, 0x1B, 0x7F)) {
            assertFailsWith<IllegalArgumentException> { read(withName(control)) }
        }
        assertFailsWith<IllegalArgumentException> { read(withName(*IntArray(7) { 0x20 })) }
        // Overlong NUL and an encoded lone surrogate both need the strict decoder to reject them.
        assertFailsWith<CharacterCodingException> { read(withName(0xC0, 0x80)) }
        assertFailsWith<CharacterCodingException> { read(withName(0xED, 0xA0, 0x80)) }
    }

    @Test
    fun roundTripsRoadArraysEndingExactlyOnReadChunkBoundaries() {
        for (nodes in listOf(16_384, 32_768)) {
            val chain = chainData(nodes)
            val decoded = read(write(chain))
            for ((original, copy) in roadArrays(chain.roads).zip(roadArrays(decoded.roads))) {
                assertContentEquals(original, copy)
            }
        }
    }

    @Test
    fun rejectsPartsMixedAcrossGenerations() {
        val files = write(data)
        val other = write(data.copy(venues = data.venues.map { it.copy(name = "Different venue") }))
        assertFails { read(files + ("venues.bin" to other.getValue("venues.bin"))) }
    }

    @Test
    fun rejectsInvalidGraphAndAttachments() {
        val files = write(data)
        val roads = files.getValue("roads.bin").copyOf()
        // Header and three counts, then latitudes, longitudes, CSR offsets and targets.
        ByteBuffer.wrap(roads).putInt(36 + (2 + 2 + 3) * Int.SIZE_BYTES, 99)
        assertFails { read(files + ("roads.bin" to roads)) }
        assertFails { write(data.copy(places = listOf(Place("Missing", first, 2)))) }
        assertFails { write(data.copy(venues = listOf(Venue(0, "", VenueCategory.CAFE, first, 0)))) }
        assertFails { write(data.copy(places = listOf(Place("Outside", PointE6(0, 0), 0)))) }
    }

    @Test
    fun cityBoundsAreInclusiveAndCityIdsAreStable() {
        assertEquals(City.JABODETABEK, City.fromId("jabodetabek"))
        assertEquals(City.BANDUNG, City.fromId("bandung"))
        assertEquals(null, City.fromId("jakarta"))
        assertTrue(City.JABODETABEK.contains(PointE6(-6_820_000, 106_400_000)))
        assertTrue(City.JABODETABEK.contains(PointE6(-5_900_000, 107_250_000)))
        assertFalse(City.JABODETABEK.contains(PointE6(-5_899_999, 107_250_000)))
    }

    // A one-way chain longer than the reader's 16,384-int chunk, with distinct values in every array.
    private val largeData = chainData(40_000)

    private fun chainData(nodes: Int): CityData {
        val edges = nodes - 1
        val chain = RoadGraph(
            latitudes = IntArray(nodes) { -6_200_000 - it },
            longitudes = IntArray(nodes) { 106_800_000 + it },
            offsets = IntArray(nodes + 1) { minOf(it, edges) },
            targets = IntArray(edges) { it + 1 },
            metres = IntArray(edges) { 10 + it },
            carSeconds = IntArray(edges) { 1 + it },
            motorbikeSeconds = IntArray(edges) { if (it % 7 == 0) RoadGraph.BLOCKED else 2 + it },
            walkSeconds = IntArray(edges) { 3 + it },
            geometryOffsets = IntArray(edges + 1) { it },
            geometryLatitudes = IntArray(edges) { -6_200_000 - it },
            geometryLongitudes = IntArray(edges) { 106_800_001 + it },
        )
        return CityData(City.JABODETABEK, chain, listOf(Venue(7, "Ujung", VenueCategory.CAFE, first, edges)), emptyList())
    }

    /** Offset of the seven-byte "Stasiun" name inside an encoded places file. */
    private fun nameStart(places: ByteArray): Int {
        val name = "Stasiun".encodeToByteArray()
        return (0..places.size - name.size).first { places.copyOfRange(it, it + name.size).contentEquals(name) }
    }

    private fun roadArrays(roads: RoadGraph): List<IntArray> = with(roads) {
        listOf(
            latitudes, longitudes, offsets, targets, metres, carSeconds, motorbikeSeconds, walkSeconds,
            geometryOffsets, geometryLatitudes, geometryLongitudes,
        )
    }

    private fun write(cityData: CityData): Map<String, ByteArray> {
        val streams = mutableMapOf<String, ByteArrayOutputStream>()
        CityFiles.write(cityData) { name -> ByteArrayOutputStream().also { streams[name] = it } }
        return streams.mapValues { it.value.toByteArray() }
    }

    private fun read(files: Map<String, ByteArray>): CityData =
        CityFiles.read(City.JABODETABEK) { ByteArrayInputStream(files.getValue(it)) }
}
