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
    fun ordersDuplicateNamesByCoordinatesAndNode() {
        val farther = exact.copy(point = exact.point.copy(latitude = exact.point.latitude + 10))
        val otherNode = exact.copy(node = 5)
        assertEquals(
            listOf(exact, otherNode, farther),
            PlaceSearch(listOf(farther, otherNode, exact)).find("Bandung"),
        )
    }
}
