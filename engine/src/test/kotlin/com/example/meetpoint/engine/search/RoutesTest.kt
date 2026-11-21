package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RoutesTest {
    // Edges: 0 = 0→1, 1 = 0→2, 2 = 0→3, 3 = 1→3, 4 = 2→3. Node 4 has no roads.
    private val graph = RoadGraph(
        IntArray(5) { -6_900_000 - it * 1_000 }, IntArray(5) { 107_600_000 + it * 1_000 },
        intArrayOf(0, 3, 4, 5, 5, 5), intArrayOf(1, 2, 3, 3, 3), IntArray(5) { 100 },
        intArrayOf(1, 8, 7, 1, 1), intArrayOf(RoadGraph.BLOCKED, 1, 6, RoadGraph.BLOCKED, 1), IntArray(5) { 1 },
        IntArray(6), intArrayOf(), intArrayOf(),
    )
    private val city = CityData(
        City.BANDUNG, graph,
        listOf(Venue(1, "Cafe", VenueCategory.CAFE, PointE6(-6_903_000, 107_603_000), 3)), emptyList(),
    )

    @Test
    fun followsTheFastestDirectedRoadsForEachMode() {
        val friends = listOf(Origin(0, TravelMode.CAR), Origin(0, TravelMode.MOTORBIKE), Origin(3, TravelMode.CAR))
        val paths = Routes.fastest(city, friends, 3)
        assertEquals(listOf(listOf(0, 3), listOf(1, 4), emptyList()), paths.map { it?.toList() })
        val ranked = FairSearch.rank(city, friends).venues.single()
        val seconds = listOf(graph.carSeconds, graph.motorbikeSeconds, graph.carSeconds)
        assertEquals(ranked.perFriendCosts, paths.mapIndexed { friend, path -> path!!.sumOf { seconds[friend][it].toLong() } })
    }

    @Test
    fun returnsNullWhenTheTargetIsUnreachable() {
        assertNull(Routes.fastest(city, listOf(Origin(3, TravelMode.CAR)), 0).single())
        assertNull(Routes.fastest(city, listOf(Origin(0, TravelMode.CAR)), 4).single())
    }

    @Test
    fun rejectsInvalidRequestsAndObservesCancellation() {
        assertFailsWith<IllegalArgumentException> { Routes.fastest(city, listOf(Origin(0, TravelMode.CAR)), 5) }
        assertFailsWith<IllegalArgumentException> { Routes.fastest(city, listOf(Origin(-1, TravelMode.CAR)), 3) }
        assertFailsWith<IllegalArgumentException> { Routes.fastest(city, listOf(Origin(0, TravelMode.TRANSIT)), 3) }
        assertEquals(emptyList(), Routes.fastest(city, emptyList(), 3))
        assertFailsWith<InterruptedException> {
            Routes.fastest(city, listOf(Origin(0, TravelMode.CAR)), 3) { throw InterruptedException() }
        }
    }
}
