package com.example.meetpoint.pipeline

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.CityFiles
import com.example.meetpoint.engine.data.Place
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.google.protobuf.ByteString
import crosby.binary.Fileformat
import crosby.binary.Osmformat
import java.io.DataInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.ArrayDeque
import java.util.zip.InflaterInputStream
import kotlin.math.cos
import kotlin.math.roundToInt

internal object OsmImporter {
    fun import(city: City, path: Path, congestion: Double = RoadSpeeds.CONGESTION_MULTIPLIER): CityData {
        require(congestion in 1.0..5.0) { "Invalid road congestion multiplier" }
        val builder = CityBuilder(city, congestion)
        Files.newInputStream(path).buffered().use { PbfReader(DataInputStream(it), builder).read() }
        return builder.finish()
    }
}

private class PbfReader(private val input: DataInputStream, private val builder: CityBuilder) {
    private var headerSeen = false
    private var phase = 0

    fun read() {
        try {
            while (true) {
                val first = input.read()
                if (first == -1) break
                val headerSize = (first shl 24) or (input.readUnsignedByte() shl 16) or input.readUnsignedShort()
                val header = Fileformat.BlobHeader.parseFrom(input.bytes(headerSize, 64 * 1024))
                val blob = Fileformat.Blob.parseFrom(input.bytes(header.datasize, MAX_BLOCK))
                when (header.type) {
                    "OSMHeader" -> readHeader(blob.payload())
                    "OSMData" -> {
                        require(headerSeen) { "OSM data before PBF header" }
                        readData(Osmformat.PrimitiveBlock.parseFrom(blob.payload()))
                    }
                }
            }
            require(headerSeen) { "Missing PBF header" }
        } catch (error: IllegalArgumentException) {
            throw IOException("Invalid OSM PBF: ${error.message}", error)
        } catch (error: IndexOutOfBoundsException) {
            throw IOException("Invalid index in OSM PBF", error)
        } catch (error: ArithmeticException) {
            throw IOException("Invalid coordinate or ID in OSM PBF", error)
        }
    }

    private fun readHeader(payload: ByteString) {
        val features = Osmformat.HeaderBlock.parseFrom(payload).requiredFeaturesList
        require(!headerSeen && "OsmSchema-V0.6" in features && features.all { it in supportedFeatures }) {
            "Unsupported or repeated PBF header"
        }
        headerSeen = true
    }

    private fun readData(block: Osmformat.PrimitiveBlock) {
        val granularity = block.granularity
        require(granularity > 0) { "Invalid PBF coordinate granularity" }
        val stringTable = block.stringtable
        val strings = arrayOfNulls<String>(stringTable.sCount)
        require(strings.isNotEmpty() && stringTable.getS(0).isEmpty) { "Invalid PBF string table" }
        fun string(index: Int): String = strings[index] ?: stringTable.getS(index).toStringUtf8().also {
            strings[index] = it
        }
        fun tags(keys: List<Int>, values: List<Int>): Map<String, String> {
            require(keys.size == values.size) { "Unpaired PBF tags" }
            if (keys.isEmpty()) return emptyMap()
            return buildMap { for (index in keys.indices) put(string(keys[index]), string(values[index])) }
        }
        fun point(lat: Long, lon: Long): PointE6? {
            val latE9 = Math.addExact(block.latOffset, Math.multiplyExact(lat, granularity.toLong()))
            val lonE9 = Math.addExact(block.lonOffset, Math.multiplyExact(lon, granularity.toLong()))
            if (latE9 !in -90_000_000_000L..90_000_000_000L || lonE9 !in -180_000_000_000L..180_000_000_000L) {
                throw IllegalArgumentException("OSM coordinate outside the world")
            }
            return builder.pointInCity(latE9, lonE9)
        }
        for (group in block.primitivegroupList) {
            if (group.nodesCount > 0 || group.hasDense()) require(phase == 0) { "PBF nodes must precede ways" }
            for (node in group.nodesList) {
                val location = point(node.lat, node.lon) ?: continue
                builder.node(node.id, location, tags(node.keysList, node.valsList))
            }
            if (group.hasDense()) {
                val dense = group.dense
                require(dense.idCount == dense.latCount && dense.idCount == dense.lonCount) { "Unpaired dense nodes" }
                var id = 0L
                var lat = 0L
                var lon = 0L
                var tagIndex = 0
                for (index in 0 until dense.idCount) {
                    id = Math.addExact(id, dense.getId(index))
                    lat = Math.addExact(lat, dense.getLat(index))
                    lon = Math.addExact(lon, dense.getLon(index))
                    val location = point(lat, lon)
                    val tags = if (location != null) mutableMapOf<String, String>() else null
                    if (dense.keysValsCount != 0) {
                        while (true) {
                            val key = dense.getKeysVals(tagIndex++)
                            if (key == 0) break
                            val value = dense.getKeysVals(tagIndex++)
                            tags?.put(string(key), string(value))
                        }
                    }
                    if (location != null) builder.node(id, location, checkNotNull(tags))
                }
                require(tagIndex == dense.keysValsCount) { "Unexpected dense node tags" }
            }
            if (group.waysCount > 0) {
                require(phase <= 1) { "PBF ways must precede relations" }
                phase = 1
            }
            for (way in group.waysList) {
                builder.way(way.id, way.refsList) { tags(way.keysList, way.valsList) }
            }
            if (group.relationsCount > 0) phase = 2
            for (relation in group.relationsList) {
                if (relation.keysCount < 2) continue
                builder.relation(relation, tags(relation.keysList, relation.valsList), ::string)
            }
        }
    }

