package com.example.meetpoint

import androidx.compose.ui.graphics.Color
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.Replay
import com.example.meetpoint.engine.search.TravelMode
import java.util.BitSet

internal data class ReplayDisplay(val replay: Replay, val roads: RoadGraph)

internal sealed interface ReplayState {
    data object Off : ReplayState
    data object Loading : ReplayState
    data object Failed : ReplayState
    data class Ready(val display: ReplayDisplay) : ReplayState
    data class Finished(val routes: String?) : ReplayState
}

internal const val REPLAY_BUCKETS = 30
internal val replayColors = listOf(
    Color(0xFF1251FE), Color(0xFFC44500), Color(0xFF7B3FB2),
    Color(0xFF00835A), Color(0xFFC12E67), Color(0xFF007D99),
)

/**
 * One GeoJSON FeatureCollection for every friend, or null when nothing was checked. Each feature holds one
 * friend's roads for one of [REPLAY_BUCKETS] time buckets, with `friend` and `t` properties.
 */
internal fun buildReplayBuckets(display: ReplayDisplay, checkpoint: () -> Unit): String? {
    val events = display.replay.events
    if (events.isEmpty()) return null
    val roads = display.roads
    val builders = mutableListOf<Array<StringBuilder?>>()
    val drawn = mutableListOf<BitSet>()
    val lastTime = events.timeSecondsAt(events.lastIndex)
    for (index in events.indices) {
        if (index % 1024 == 0) checkpoint()
        val friend = events.friendIndexAt(index)
        val edge = events.edgeIdAt(index)
        val source = sourceNode(roads.offsets, edge)
        while (drawn.size <= friend) drawn.add(BitSet(roads.edgeCount))
        // A two-way road is two directed edges with the same points; draw it once, at its first check.
        if (drawnReverse(roads, drawn[friend], edge, source)) continue
        drawn[friend].set(edge)
        val bucket = if (lastTime == 0L) 0 else
            (events.timeSecondsAt(index).toDouble() / lastTime * (REPLAY_BUCKETS - 1)).toInt()
        while (builders.size <= friend) builders.add(arrayOfNulls(REPLAY_BUCKETS))
        val existing = builders[friend][bucket]
        val builder = existing ?: StringBuilder(
            "{\"type\":\"Feature\",\"properties\":{\"friend\":$friend,\"t\":$bucket}," +
                "\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[",
        ).also { builders[friend][bucket] = it }
        if (existing != null) builder.append(',')
        builder.append('[')
        builder.appendCoordinate(roads.longitudes[source], roads.latitudes[source])
        for (point in roads.geometryOffsets[edge] until roads.geometryOffsets[edge + 1]) {
            builder.append(',')
            builder.appendCoordinate(roads.geometryLongitudes[point], roads.geometryLatitudes[point])
        }
        builder.append(',')
        val target = roads.targets[edge]
        builder.appendCoordinate(roads.longitudes[target], roads.latitudes[target])
        builder.append(']')
    }
    val collection = StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[")
    var first = true
    for (buckets in builders) {
        buckets.forEachIndexed { bucket, builder ->
            if (builder != null) {
                checkpoint()
                if (!first) collection.append(',')
                collection.append(builder).append("]}}")
                first = false
                buckets[bucket] = null
            }
        }
    }
    return collection.append("]}").toString()
}

internal fun buildWinningRoutes(display: ReplayDisplay, origins: List<Origin>, checkpoint: () -> Unit): String? {
    val winner = display.replay.result.venues.firstOrNull() ?: return null
    if (origins.isEmpty()) return null
    val roads = display.roads
    val events = display.replay.events
    val nodes = IntArray(origins.size) { winner.venue.node }
    val costs = winner.perFriendCosts.toLongArray()
    val paths = List(origins.size) { mutableListOf<Int>() }
    val modeCosts = origins.map { origin ->
        when (origin.mode) {
            TravelMode.CAR -> roads.carSeconds
            TravelMode.MOTORBIKE -> roads.motorbikeSeconds
            TravelMode.TRANSIT -> error("Replay requires a road travel mode")
        }
    }

    // Positive road costs put each predecessor's settled event earlier in the trace.
    var remaining = nodes.indices.count { nodes[it] != origins[it].node }
    var index = events.lastIndex
    while (remaining > 0 && index >= 0) {
        if (index == events.lastIndex || index % 1024 == 0) checkpoint()
        val friend = events.friendIndexAt(index)
        val edge = events.edgeIdAt(index)
        val time = events.timeSecondsAt(index--)
        if (nodes[friend] == origins[friend].node || roads.targets[edge] != nodes[friend]) continue
        val seconds = modeCosts[friend][edge]
        if (seconds == RoadGraph.BLOCKED || time + seconds != costs[friend]) continue
        paths[friend].add(edge)
        nodes[friend] = sourceNode(roads.offsets, edge)
        costs[friend] = time
        if (nodes[friend] == origins[friend].node) remaining--
    }
    check(remaining == 0) { "Winning route is missing from the replay trace" }
    if (paths.all { it.isEmpty() }) return null

    return buildString {
        append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        paths.forEachIndexed { friend, path ->
            if (path.isEmpty()) return@forEachIndexed
            checkpoint()
            if (!first) append(',')
            first = false
            append("{\"type\":\"Feature\",\"properties\":{\"friend\":$friend},")
            append("\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
            val start = origins[friend].node
            appendCoordinate(roads.longitudes[start], roads.latitudes[start])
            for (edge in path.asReversed()) {
                for (point in roads.geometryOffsets[edge] until roads.geometryOffsets[edge + 1]) {
                    append(',').appendCoordinate(roads.geometryLongitudes[point], roads.geometryLatitudes[point])
                }
                val target = roads.targets[edge]
                append(',').appendCoordinate(roads.longitudes[target], roads.latitudes[target])
            }
            append("]}}")
        }
        append("]}")
    }
}

private fun StringBuilder.appendCoordinate(longitude: Int, latitude: Int) {
    append('[').append(longitude / 1e6).append(',').append(latitude / 1e6).append(']')
}

private fun drawnReverse(roads: RoadGraph, drawn: BitSet, edge: Int, source: Int): Boolean {
    val target = roads.targets[edge]
    val first = roads.geometryOffsets[edge]
    val count = roads.geometryOffsets[edge + 1] - first
    for (reverse in roads.offsets[target] until roads.offsets[target + 1]) {
        if (roads.targets[reverse] != source || !drawn[reverse]) continue
        val reverseFirst = roads.geometryOffsets[reverse]
        if (roads.geometryOffsets[reverse + 1] - reverseFirst != count) continue
        val mirrored = (0 until count).all { point ->
            val other = reverseFirst + count - 1 - point
            roads.geometryLatitudes[first + point] == roads.geometryLatitudes[other] &&
                roads.geometryLongitudes[first + point] == roads.geometryLongitudes[other]
        }
        if (mirrored) return true
    }
    return false
}

private fun sourceNode(offsets: IntArray, edge: Int): Int {
    var low = 0
    var high = offsets.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (offsets[middle] <= edge) low = middle + 1 else high = middle
    }
    return low - 1
}
