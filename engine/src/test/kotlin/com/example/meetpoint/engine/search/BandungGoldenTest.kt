package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityFiles
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BandungGoldenTest {
    @Test
    fun findsAFairVenueForFourLandmarks() {
        val assets = Path.of("..", "app", "src", "main", "assets", "cities", "bandung")
        val city = CityFiles.read(City.BANDUNG) { Files.newInputStream(assets.resolve(it)) }
        val landmarks = listOf(
            Landmark("ITB Ganesha A", PointE6(-6_893_348, 107_609_567), 1_592),
            Landmark("Pintu Utara Stasiun Bandung", PointE6(-6_912_681, 107_602_582), 186_076),
            Landmark("Trans Studio Mall", PointE6(-6_925_637, 107_636_612), 169_258),
            Landmark("Mall Festival Citylink", PointE6(-6_929_626, 107_586_398), 25_159),
        )
        val origins = landmarks.map { landmark ->
            val place = assertNotNull(
                city.places.singleOrNull { it.name == landmark.name && it.point == landmark.point },
                "Missing pinned place ${landmark.name} at ${landmark.point}",
            )
            assertEquals(landmark.roadNode, place.node, landmark.name)
            assertTrue(city.roads.edgesFrom(place.node).any { city.roads.carSeconds[it] != RoadGraph.BLOCKED })
            Origin(place.node, TravelMode.CAR)
        }

        val result = FairSearch.rank(city, origins, Metric.DISTANCE)
        val winner = assertNotNull(result.venues.firstOrNull())
        println(
            "${winner.venue.name} (asset venue ${winner.venue.id}, road node ${winner.venue.node}), " +
                "${winner.venue.point}, trips ${winner.perFriendCosts} m, longest ${winner.longestTrip} m, " +
                "${result.checkedEdges} edge evaluations",
        )
        assertEquals(11_991_070_320L * 4, winner.venue.id)
        assertEquals(4_148L, winner.longestTrip)
    }

    private data class Landmark(val name: String, val point: PointE6, val roadNode: Int)
}