    private fun DataInputStream.bytes(size: Int, limit: Int): ByteArray {
        require(size in 1..limit) { "Invalid PBF block size: $size" }
        return ByteArray(size).also { readFully(it) }
    }

    private fun Fileformat.Blob.payload(): ByteString = when {
        hasRaw() -> raw.also { require(it.size() in 1..MAX_BLOCK) { "Invalid raw PBF block" } }
        hasZlibData() -> DataInputStream(InflaterInputStream(zlibData.newInput())).use {
            val result = it.bytes(rawSize, MAX_BLOCK)
            require(it.read() == -1) { "PBF block exceeds its declared size" }
            ByteString.copyFrom(result)
        }
        else -> throw IOException("Unsupported PBF block compression")
    }

    private companion object {
        const val MAX_BLOCK = 32 * 1024 * 1024
        val supportedFeatures = setOf("OsmSchema-V0.6", "DenseNodes")
    }
}

private class CityBuilder(private val city: City, private val congestion: Double) {
    private val nodes = HashMap<Long, OsmNode>()
    private val shapes = HashMap<Long, Bounds>()
    private val roadNodes = ArrayList<RoadNode>()
    private val segments = ArrayList<Segment>()
    private val features = ArrayList<Feature>()
    private val projection = LocalProjection(city)

    fun pointInCity(latitudeE9: Long, longitudeE9: Long): PointE6? {
        val latitude = Math.floorDiv(latitudeE9 + 500, 1_000L).toInt()
        val longitude = Math.floorDiv(longitudeE9 + 500, 1_000L).toInt()
        return if (city.contains(latitude, longitude)) PointE6(latitude, longitude) else null
    }

    fun node(id: Long, point: PointE6, tags: Map<String, String>) {
        require(id > 0) { "Invalid OSM node ID" }
        nodes[id] = OsmNode(point, RoadSpeeds.nodeAccess(tags))
        feature(id, 0, point, tags)
    }

