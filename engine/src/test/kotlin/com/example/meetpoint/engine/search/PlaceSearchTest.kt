package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.Place
import com.example.meetpoint.engine.data.PointE6
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaceSearchTest {
    private val exact = Place("Bandung", PointE6(-6_917_000, 107_600_000), 1)
    private val firstPrefix = exact.copy(name = "Bandung Indah Plaza", node = 2)
    private val secondPrefix = exact.copy(name = "Bandung Station", node = 3)
    private val contains = exact.copy(name = "Alun-Alun Bandung", node = 4)
    private val search = PlaceSearch(listOf(secondPrefix, contains, firstPrefix, exact))

    @Test
    fun findsLocalNamesWithoutGeocoder() {
        assertEquals(listOf(exact, firstPrefix, secondPrefix, contains), search.find("  bANDung  "))
        assertEquals(listOf(secondPrefix), search.find("station"))
    }

    @Test
    fun blankAndUnmatchedQueriesReturnNothing() {
        assertTrue(search.find(" ").isEmpty())
        assertTrue(search.find("Halim").isEmpty())
    }

    @Test
    fun collapsesSameNameWithin300MetresAndKeepsFartherOnes() {
        // 1,000 E6 units of latitude are about 111 m.
        val samePoint = exact.copy(node = 7)
        val nearby = exact.copy(point = exact.point.copy(latitude = exact.point.latitude + 2_000), node = 5)
        val farther = exact.copy(point = exact.point.copy(latitude = exact.point.latitude + 4_000), node = 6)
        assertEquals(
            listOf(exact, farther),
            PlaceSearch(listOf(farther, nearby, samePoint, exact)).find("bandung"),
        )
    }

    @Test
    fun collapsesCaseVariantsAndLongitudeOnlyNeighbours() {
        val upper = exact.copy(name = "BANDUNG", node = 8)
        // 2,000 E6 units of longitude are about 220 m here, 4,000 about 440 m.
        val eastNear = exact.copy(point = exact.point.copy(longitude = exact.point.longitude + 2_000), node = 9)
        val eastFar = exact.copy(point = exact.point.copy(longitude = exact.point.longitude + 4_000), node = 10)
        assertEquals(
            listOf(exact, eastFar),
            PlaceSearch(listOf(eastFar, eastNear, upper, exact)).find("bandung"),
        )
    }
}
