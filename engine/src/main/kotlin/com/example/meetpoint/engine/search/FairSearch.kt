package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import java.util.PriorityQueue

enum class TravelMode { MOTORBIKE, CAR, TRANSIT }

/** Return costs in seconds for time and metres for distance. Road access always follows the mode. */
enum class Metric { TIME, DISTANCE }

data class Origin(val node: Int, val mode: TravelMode)

data class RankedVenue(val venue: Venue, val perFriendCosts: List<Long>) {
    val longestTrip: Long = perFriendCosts.max()
    val totalTrip: Long = perFriendCosts.fold(0L, Math::addExact)
}

data class SearchResult(
    val venues: List<RankedVenue>,
    val checkedEdges: Long,
    val anyJointlyReachableVenue: Boolean,
)

internal fun isWithinVenueRadius(metres: Double): Boolean = metres < 1_000.0

object FairSearch {
    private const val VENUE_LIMIT = 5
    private val allCategories = VenueCategory.entries.toSet()
    private val venueOrder = compareBy<RankedVenue>(RankedVenue::totalTrip, { it.venue.id })
    private val frontierOrder = Comparator<Frontier> { first, second ->
        when {
            first.cost != second.cost -> first.cost.compareTo(second.cost)
            first.friend != second.friend -> first.friend.compareTo(second.friend)
            else -> first.node.compareTo(second.node)
        }
    }

    fun rank(
        city: CityData,
        friends: List<Origin>,
        metric: Metric = Metric.TIME,
        categories: Set<VenueCategory> = allCategories,
    ): SearchResult = search(city, friends, metric, categories, null, null)

    internal fun rankForReplay(
        city: CityData,
        friends: List<Origin>,
        categories: Set<VenueCategory>,
        trace: TraceEvents,
        checkpoint: () -> Unit,
    ): SearchResult = search(city, friends, Metric.TIME, categories, trace, checkpoint)

    private fun search(
        city: CityData,
        friends: List<Origin>,
        metric: Metric,
        categories: Set<VenueCategory>,
        trace: TraceEvents?,
        checkpoint: (() -> Unit)?,
    ): SearchResult {
        val roads = city.roads
        val permitted = friends.map { origin ->
            require(origin.node in 0 until roads.nodeCount) { "Origin node is outside the road graph" }
            when (origin.mode) {
                TravelMode.CAR -> roads.carSeconds
                TravelMode.MOTORBIKE -> roads.motorbikeSeconds
                TravelMode.TRANSIT -> throw IllegalArgumentException("Transit search requires a transit graph")
            }
        }
        if (friends.isEmpty() || city.venues.isEmpty()) return SearchResult(emptyList(), 0, false)

        val firstVenue = IntArray(roads.nodeCount) { -1 }
        val nextVenue = IntArray(city.venues.size)
        for ((index, venue) in city.venues.withIndex()) {
            nextVenue[index] = firstVenue[venue.node]
            firstVenue[venue.node] = index
        }
        val venueSettlements = IntArray(city.venues.size)
        val costs = Array(friends.size) { LongArray(roads.nodeCount) { Long.MAX_VALUE } }
        val frontier = PriorityQueue(frontierOrder)
        for ((friend, origin) in friends.withIndex()) {
            costs[friend][origin.node] = 0
            frontier.add(Frontier(0, friend, origin.node))
        }

        val accepted = ArrayList<RankedVenue>(VENUE_LIMIT)
        val completed = ArrayList<RankedVenue>()
        var checkedEdges = 0L
        var anyJointlyReachableVenue = false
        while (frontier.isNotEmpty() && accepted.size < VENUE_LIMIT) {
            val bucket = frontier.element().cost
            while (frontier.isNotEmpty() && frontier.element().cost == bucket) {
                val (cost, friend, node) = frontier.remove()
                val labels = costs[friend]
                checkpoint?.invoke()
                if (cost != labels[node]) continue

                val first = firstVenue[node]
                if (first != -1 && ++venueSettlements[first] == friends.size) {
                    anyJointlyReachableVenue = true
                    val tripCosts = costs.map { it[node] }
                    var index = first
                    while (index != -1) {
                        val venue = city.venues[index]
                        if (venue.category in categories) completed.add(RankedVenue(venue, tripCosts))
                        index = nextVenue[index]
                    }
                }

                val modes = permitted[friend]
                val weights = if (metric == Metric.TIME) modes else roads.metres
                for (edge in roads.offsets[node] until roads.offsets[node + 1]) {
                    if (modes[edge] == RoadGraph.BLOCKED) continue
                    checkedEdges++
                    trace?.add(edge, friend, cost)
                    if (checkedEdges % 1024L == 0L) checkpoint?.invoke()
                    val target = roads.targets[edge]
                    val candidate = cost + weights[edge]
                    if (candidate < labels[target]) {
                        labels[target] = candidate
                        frontier.add(Frontier(candidate, friend, target))
                    }
                }
            }

            // Every venue completed in this bucket has the same longest trip.
            completed.sortWith(venueOrder)
            for (candidate in completed) {
                val center = accepted.firstOrNull()?.venue?.point
                if (center == null || isWithinVenueRadius(center.metresTo(candidate.venue.point))) {
                    accepted.add(candidate)
                    if (accepted.size == VENUE_LIMIT) break
                }
            }
            completed.clear()
        }
        return SearchResult(accepted, checkedEdges, anyJointlyReachableVenue)
    }

    private data class Frontier(val cost: Long, val friend: Int, val node: Int)
}