    fun way(id: Long, deltas: List<Long>, readTags: () -> Map<String, String>) {
        if (deltas.size < 2) return
        var ref = 0L
        val firstLocal = deltas.indexOfFirst {
            ref = Math.addExact(ref, it)
            nodes.containsKey(ref)
        }
        if (firstLocal == -1) return
        val tags = readTags()
        val profile = RoadSpeeds.profile(tags)
        var previous: OsmNode? = null
        var bounds: Bounds? = null
        var fullyInside = firstLocal == 0
        for (index in firstLocal until deltas.size) {
            if (index != firstLocal) ref = Math.addExact(ref, deltas[index])
            val current = nodes[ref]
            if (current == null) {
                fullyInside = false
            } else {
                if (fullyInside) bounds = bounds?.apply { add(current.point) } ?: Bounds(current.point)
                if (previous != null && previous !== current && profile != null) connect(previous, current, profile)
            }
            previous = current
        }
        if (fullyInside && bounds != null) {
            shapes[id] = bounds
            feature(id, 1, bounds.centre(), tags)
        }
    }

    fun relation(relation: Osmformat.Relation, tags: Map<String, String>, string: (Int) -> String) {
        if (tags["type"] != "multipolygon" || tags["name"].isNullOrBlank()) return
        require(relation.memidsCount == relation.typesCount && relation.memidsCount == relation.rolesSidCount) {
            "Unpaired relation members"
        }
        var member = 0L
        var bounds: Bounds? = null
        for (index in 0 until relation.memidsCount) {
            member = Math.addExact(member, relation.getMemids(index))
            if (relation.getTypes(index) != Osmformat.Relation.MemberType.WAY) continue
            if (string(relation.getRolesSid(index)) !in outerRoles) continue
            val shape = shapes[member] ?: return
            if (bounds == null) bounds = Bounds(shape.centre())
            bounds.add(shape)
        }
        if (bounds != null) feature(relation.id, 2, bounds.centre(), tags)
    }

    private fun feature(id: Long, kind: Int, point: PointE6, tags: Map<String, String>) {
        val rawName = tags["name"] ?: return
        val category = when {
            tags["shop"] == "mall" -> VenueCategory.MALL
            tags["amenity"] == "cafe" -> VenueCategory.CAFE
            tags["amenity"] == "restaurant" -> VenueCategory.RESTAURANT
            tags["amenity"] == "fast_food" -> VenueCategory.FAST_FOOD
            tags["amenity"] == "food_court" -> VenueCategory.FOOD_COURT
            tags["amenity"] == "bar" -> VenueCategory.BAR
            tags["amenity"] == "pub" -> VenueCategory.PUB
            else -> null
        }
        if (category == null && placeKeys.none(tags::containsKey) && tags["railway"] !in stationTags) return
        val name = rawName.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
        if (name.isBlank() || name.encodeToByteArray().size > CityFiles.MAX_NAME_BYTES) return
        val stableId = Math.addExact(Math.multiplyExact(id, 4), kind.toLong())
        features.add(Feature(stableId, name, point, category))
    }

    private fun connect(first: OsmNode, second: OsmNode, profile: RoadProfile) {
        val distance = first.point.metresTo(second.point)
        val nodeAccess = first.access and second.access
        val forward = profile.forward.travelTime(distance, congestion).withAccess(nodeAccess)
        val backward = profile.backward.travelTime(distance, congestion).withAccess(nodeAccess)
        val access = forward.accessMask or backward.accessMask
        if (access == 0) return
        val from = roadIndex(first)
        val to = roadIndex(second)
        roadNodes[from].access = roadNodes[from].access or access
        roadNodes[to].access = roadNodes[to].access or access
        roadNodes[from].segments.add(segments.size)
        roadNodes[to].segments.add(segments.size)
        segments.add(Segment(from, to, distance.roundToInt().coerceAtLeast(1), forward, backward))
    }

    private fun roadIndex(node: OsmNode): Int {
        if (node.roadIndex == -1) {
            node.roadIndex = roadNodes.size
            roadNodes.add(RoadNode(node.point))
        }
        return node.roadIndex
    }

