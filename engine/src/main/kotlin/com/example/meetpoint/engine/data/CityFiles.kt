package com.example.meetpoint.engine.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Shared JVM I/O for the standalone pipeline and Android asset loader. */
object CityFiles {
    private const val MAGIC = 0x4D504354 // MPCT
    private const val VERSION = 1
    private const val MAX_NODES = 4_000_000
    private const val MAX_EDGES = 10_000_000
    private const val MAX_GEOMETRY = 12_000_000
    private const val MAX_ENTRIES = 1_000_000
    private const val READ_CHUNK_INTS = 16_384
    const val MAX_NAME_BYTES = 1_024

    private enum class Part(val filename: String, val code: Int) {
        ROADS("roads.bin", 1),
        VENUES("venues.bin", 2),
        PLACES("places.bin", 3),
    }

    fun read(city: City, open: (String) -> InputStream): CityData {
        val (generation, roads) = readPart(city, Part.ROADS, open) {
            val nodes = count(MAX_NODES)
            val edges = count(MAX_EDGES)
            val geometry = count(MAX_GEOMETRY)
            RoadGraph(
                ints(nodes), ints(nodes), ints(nodes + 1),
                ints(edges), ints(edges), ints(edges), ints(edges), ints(edges),
                ints(edges + 1), ints(geometry), ints(geometry),
            ).also { it.validate(city) }
        }
        val (_, venues) = readPart(city, Part.VENUES, open, generation) {
            readEntries {
                val id = readLong()
                val category = VenueCategory.entries.getOrNull(readUnsignedByte())
                require(id > 0 && category != null) { "Invalid venue ID or category" }
                val (name, point, node) = attachment(city, roads)
                Venue(id, name, category, point, node)
            }
        }
        val (_, places) = readPart(city, Part.PLACES, open, generation) {
            readEntries { attachment(city, roads) }
        }
        return CityData(city, roads, venues, places)
    }

    fun write(data: CityData, open: (String) -> OutputStream) {
        val (city, roads, venues, places) = data
        roads.validate(city)
        require(roads.nodeCount <= MAX_NODES && roads.edgeCount <= MAX_EDGES) { "Too many roads" }
        require(roads.geometryLatitudes.size <= MAX_GEOMETRY) { "Too many road geometry points" }
        require(venues.size <= MAX_ENTRIES && places.size <= MAX_ENTRIES) { "Too many venues or places" }
        for (venue in venues) {
            require(venue.id > 0) { "Invalid venue ID" }
            validateAttachment(city, roads, venue.name, venue.point, venue.node)
        }
        for (place in places) validateAttachment(city, roads, place.name, place.point, place.node)
        // All three parts must come from the same generation even if the city and version agree.
        val digest = MessageDigest.getInstance("SHA-256")
        DataOutputStream(DigestOutputStream(discard, digest).buffered()).use { output ->
            for (part in Part.entries) {
                output.writeInt(part.code)
                output.writeBody(part, data)
            }
        }
        val generation = ByteBuffer.wrap(digest.digest()).long
        for (part in Part.entries) {
            DataOutputStream(open(part.filename).buffered()).use { output ->
                output.writeInt(MAGIC)
                output.writeInt(VERSION)
                output.writeInt(city.fileId)
                output.writeInt(part.code)
                output.writeLong(generation)
                output.writeBody(part, data)
            }
        }
    }

    private fun DataOutputStream.writeBody(part: Part, data: CityData) {
        when (part) {
            Part.ROADS -> {
                val roads = data.roads
                writeInt(roads.nodeCount)
                writeInt(roads.edgeCount)
                writeInt(roads.geometryLatitudes.size)
                for (values in listOf(
                    roads.latitudes, roads.longitudes, roads.offsets,
                    roads.targets, roads.metres, roads.carSeconds, roads.motorbikeSeconds, roads.walkSeconds,
                    roads.geometryOffsets, roads.geometryLatitudes, roads.geometryLongitudes,
                )) {
                    for (value in values) writeInt(value)
                }
            }
            Part.VENUES -> {
                writeInt(data.venues.size)
                for (venue in data.venues) {
                    writeLong(venue.id)
                    writeByte(venue.category.ordinal)
                    writeAttachment(venue.name, venue.point, venue.node)
                }
            }
            Part.PLACES -> {
                writeInt(data.places.size)
                for (place in data.places) writeAttachment(place.name, place.point, place.node)
            }
        }
    }

