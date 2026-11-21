package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.RoadGraph

object Routes {
    /**
     * Each friend's fastest directed road path to [target], as edge IDs from the origin, or null when the target is
     * unreachable. Friends are searched one at a time and share one label array and one predecessor array.
     */
    fun fastest(city: CityData, friends: List<Origin>, target: Int, checkpoint: () -> Unit = {}): List<IntArray?> {
        val roads = city.roads
        require(target in 0 until roads.nodeCount) { "Target node is outside the road graph" }
        val weights = friends.map { origin ->
            require(origin.node in 0 until roads.nodeCount) { "Origin node is outside the road graph" }
            when (origin.mode) {
                TravelMode.CAR -> roads.carSeconds
                TravelMode.MOTORBIKE -> roads.motorbikeSeconds
                TravelMode.TRANSIT -> throw IllegalArgumentException("Transit search requires a transit graph")
            }
        }
        if (friends.isEmpty()) return emptyList()
        val labels = LongArray(roads.nodeCount)
        val previous = IntArray(roads.nodeCount)
        val frontier = SearchReplay.NodeHeap()
        return friends.mapIndexed { friend, origin ->
            labels.fill(Long.MAX_VALUE)
            frontier.clear()
            labels[origin.node] = 0
            frontier.add(0, origin.node)
            while (frontier.isNotEmpty()) {
                val cost = frontier.firstCost()
                val node = frontier.removeFirst()
                checkpoint()
                if (cost != labels[node]) continue
                if (node == target) break
                for (edge in roads.edgesFrom(node)) {
                    val seconds = weights[friend][edge]
                    if (seconds == RoadGraph.BLOCKED) continue
                    val next = roads.targets[edge]
                    if (cost + seconds < labels[next]) {
                        labels[next] = cost + seconds
                        previous[next] = edge
                        frontier.add(cost + seconds, next)
                    }
                }
            }
            if (labels[target] == Long.MAX_VALUE) return@mapIndexed null
            val path = ArrayList<Int>()
            var node = target
            while (node != origin.node) {
                val edge = previous[node]
                path.add(edge)
                node = sourceOf(roads.offsets, edge)
            }
            path.reverse()
            path.toIntArray()
        }
    }

    private fun sourceOf(offsets: IntArray, edge: Int): Int {
        var low = 0
        var high = offsets.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (offsets[middle] <= edge) low = middle + 1 else high = middle
        }
        return low - 1
    }
}