    fun finish(): CityData {
        require(segments.isNotEmpty()) { "No roads found within ${city.id}" }
        nodes.clear()
        shapes.clear()
        val index = RoadIndex(city, projection, roadNodes)
        val snapAccess = when {
            roadNodes.any { surfaceAccess(it.access) } -> SnapAccess.SURFACE
            roadNodes.any { it.access and 3 != 0 } -> SnapAccess.MOTOR
            else -> SnapAccess.ANY
        }
        for ((id, node) in roadNodes.withIndex()) {
            val eligible = when (snapAccess) {
                SnapAccess.SURFACE -> surfaceAccess(node.access)
                SnapAccess.MOTOR -> node.access and 3 != 0
                SnapAccess.ANY -> true
            }
            if (eligible) index.add(id, node.point)
        }
        val attached = features.mapNotNull { feature ->
            val node = index.nearest(feature.point) ?: return@mapNotNull null
            roadNodes[node].keep = true
            feature to node
        }
        val newIndices = IntArray(roadNodes.size) { -1 }
        val graph = compress(newIndices)
        val venues = attached.mapNotNull { (feature, road) ->
            feature.category?.let { Venue(feature.id, feature.name, it, feature.point, newIndices[road]) }
        }.sortedBy(Venue::id)
        val places = attached.map { (feature, road) ->
            Place(feature.name, feature.point, newIndices[road])
        }.distinct().sortedWith(compareBy({ it.name }, { it.point.latitude }, { it.point.longitude }, { it.node }))
        return CityData(city, graph, venues, places)
    }

    private fun compress(newIndices: IntArray): RoadGraph {
        val retained = BooleanArray(roadNodes.size) { isAnchor(it) }
        val visited = BooleanArray(segments.size)
        val outgoing = arrayOfNulls<MutableList<Edge>>(roadNodes.size)
        for (node in roadNodes.indices) {
            if (retained[node]) compressFrom(node, retained, visited, outgoing)
        }
        // A closed ring of degree-two nodes can have no other anchor.
        for (index in segments.indices) {
            if (!visited[index]) {
                val anchor = segments[index].first
                retained[anchor] = true
                compressFrom(anchor, retained, visited, outgoing)
            }
        }
        var nodeCount = 0
        var edgeCount = 0
        var geometryCount = 0
        for (node in roadNodes.indices) {
            if (!retained[node]) continue
            newIndices[node] = nodeCount++
            outgoing[node]?.forEach {
                edgeCount++
                geometryCount += it.geometry.size
            }
        }
        val graph = RoadGraph(
            IntArray(nodeCount), IntArray(nodeCount), IntArray(nodeCount + 1),
            IntArray(edgeCount), IntArray(edgeCount), IntArray(edgeCount), IntArray(edgeCount), IntArray(edgeCount),
            IntArray(edgeCount + 1), IntArray(geometryCount), IntArray(geometryCount),
        )
        var edge = 0
        var geometry = 0
        for (oldIndex in roadNodes.indices) {
            val node = newIndices[oldIndex]
            if (node == -1) continue
            val point = roadNodes[oldIndex].point
            graph.latitudes[node] = point.latitude
            graph.longitudes[node] = point.longitude
            graph.offsets[node] = edge
            for (connection in outgoing[oldIndex].orEmpty()) {
                graph.targets[edge] = newIndices[connection.to]
                graph.metres[edge] = connection.metres
                graph.carSeconds[edge] = connection.costs.car
                graph.motorbikeSeconds[edge] = connection.costs.motorbike
                graph.walkSeconds[edge] = connection.costs.walk
                graph.geometryOffsets[edge++] = geometry
                for (via in connection.geometry) {
                    graph.geometryLatitudes[geometry] = via.latitude
                    graph.geometryLongitudes[geometry++] = via.longitude
                }
            }
        }
        graph.offsets[nodeCount] = edgeCount
        graph.geometryOffsets[edgeCount] = geometryCount
        return graph
    }

    private fun isAnchor(index: Int): Boolean {
        val node = roadNodes[index]
        if (node.keep || node.segments.size != 2) return true
        val first = segments[node.segments[0]]
        val second = segments[node.segments[1]]
        return first.other(index) == second.other(index) ||
            first.toward(index).accessMask != second.from(index).accessMask ||
            second.toward(index).accessMask != first.from(index).accessMask
    }

