package com.example.meetpoint

import androidx.compose.ui.graphics.Color
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.Replay
import com.example.meetpoint.engine.search.TravelMode
import java.util.BitSet

internal data class ReplayDisplay(val replay: Replay, val roads: RoadGraph)

/** Each friend's fastest road path to the winner as edge IDs from [origins], or null when it is unreachable. */
internal data class RouteDisplay(val paths: List<IntArray?>, val origins: List<Origin>, val roads: RoadGraph)

internal sealed interface ReplayState {
    data object Off : ReplayState
    data object Loading : ReplayState
    data object Failed : ReplayState

    /**
     * The map is animating [spread], the explored roads, or only the winner routes when it is null. Compared by
     * identity so a late callback for an earlier playback is ignored.
     */
    class Playing(val spread: ReplayDisplay?) : ReplayState
}

internal const val REPLAY_BUCKETS = 30

/**
 * Searches that check more roads than this animate only the winner routes. Measured four-friend searches checked
 * 56,167 roads in Bandung and 434,954 in Jabodetabek; six Jabodetabek friends checked 834,666.
 */
internal const val SPREAD_ROAD_LIMIT = 200_000L

// The first four are the DESIGN.md route colors; none match the winner's blues (#003DCC, #1052FF, #B8C4FF).
internal val replayColors = listOf(
    Color(0xFF9C6B00), Color(0xFFD9531E), Color(0xFF7B3FE4),
    Color(0xFF0E8A5D), Color(0xFFC12E67), Color(0xFF007D99),
)

/**
 * One GeoJSON FeatureCollection for every friend, or null when nothing was checked. Each feature holds one
 * friend's roads for one of [REPLAY_BUCKETS] time buckets, with `friend` and `t` properties. A road is drawn
 * once, in the color of the friend who checked it first.
 */
internal fun buildReplayBuckets(display: ReplayDisplay, checkpoint: () -> Unit): String? {
    val events = display.replay.events
    if (events.isEmpty()) return null
    return buildBuckets(
        display.roads, events.size, events.timeSecondsAt(events.lastIndex), checkpoint,
        events::friendIndexAt, events::edgeIdAt, events::timeSecondsAt,
    )
}

/**
 * The winner routes in the [buildReplayBuckets] format, bucketed by when each friend starts each road, or null
 * when no friend has a road to drive. A road shared by several routes keeps the friend who starts it first.
 */
internal fun buildRouteBuckets(routes: RouteDisplay, checkpoint: () -> Unit): String? {
    val roads = routes.roads
    val steps = routes.paths.flatMapIndexed { friend, path ->
        checkpoint()
        val seconds = when (routes.origins[friend].mode) {
            TravelMode.CAR -> roads.carSeconds
            TravelMode.MOTORBIKE -> roads.motorbikeSeconds
            TravelMode.TRANSIT -> error("Routes require a road travel mode")
        }
        var time = 0L
        path?.map { edge -> RouteStep(time, friend, edge).also { time += seconds[edge] } }.orEmpty()
    }.sortedWith(compareBy(RouteStep::time, RouteStep::friend))
    if (steps.isEmpty()) return null
    return buildBuckets(
        roads, steps.size, steps.last().time, checkpoint,
        { steps[it].friend }, { steps[it].edge }, { steps[it].time },
    )
}

private data class RouteStep(val time: Long, val friend: Int, val edge: Int)

/** Groups [count] time-ordered road steps into per-friend, per-bucket MultiLineString features. */
private inline fun buildBuckets(
    roads: RoadGraph,
    count: Int,
    lastTime: Long,
    checkpoint: () -> Unit,
    friendAt: (Int) -> Int,
    edgeAt: (Int) -> Int,
    timeAt: (Int) -> Long,
): String {
    val builders = mutableListOf<Array<StringBuilder?>>()
    val drawn = BitSet(roads.edgeCount)
    for (index in 0 until count) {
        if (index % 1024 == 0) checkpoint()
        val friend = friendAt(index)
        val edge = edgeAt(index)
        val source = sourceNode(roads.offsets, edge)
        // A two-way road is two directed edges with the same points; draw it once, at its first check.
        if (drawn[edge] || drawnReverse(roads, drawn, edge, source)) continue
        drawn.set(edge)
        val bucket = if (lastTime == 0L) 0 else
            (timeAt(index).toDouble() / lastTime * (REPLAY_BUCKETS - 1)).toInt()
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