    private fun <T> readPart(
        city: City,
        part: Part,
        open: (String) -> InputStream,
        expectedGeneration: Long? = null,
        readBody: DataInputStream.() -> T,
    ): Pair<Long, T> = DataInputStream(open(part.filename).buffered()).use { input ->
        require(input.readInt() == MAGIC && input.readInt() == VERSION) { "Unknown city file format" }
        require(input.readInt() == city.fileId) { "City does not match ${city.id}" }
        require(input.readInt() == part.code) { "Wrong data in ${part.filename}" }
        val generation = input.readLong()
        require(expectedGeneration == null || generation == expectedGeneration) { "Mixed city file generations" }
        val decoded = input.readBody()
        require(input.read() == -1) { "Unexpected trailing data in ${part.filename}" }
        generation to decoded
    }

    private fun DataInputStream.count(maximum: Int): Int =
        readInt().also { require(it in 0..maximum) { "Invalid city file count: $it" } }

    private fun DataInputStream.ints(count: Int): IntArray {
        // Decode whole chunks: one readInt per value costs four synchronized byte reads on Android.
        val chunk = minOf(count, READ_CHUNK_INTS)
        val bytes = ByteArray(chunk * Int.SIZE_BYTES)
        fun readChunk(length: Int): IntArray {
            readFully(bytes, 0, length * Int.SIZE_BYTES)
            return IntArray(length) { index ->
                val start = index * Int.SIZE_BYTES
                ((bytes[start].toInt() and 0xff) shl 24) or
                    ((bytes[start + 1].toInt() and 0xff) shl 16) or
                    ((bytes[start + 2].toInt() and 0xff) shl 8) or
                    (bytes[start + 3].toInt() and 0xff)
            }
        }

        if (count <= chunk) return readChunk(count)
        // Allocate as bytes arrive, then join once. A truncated file cannot allocate its declared size.
        val chunks = ArrayList<IntArray>()
        var remaining = count
        while (remaining > 0) {
            val values = readChunk(minOf(remaining, chunk))
            chunks.add(values)
            remaining -= values.size
        }
        val values = IntArray(count)
        var offset = 0
        for (block in chunks) {
            block.copyInto(values, offset)
            offset += block.size
        }
        return values
    }

    private fun <T> DataInputStream.readEntries(readEntry: DataInputStream.() -> T): List<T> {
        val count = count(MAX_ENTRIES)
        return ArrayList<T>(minOf(count, 1_024)).apply { repeat(count) { add(readEntry()) } }
    }

    private fun DataInputStream.attachment(city: City, roads: RoadGraph): Place {
        val nameBytes = ByteArray(count(MAX_NAME_BYTES))
        readFully(nameBytes)
        val name = if (nameBytes.all { it >= 0 }) {
            // Every ASCII byte sequence is valid UTF-8; the strict decoder is slow on ART for short names.
            String(nameBytes, Charsets.US_ASCII)
        } else {
            nameBytes.decodeToString(throwOnInvalidSequence = true)
        }
        val point = PointE6(readInt(), readInt())
        val node = readInt()
        validateAttachment(city, roads, name, point, node)
        return Place(name, point, node)
    }

    private fun validateAttachment(city: City, roads: RoadGraph, name: String, point: PointE6, node: Int) {
        require(name.isNotBlank() && name.none(Char::isISOControl) && name.encodeToByteArray().size <= MAX_NAME_BYTES) {
            "Invalid venue or place name"
        }
        require(city.contains(point) && node in 0 until roads.nodeCount) { "Invalid venue or place attachment" }
    }

    private fun DataOutputStream.writeAttachment(name: String, point: PointE6, node: Int) {
        val bytes = name.encodeToByteArray()
        writeInt(bytes.size)
        write(bytes)
        writeInt(point.latitude)
        writeInt(point.longitude)
        writeInt(node)
    }

    private val discard = object : OutputStream() {
        override fun write(value: Int) = Unit
        override fun write(bytes: ByteArray, offset: Int, length: Int) = Unit
    }
}