    private fun compressFrom(
        start: Int,
        retained: BooleanArray,
        visited: BooleanArray,
        outgoing: Array<MutableList<Edge>?>,
    ) {
        fun append(from: Int, to: Int, metres: Int, costs: TravelTimes, geometry: List<PointE6>) {
            if (costs.accessMask == 0) return
            val row = outgoing[from] ?: ArrayList<Edge>().also { outgoing[from] = it }
            row.add(Edge(to, metres, costs, geometry))
        }
        for (initial in roadNodes[start].segments) {
            if (visited[initial]) continue
            var segmentIndex = initial
            var segment = segments[segmentIndex]
            var end = segment.other(start)
            var length = segment.metres
            var forward = segment.from(start)
            var backward = segment.toward(start)
            val via = ArrayList<PointE6>()
            visited[segmentIndex] = true
            while (!retained[end]) {
                via.add(roadNodes[end].point)
                val connected = roadNodes[end].segments
                segmentIndex = if (connected[0] == segmentIndex) connected[1] else connected[0]
                segment = segments[segmentIndex]
                visited[segmentIndex] = true
                length = Math.addExact(length, segment.metres)
                forward += segment.from(end)
                backward += segment.toward(end)
                end = segment.other(end)
            }
            val interior = projection.simplify(roadNodes[start].point, via, roadNodes[end].point)
            append(start, end, length, forward, interior)
            append(end, start, length, backward, interior.asReversed())
        }
    }

    private fun surfaceAccess(access: Int): Boolean = access and 4 != 0 && access and 3 != 0

    private enum class SnapAccess { SURFACE, MOTOR, ANY }

    private class OsmNode(val point: PointE6, val access: Int, var roadIndex: Int = -1)
    private class RoadNode(val point: PointE6) {
        val segments = ArrayList<Int>(2)
        var access = 0
        var keep = false
    }

    private data class Segment(
        val first: Int,
        val second: Int,
        val metres: Int,
        val forward: TravelTimes,
        val backward: TravelTimes,
    ) {
        fun other(node: Int): Int = if (node == first) second else first
        fun from(node: Int): TravelTimes = if (node == first) forward else backward
        fun toward(node: Int): TravelTimes = if (node == first) backward else forward
    }

    private data class Edge(val to: Int, val metres: Int, val costs: TravelTimes, val geometry: List<PointE6>)
    private data class Feature(val id: Long, val name: String, val point: PointE6, val category: VenueCategory?)

    private companion object {
        val outerRoles = setOf("", "outer")
        val stationTags = setOf("station", "halt", "tram_stop")
        val placeKeys = setOf("amenity", "shop", "tourism", "leisure", "historic", "place", "public_transport", "aeroway")
    }

