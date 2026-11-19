package com.example.meetpoint.engine.data

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class City(
    val id: String,
    internal val fileId: Int,
    val south: Int,
    val west: Int,
    val north: Int,
    val east: Int,
) {
    JABODETABEK("jabodetabek", 1, -6_820_000, 106_400_000, -5_900_000, 107_250_000),
    BANDUNG("bandung", 2, -7_150_000, 107_350_000, -6_720_000, 107_950_000);

    fun contains(point: PointE6): Boolean = contains(point.latitude, point.longitude)

    fun contains(latitude: Int, longitude: Int): Boolean =
        latitude in south..north && longitude in west..east

    companion object {
        fun fromId(id: String): City? = entries.firstOrNull { it.id == id }
    }
}

data class PointE6(val latitude: Int, val longitude: Int) {
    fun metresTo(other: PointE6): Double {
        val latitudeDelta = (other.latitude.toDouble() - latitude) * RADIANS_PER_E6
        val longitudeDelta = (other.longitude.toDouble() - longitude) * RADIANS_PER_E6
        val a = sin(latitudeDelta / 2).let { it * it } +
            cos(latitude * RADIANS_PER_E6) * cos(other.latitude * RADIANS_PER_E6) *
            sin(longitudeDelta / 2).let { it * it }
        return 12_742_000 * atan2(sqrt(a), sqrt((1 - a).coerceAtLeast(0.0)))
    }

    private companion object {
        const val RADIANS_PER_E6 = kotlin.math.PI / 180_000_000
    }
}

enum class VenueCategory { MALL, CAFE, RESTAURANT, FAST_FOOD, FOOD_COURT, BAR, PUB }

data class Venue(val id: Long, val name: String, val category: VenueCategory, val point: PointE6, val node: Int)

data class Place(val name: String, val point: PointE6, val node: Int)

data class CityData(val city: City, val roads: RoadGraph, val venues: List<Venue>, val places: List<Place>)
