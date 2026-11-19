package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FairSearchTest {
    @Test
    fun finishesTiedCutoffBeforeSelectingFive() {
        val venues = (1..6).map { venue(it, it + 1) }
        val early = (2..5).flatMap { node -> listOf(Road(0, node, node), Road(1, node, node)) }
        val cutoff = listOf(Road(0, 6, 10), Road(1, 6, 8), Road(0, 7, 1), Road(1, 7, 10))
        val result = FairSearch.rank(city(8, early + cutoff, venues), listOf(car(0), car(1)))
        assertEquals(listOf(1L, 2L, 3L, 4L, 6L), result.venues.map { it.venue.id })
        assertEquals(listOf(1L, 10L), result.venues.last().perFriendCosts)
        assertEquals(11L, result.venues.last().totalTrip)
        assertEquals(10L, result.venues.last().longestTrip)
    }

    @Test
    fun breaksExactTiesByStableVenueId() {
        val venues = (1..6).map { venue(it, 7 - it) }
        val roads = (1..6).map { Road(0, it, 5) }
        val expected = listOf(1L, 2L, 3L, 4L, 5L)
        for (order in listOf(venues, venues.reversed())) {
            val result = FairSearch.rank(city(7, roads, order), listOf(car(0)))
            assertEquals(expected, result.venues.map { it.venue.id })
        }
    }

    @Test
    fun continuesPastRejectedNearbyVenue() {
        val origin = PointE6(-6_230_000, 106_800_000)
        val justInside = origin.copy(latitude = origin.latitude + 2_690)
        val justOutside = origin.copy(latitude = origin.latitude + 2_710)
        assertTrue(origin.metresTo(justInside) < 300)
        assertTrue(origin.metresTo(justOutside) > 300)
        val venues = listOf(
            venue(1, 2, origin), venue(2, 2, justInside), venue(3, 2, justOutside),
            venue(4, 3), venue(5, 4), venue(6, 5),
        )
        val roads = (2..5).flatMap { node -> listOf(Road(0, node, node), Road(1, node, node)) }
        val result = FairSearch.rank(city(6, roads, venues), listOf(car(0), car(1)))
        assertEquals(listOf(1L, 3L, 4L, 5L, 6L), result.venues.map { it.venue.id })
    }

    @Test
    fun returnsEmptyForUnreachableVenues() {
        val roads = listOf(Road(0, 2, 1), Road(2, 1, 1), Road(1, 3, 1))
        val result = FairSearch.rank(city(4, roads, listOf(venue(1, 2))), listOf(car(0), car(1)))
        assertTrue(result.venues.isEmpty())
        assertEquals(4L, result.checkedEdges)
    }

    @Test
    fun keepsModeAndDirectionRestrictionsInBothMetrics() {
        val venues = listOf(venue(1, 2), venue(2, 3))
        val roads = listOf(
            Road(0, 2, 40, RoadGraph.BLOCKED, 400),
            Road(1, 2, RoadGraph.BLOCKED, 30, 300),
            Road(3, 0, 1),
            Road(1, 3, 1),
        )
        val world = city(4, roads, venues)
        val friends = listOf(car(0), Origin(1, TravelMode.MOTORBIKE))
        val time = FairSearch.rank(world, friends)
        val distance = FairSearch.rank(world, friends, Metric.DISTANCE)
        assertEquals(1L, time.venues.single().venue.id)
        assertEquals(listOf(40L, 30L), time.venues.single().perFriendCosts)
        assertEquals(1L, distance.venues.single().venue.id)
        assertEquals(listOf(400L, 300L), distance.venues.single().perFriendCosts)
    }

    @Test
    fun checksPermittedEdgesOnlyThroughWinningBucket() {
        val venues = (1..5).map { venue(it, it) }
        val roads = (1..5).map { Road(0, it, 2) } + listOf(
            Road(0, 6, 10), Road(0, 7, RoadGraph.BLOCKED, 1),
            Road(5, 6, 1), Road(6, 7, 1),
        )
        val result = FairSearch.rank(city(8, roads, venues), listOf(car(0)))
        assertEquals(5, result.venues.size)
        assertEquals(7L, result.checkedEdges)
    }

    @Test
    fun ignoresStaleQueueEntriesAndPreservesPerFriendOrder() {
        val roads = listOf(Road(0, 1, 10), Road(0, 2, 1), Road(2, 1, 1), Road(1, 3, 1))
        val result = FairSearch.rank(city(4, roads, listOf(venue(1, 0), venue(2, 3))), listOf(car(0), car(0)))
        assertEquals(listOf(0L, 0L), result.venues.first().perFriendCosts)
        assertEquals(listOf(3L, 3L), result.venues.last().perFriendCosts)
        assertEquals(8L, result.checkedEdges)
    }

    @Test
    fun sumsCostsLargerThanIntAndValidatesOrigins() {
        val roads = listOf(Road(0, 1, Int.MAX_VALUE), Road(1, 2, Int.MAX_VALUE))
        val world = city(3, roads, listOf(venue(1, 2)))
        val result = FairSearch.rank(world, listOf(car(0), car(0)))
        assertEquals(4_294_967_294L, result.venues.single().longestTrip)
        assertEquals(8_589_934_588L, result.venues.single().totalTrip)
        assertTrue(FairSearch.rank(world, emptyList()).venues.isEmpty())
        assertFailsWith<IllegalArgumentException> { FairSearch.rank(world, listOf(car(3))) }
        assertFailsWith<IllegalArgumentException> {
            FairSearch.rank(world, listOf(Origin(0, TravelMode.TRANSIT)))
        }
    }

    @Test
    fun matchesAllPairsOracleOnSeededDirectedGraphs() {
        val random = Random(51)
        repeat(100) { iteration ->
            val size = random.nextInt(3, 10)
            val roads = buildList {
                for (from in 0 until size) {
                    for (to in 0 until size) {
                        if (from == to || random.nextInt(3) == 0) continue
                        val car = if (random.nextBoolean()) random.nextInt(1, 16) else RoadGraph.BLOCKED
                        val bike = if (random.nextBoolean()) random.nextInt(1, 16) else RoadGraph.BLOCKED
                        if (car != RoadGraph.BLOCKED || bike != RoadGraph.BLOCKED) {
                            add(Road(from, to, car, bike, random.nextInt(1, 32)))
                        }
                    }
                }
            }
            val venues = (1..12).map { id ->
                val point = PointE6(-6_200_000 + random.nextInt(15) * 1_550, 106_800_000)
                venue(id, random.nextInt(size), point)
            }.shuffled(random)
            val friends = (1..random.nextInt(1, 5)).map {
                Origin(random.nextInt(size), if (random.nextBoolean()) TravelMode.CAR else TravelMode.MOTORBIKE)
            }
            for (metric in Metric.entries) {
                val expected = oracle(size, roads, venues, friends, metric)
                val actual = FairSearch.rank(city(size, roads, venues), friends, metric)
                assertEquals(expected, actual.venues.map { it.venue.id to it.perFriendCosts }, "fixture $iteration, $metric")
            }
        }
    }

    private fun oracle(
        size: Int,
        roads: List<Road>,
        venues: List<Venue>,
        friends: List<Origin>,
        metric: Metric,
    ): List<Pair<Long, List<Long>>> {
        val infinity = Long.MAX_VALUE / 4
        val costs = friends.map { friend ->
            val matrix = Array(size) { from -> LongArray(size) { to -> if (from == to) 0 else infinity } }
            for (road in roads) {
                val seconds = if (friend.mode == TravelMode.CAR) road.car else road.bike
                if (seconds == RoadGraph.BLOCKED) continue
                val weight = if (metric == Metric.DISTANCE) road.metres else seconds
                matrix[road.from][road.to] = minOf(matrix[road.from][road.to], weight.toLong())
            }
            for (via in 0 until size) {
                for (from in 0 until size) {
                    for (to in 0 until size) {
                        matrix[from][to] = minOf(matrix[from][to], matrix[from][via] + matrix[via][to])
                    }
                }
            }
            matrix[friend.node]
        }
        val ordered = venues.map { venue -> venue to costs.map { it[venue.node] } }
            .filter { (_, trips) -> infinity !in trips }
            .sortedWith(compareBy({ it.second.max() }, { it.second.sum() }, { it.first.id }))
        val accepted = mutableListOf<Pair<Venue, List<Long>>>()
        for (candidate in ordered) {
            if (accepted.all { candidate.first.point.metresTo(it.first.point) >= 300 }) accepted.add(candidate)
            if (accepted.size == 5) break
        }
        return accepted.map { it.first.id to it.second }
    }

    private fun city(size: Int, roads: List<Road>, venues: List<Venue>): CityData {
        val sorted = roads.sortedBy(Road::from)
        return CityData(
            City.JABODETABEK,
            RoadGraph(
                IntArray(size) { -6_200_000 }, IntArray(size) { 106_800_000 },
                IntArray(size + 1) { node -> sorted.count { it.from < node } },
                sorted.map(Road::to).toIntArray(), sorted.map(Road::metres).toIntArray(),
                sorted.map(Road::car).toIntArray(), sorted.map(Road::bike).toIntArray(),
                IntArray(sorted.size) { RoadGraph.BLOCKED },
                IntArray(sorted.size + 1), intArrayOf(), intArrayOf(),
            ),
            venues,
            emptyList(),
        )
    }

    private fun venue(
        id: Int,
        node: Int,
        point: PointE6 = PointE6(-6_210_000, 106_800_000 + id * 5_000),
    ): Venue = Venue(id.toLong(), "Venue $id", VenueCategory.CAFE, point, node)

    private fun car(node: Int): Origin = Origin(node, TravelMode.CAR)

    private data class Road(
        val from: Int,
        val to: Int,
        val car: Int,
        val bike: Int = car,
        val metres: Int = 100,
    )
}