    private class RoadIndex(
        private val city: City,
        private val projection: LocalProjection,
        private val roadNodes: List<RoadNode>,
    ) {
        private val rows = (city.north - city.south) / CELL_SIZE + 1
        private val columns = (city.east - city.west) / CELL_SIZE + 1
        private val cells = arrayOfNulls<MutableList<Int>>(rows * columns)

        fun add(id: Int, point: PointE6) {
            val cell = row(point) * columns + column(point)
            val list = cells[cell] ?: ArrayList<Int>().also { cells[cell] = it }
            list.add(id)
        }

        fun nearest(point: PointE6): Int? {
            val row = row(point)
            val column = column(point)
            var best = -1
            var bestDistance = MAX_SNAP_DISTANCE * MAX_SNAP_DISTANCE
            fun visit(y: Int, west: Int, east: Int) {
                for (x in west..east) {
                    for (node in cells[y * columns + x].orEmpty()) {
                        val distance = projection.distanceSquared(point, roadNodes[node].point)
                        if (distance < bestDistance || (distance == bestDistance && node < best)) {
                            bestDistance = distance
                            best = node
                        }
                    }
                }
            }
            for (radius in 0 until maxOf(rows, columns)) {
                val south = maxOf(0, row - radius)
                val north = minOf(rows - 1, row + radius)
                val west = maxOf(0, column - radius)
                val east = minOf(columns - 1, column + radius)
                for (y in south..north) {
                    if (y == row - radius || y == row + radius) {
                        visit(y, west, east)
                    } else {
                        if (west == column - radius) visit(y, west, west)
                        if (east == column + radius) visit(y, east, east)
                    }
                }
                var beyond = Double.POSITIVE_INFINITY
                if (south > 0) beyond = minOf(beyond, (point.latitude - (city.south + south * CELL_SIZE)).toDouble())
                if (north < rows - 1) beyond = minOf(beyond, (city.south + (north + 1) * CELL_SIZE - point.latitude).toDouble())
                if (west > 0) beyond = minOf(beyond, projection.longitude(point.longitude - (city.west + west * CELL_SIZE)))
                if (east < columns - 1) beyond = minOf(beyond, projection.longitude(city.west + (east + 1) * CELL_SIZE - point.longitude))
                if (bestDistance < beyond * beyond) return best.takeIf { it != -1 }
            }
            return best.takeIf { it != -1 }
        }

        private fun row(point: PointE6): Int = (point.latitude - city.south) / CELL_SIZE
        private fun column(point: PointE6): Int = (point.longitude - city.west) / CELL_SIZE

        private companion object {
            const val CELL_SIZE = 2_000
            const val MAX_SNAP_DISTANCE = 6_750.0 // Approximately 750 metres in the local projection.
        }
    }
}

private class Bounds(point: PointE6) {
    private var south = point.latitude
    private var west = point.longitude
    private var north = point.latitude
    private var east = point.longitude

    fun add(point: PointE6) {
        south = minOf(south, point.latitude)
        west = minOf(west, point.longitude)
        north = maxOf(north, point.latitude)
        east = maxOf(east, point.longitude)
    }

    fun add(bounds: Bounds) {
        add(PointE6(bounds.south, bounds.west))
        add(PointE6(bounds.north, bounds.east))
    }

    fun centre(): PointE6 = PointE6((south + north) / 2, (west + east) / 2)
}

private class LocalProjection(city: City) {
    private val longitudeScale = cos((city.south + city.north) * kotlin.math.PI / 360_000_000)

    fun longitude(delta: Int): Double = delta * longitudeScale

    fun distanceSquared(first: PointE6, second: PointE6): Double {
        val x = longitude(first.longitude - second.longitude)
        val y = (first.latitude - second.latitude).toDouble()
        return x * x + y * y
    }

    fun simplify(start: PointE6, interior: List<PointE6>, end: PointE6): List<PointE6> {
        if (interior.isEmpty()) return emptyList()
        val points = listOf(start) + interior + end
        val keep = BooleanArray(points.size)
        val ranges = ArrayDeque<IntRange>()
        ranges.add(0..points.lastIndex)
        while (ranges.isNotEmpty()) {
            val range = ranges.removeLast()
            var farthest = -1
            var separation = 36.0 * 36.0 // Approximately four metres in E6 coordinates.
            for (index in range.first + 1 until range.last) {
                val distance = fromLine(points[index], points[range.first], points[range.last])
                if (distance > separation) {
                    separation = distance
                    farthest = index
                }
            }
            if (farthest != -1) {
                keep[farthest] = true
                ranges.add(range.first..farthest)
                ranges.add(farthest..range.last)
            }
        }
        return points.filterIndexed { index, _ -> keep[index] }
    }

    private fun fromLine(point: PointE6, start: PointE6, end: PointE6): Double {
        val x = longitude(point.longitude - start.longitude)
        val y = (point.latitude - start.latitude).toDouble()
        val lineX = longitude(end.longitude - start.longitude)
        val lineY = (end.latitude - start.latitude).toDouble()
        val length = lineX * lineX + lineY * lineY
        val fraction = if (length == 0.0) 0.0 else ((x * lineX + y * lineY) / length).coerceIn(0.0, 1.0)
        val dx = x - fraction * lineX
        val dy = y - fraction * lineY
        return dx * dx + dy * dy
    }
}
