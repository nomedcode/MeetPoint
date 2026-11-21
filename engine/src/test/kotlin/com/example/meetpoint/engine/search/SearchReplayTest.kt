package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import java.util.PriorityQueue
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SearchReplayTest {
    @Test
    fun countsPermittedRoadEvaluations() {
        val city = city(
            3,
            listOf(Road(0, 1, 1), Road(1, 2, 1)),
            listOf(venue(1, 1)),
        )
        val friends = listOf(Origin(0, TravelMode.CAR))
        val replay = SearchReplay.record(city, friends, setOf(VenueCategory.CAFE))
        assertEquals(FairSearch.rank(city, friends, categories = setOf(VenueCategory.CAFE)), replay.result)
        assertEquals(2L, replay.result.checkedEdges)
        assertEquals(1L, replay.separateCheckedEdges)
        assertEquals(listOf(TraceEvent(0, 0, 0), TraceEvent(1, 0, 1)), replay.events)
        assertEquals(0L, SearchReplay.record(city, friends, setOf(VenueCategory.MALL)).separateCheckedEdges)
    }

    @Test
    fun replaysIdenticalOrderAndWinner() {
        val city = city(
            5,
            listOf(Road(0, 1, 10), Road(0, 2, 1), Road(2, 1, 1), Road(1, 3, 1), Road(3, 4, 1)),
            listOf(venue(1, 1), venue(2, 3, VenueCategory.MALL), venue(3, 3), venue(4, 4, VenueCategory.MALL)),
        )
        val friends = listOf(Origin(0, TravelMode.CAR), Origin(0, TravelMode.MOTORBIKE))
        val cafes = setOf(VenueCategory.CAFE)
        val first = SearchReplay.record(city, friends, cafes)
        val again = SearchReplay.record(city, friends, cafes)
        assertEquals(first.events, again.events)
        assertEquals(first.result, again.result)
        assertEquals(first.separateCheckedEdges, again.separateCheckedEdges)
        assertEquals(listOf(1L, 3L), first.result.venues.map { it.venue.id })
        val malls = SearchReplay.record(city, friends, setOf(VenueCategory.MALL))
        assertEquals(listOf(2L, 4L), malls.result.venues.map { it.venue.id })
        assertEquals(FairSearch.rank(city, friends, categories = setOf(VenueCategory.MALL)), malls.result)
        assertEquals(FairSearch.rank(city, friends, categories = cafes), first.result)
        assertEquals(first.result.checkedEdges, first.events.size.toLong())
        assertEquals(listOf(0, 0, 1, 1), first.events.take(4).map { it.friendIndex })
        assertTrue(first.events.zipWithNext().all { (a, b) -> a.timeSeconds <= b.timeSeconds })
    }

    @Test
    fun skipsBlockedEdgesAndExhaustsUnreachableTargets() {
        val city = city(
            4,
            listOf(Road(0, 1, RoadGraph.BLOCKED, 3), Road(1, 0, 1), Road(1, 2, 2)),
            listOf(venue(1, 2), venue(2, 3)),
        )
        val car = SearchReplay.record(city, listOf(Origin(0, TravelMode.CAR)), setOf(VenueCategory.CAFE))
        assertEquals(0L, car.result.checkedEdges)
        assertEquals(0L, car.separateCheckedEdges)
        val bike = SearchReplay.record(city, listOf(Origin(0, TravelMode.MOTORBIKE)), setOf(VenueCategory.CAFE))
        assertEquals(3L, bike.separateCheckedEdges)
        assertEquals(listOf(0, 1, 2), bike.events.map { it.edgeId })
    }

    @Test
    fun keepsLargeTimesAndObservesCancellationDuringBothSearches() {
        val city = city(
            4,
            listOf(Road(0, 1, Int.MAX_VALUE), Road(1, 2, Int.MAX_VALUE), Road(2, 3, 1)),
            listOf(venue(1, 3)),
        )
        val friends = listOf(Origin(0, TravelMode.CAR))
        val result = SearchReplay.record(city, friends, setOf(VenueCategory.CAFE))
        assertEquals(4_294_967_294L, result.events.last().timeSeconds)
        assertEquals(4_294_967_295L, result.result.venues.single().longestTrip)
        var calls = 0
        assertFailsWith<InterruptedException> {
            SearchReplay.record(city, friends, setOf(VenueCategory.CAFE)) {
                if (++calls == 1) throw InterruptedException()
            }
        }
        calls = 0
        assertFailsWith<InterruptedException> {
            SearchReplay.record(city, friends, setOf(VenueCategory.CAFE)) {
                if (++calls == 5) throw InterruptedException()
            }
        }
    }

    @Test
    fun rejectsTraceValuesBeyondCompactStorage() {
        val maxTime = city(
            5,
            listOf(Road(0, 1, Int.MAX_VALUE), Road(1, 2, Int.MAX_VALUE), Road(2, 3, 1), Road(3, 4, 1)),
            listOf(venue(1, 4)),
        )
        val friends = listOf(Origin(0, TravelMode.CAR))
        assertEquals(4_294_967_295L, SearchReplay.record(maxTime, friends, setOf(VenueCategory.CAFE)).events.last().timeSeconds)
        val tooLate = city(
            5,
            listOf(Road(0, 1, Int.MAX_VALUE), Road(1, 2, Int.MAX_VALUE), Road(2, 3, 2), Road(3, 4, 1)),
            listOf(venue(1, 4)),
        )
        assertFailsWith<IllegalStateException> { SearchReplay.record(tooLate, friends, setOf(VenueCategory.CAFE)) }
        val oneEdge = city(2, listOf(Road(0, 1, 1)), listOf(venue(1, 1)))
        val maxFriends = SearchReplay.record(oneEdge, List(65_536) { Origin(0, TravelMode.CAR) }, setOf(VenueCategory.CAFE))
        assertEquals(TraceEvent(0, 65_535, 0), maxFriends.events.last())
        assertFailsWith<IllegalArgumentException> {
            SearchReplay.record(oneEdge, List(65_537) { Origin(0, TravelMode.CAR) }, setOf(VenueCategory.CAFE))
        }
    }

    @Test
    fun preservesFriendIdsAcrossTraceChunks() {
        val city = city(2, listOf(Road(0, 1, 1)), listOf(venue(1, 1)))
        val friends = List(16_385) { Origin(0, TravelMode.CAR) }
        val replay = SearchReplay.record(city, friends, setOf(VenueCategory.CAFE))
        assertEquals(16_385, replay.events.size)
        assertEquals(TraceEvent(0, 16_384, 0), replay.events.last())
        assertEquals(replay.events.last(), TraceEvent(replay.events.edgeIdAt(16_384), replay.events.friendIndexAt(16_384), replay.events.timeSecondsAt(16_384)))
    }

    @Test
    fun cancellationIsCheckedWhileDrainingStaleEntries() {
        val city = city(
            4,
            listOf(Road(0, 1, 10), Road(0, 2, 1), Road(2, 1, 1)),
            listOf(venue(1, 3)),
        )
        val friends = listOf(Origin(0, TravelMode.CAR))
        for (stopAt in listOf(4, 8)) {
            var calls = 0
            assertFailsWith<InterruptedException> {
                SearchReplay.record(city, friends, setOf(VenueCategory.CAFE)) {
                    if (++calls == stopAt) throw InterruptedException()
                }
            }
            assertEquals(stopAt, calls)
        }
    }

    @Test
    fun comparisonCountsAllEarlierEqualCostNodes() {
        val roads = (1..1_025).map { Road(0, it, 1) } + (1..1_024).map { Road(it, 1_026, 1) }
        val city = city(1_027, roads, listOf(venue(1, 1_025)))
        val replay = SearchReplay.record(city, listOf(Origin(0, TravelMode.CAR)), setOf(VenueCategory.CAFE))
        assertEquals(2_049L, replay.separateCheckedEdges)
    }

    @Test
    fun comparisonMatchesPriorityQueueReferenceOnDirectedGraphs() {
        val random = Random(519)
        repeat(80) {
            val size = random.nextInt(3, 12)
            val roads = buildList {
                for (from in 0 until size) for (to in 0 until size) {
                    if (from != to && random.nextInt(3) == 0) {
                        add(Road(from, to, random.nextInt(1, 20), if (random.nextBoolean()) RoadGraph.BLOCKED else random.nextInt(1, 20)))
                    }
                }
            }
            val venues = (1..4).map { id -> venue(id, random.nextInt(size), if (id % 2 == 0) VenueCategory.MALL else VenueCategory.CAFE) }
            val city = city(size, roads, venues)
            val friends = listOf(Origin(0, TravelMode.CAR), Origin(size - 1, TravelMode.MOTORBIKE))
            for (categories in listOf(setOf(VenueCategory.CAFE), setOf(VenueCategory.MALL), emptySet())) {
                assertEquals(referenceCount(city, friends, categories), SearchReplay.record(city, friends, categories).separateCheckedEdges)
            }
        }
    }

    private fun referenceCount(city: CityData, friends: List<Origin>, categories: Set<VenueCategory>): Long {
        val graph = city.roads
        val targetNodes = city.venues.filter { it.category in categories }.map { it.node }.toSet()
        var checks = 0L
        for (friend in friends) {
            val remaining = targetNodes.toMutableSet()
            val distance = LongArray(graph.nodeCount) { Long.MAX_VALUE }
            val queue = PriorityQueue(compareBy<Pair<Long, Int>>({ it.first }, { it.second }))
            distance[friend.node] = 0
            queue.add(0L to friend.node)
            val costs = if (friend.mode == TravelMode.CAR) graph.carSeconds else graph.motorbikeSeconds
            while (queue.isNotEmpty() && remaining.isNotEmpty()) {
                val (time, node) = queue.remove()
                if (time != distance[node]) continue
                remaining.remove(node)
                if (remaining.isEmpty()) break
                for (edge in graph.edgesFrom(node)) {
                    if (costs[edge] == RoadGraph.BLOCKED) continue
                    checks++
                    val next = time + costs[edge]
                    if (next < distance[graph.targets[edge]]) {
                        distance[graph.targets[edge]] = next
                        queue.add(next to graph.targets[edge])
                    }
                }
            }
        }
        return checks
    }

    private fun city(size: Int, roads: List<Road>, venues: List<Venue>): CityData {
        val sorted = roads.sortedBy { it.from }
        return CityData(
            City.JABODETABEK,
            RoadGraph(
                IntArray(size) { -6_200_000 }, IntArray(size) { 106_800_000 },
                IntArray(size + 1) { node -> sorted.count { it.from < node } },
                sorted.map { it.to }.toIntArray(), IntArray(sorted.size) { 100 },
                sorted.map { it.car }.toIntArray(), sorted.map { it.bike }.toIntArray(),
                IntArray(sorted.size) { RoadGraph.BLOCKED }, IntArray(sorted.size + 1), intArrayOf(), intArrayOf(),
            ),
            venues,
            emptyList(),
        )
    }

    private fun venue(id: Int, node: Int, category: VenueCategory = VenueCategory.CAFE) =
        Venue(id.toLong(), "Venue $id", category, PointE6(-6_200_000, 106_800_000 + id * 100), node)

    private data class Road(val from: Int, val to: Int, val car: Int, val bike: Int = car)
}
