package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.VenueCategory

data class TraceEvent(val edgeId: Int, val friendIndex: Int, val timeSeconds: Long)

/** Stores each event in 10 bytes: the edge, an unsigned 16-bit friend index and an unsigned 32-bit time. */
class TraceEvents internal constructor() : AbstractList<TraceEvent>() {
    private val edges = ArrayList<IntArray>()
    private val friends = ArrayList<ShortArray>()
    private val times = ArrayList<IntArray>()
    override var size: Int = 0
        private set

    internal fun add(edge: Int, friend: Int, time: Long) {
        check(time in 0..MAX_TIME_SECONDS) { "Trace time $time s exceeds compact storage" }
        val offset = size % CHUNK_SIZE
        if (offset == 0) {
            edges.add(IntArray(CHUNK_SIZE))
            friends.add(ShortArray(CHUNK_SIZE))
            times.add(IntArray(CHUNK_SIZE))
        }
        val chunk = size / CHUNK_SIZE
        edges[chunk][offset] = edge
        friends[chunk][offset] = friend.toShort()
        times[chunk][offset] = time.toInt()
        size++
    }

    fun edgeIdAt(index: Int): Int {
        require(index in 0 until size)
        return edges[index / CHUNK_SIZE][index % CHUNK_SIZE]
    }

    fun friendIndexAt(index: Int): Int {
        require(index in 0 until size)
        return friends[index / CHUNK_SIZE][index % CHUNK_SIZE].toInt() and 0xFFFF
    }

    fun timeSecondsAt(index: Int): Long {
        require(index in 0 until size)
        return times[index / CHUNK_SIZE][index % CHUNK_SIZE].toLong() and 0xFFFF_FFFFL
    }

    override fun get(index: Int) = TraceEvent(edgeIdAt(index), friendIndexAt(index), timeSecondsAt(index))

    internal companion object {
        const val MAX_FRIENDS = 65_536
        private const val MAX_TIME_SECONDS = 0xFFFF_FFFFL
        private const val CHUNK_SIZE = 16_384
    }
}

data class Replay(val result: SearchResult, val events: TraceEvents, val separateCheckedEdges: Long)

object SearchReplay {
    fun record(
        city: CityData,
        friends: List<Origin>,
        categories: Set<VenueCategory>,
        checkpoint: () -> Unit = {},
    ): Replay {
        require(friends.size <= TraceEvents.MAX_FRIENDS) { "Replay supports at most ${TraceEvents.MAX_FRIENDS} friends" }
        val events = TraceEvents()
        // Count first so the lockstep search's per-friend labels are not yet allocated while these are live.
        val separate = countSeparate(city, friends, categories, checkpoint)
        val result = FairSearch.rankForReplay(city, friends, categories, events, checkpoint)
        return Replay(result, events, separate)
    }

    private fun countSeparate(
        city: CityData,
        friends: List<Origin>,
        categories: Set<VenueCategory>,
        checkpoint: () -> Unit,
    ): Long {
        val roads = city.roads
        val targets = BooleanArray(roads.nodeCount)
        var targetCount = 0
        for (venue in city.venues) {
            if (venue.category in categories && !targets[venue.node]) {
                targets[venue.node] = true
                targetCount++
            }
        }
        if (targetCount == 0 || friends.isEmpty()) return 0

        val labels = LongArray(roads.nodeCount)
        val frontier = NodeHeap()
        var checked = 0L
        for (friend in friends) {
            labels.fill(Long.MAX_VALUE)
            frontier.clear()
            labels[friend.node] = 0
            frontier.add(0, friend.node)
            val weights = when (friend.mode) {
                TravelMode.CAR -> roads.carSeconds
                TravelMode.MOTORBIKE -> roads.motorbikeSeconds
                TravelMode.TRANSIT -> throw IllegalArgumentException("Transit search requires a transit graph")
            }
            var remaining = targetCount
            while (frontier.isNotEmpty() && remaining > 0) {
                val cost = frontier.firstCost()
                val node = frontier.removeFirst()
                checkpoint()
                if (cost != labels[node]) continue
                if (targets[node] && --remaining == 0) break
                for (edge in roads.edgesFrom(node)) {
                    if (weights[edge] == RoadGraph.BLOCKED) continue
                    checked++
                    if (checked % 1024L == 0L) checkpoint()
                    val target = roads.targets[edge]
                    val next = cost + weights[edge]
                    if (next < labels[target]) {
                        labels[target] = next
                        frontier.add(next, target)
                    }
                }
            }
        }
        return checked
    }

    internal class NodeHeap {
        private var costs = LongArray(1_024)
        private var nodes = IntArray(1_024)
        private var size = 0

        fun clear() { size = 0 }
        fun isNotEmpty() = size != 0
        fun firstCost() = costs[0]

        fun add(cost: Long, node: Int) {
            if (size == nodes.size) {
                costs = costs.copyOf(size * 2)
                nodes = nodes.copyOf(size * 2)
            }
            var index = size++
            while (index > 0) {
                val parent = (index - 1) / 2
                if (!before(cost, node, costs[parent], nodes[parent])) break
                costs[index] = costs[parent]
                nodes[index] = nodes[parent]
                index = parent
            }
            costs[index] = cost
            nodes[index] = node
        }

        fun removeFirst(): Int {
            val result = nodes[0]
            size--
            if (size == 0) return result
            val cost = costs[size]
            val node = nodes[size]
            var index = 0
            while (index * 2 + 1 < size) {
                val left = index * 2 + 1
                val right = left + 1
                val child = if (right < size && before(costs[right], nodes[right], costs[left], nodes[left])) right else left
                if (!before(costs[child], nodes[child], cost, node)) break
                costs[index] = costs[child]
                nodes[index] = nodes[child]
                index = child
            }
            costs[index] = cost
            nodes[index] = node
            return result
        }

        private fun before(firstCost: Long, firstNode: Int, secondCost: Long, secondNode: Int) =
            firstCost < secondCost || firstCost == secondCost && firstNode < secondNode
    }
}
