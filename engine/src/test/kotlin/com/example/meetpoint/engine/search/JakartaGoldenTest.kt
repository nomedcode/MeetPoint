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

class JakartaGoldenTest {
    @Test
    fun findsAVenueNearPlazaSemanggiWithinTheReelDistanceTarget() {
        val assets = Path.of("..", "app", "src", "main", "assets", "cities", "jabodetabek")
        val city = CityFiles.read(City.JABODETABEK) { Files.newInputStream(assets.resolve(it)) }
        fun origin(landmark: Landmark): Origin {
            val place = assertNotNull(
                city.places.singleOrNull { it.name == landmark.name && it.point == landmark.point },
                "Missing pinned OSM feature ${landmark.osm}",
            )
            assertEquals(landmark.roadNode, place.node, landmark.osm)
            assertTrue(
                city.roads.edgesFrom(place.node).any { city.roads.carSeconds[it] != RoadGraph.BLOCKED },
                "Pinned origin ${landmark.osm} has no car departure",
            )
            return Origin(place.node, TravelMode.CAR)
        }
        val sharedOrigins = listOf(
            Landmark("Taman Fatahillah", "way/368542626", PointE6(-6_134_681, 106_813_234), 786_967),
            Landmark("Museum MACAN", "way/510896714", PointE6(-6_191_158, 106_767_668), 543_091),
            Landmark("Lebak Bulus", "node/4275411666", PointE6(-6_289_383, 106_774_015), 551_647),
        ).map(::origin)
        val halimParking = origin(Landmark(
            "Parkir Utama Bandar Udara Halim Perdanakusuma",
            "way/28163632",
            PointE6(-6_264_536, 106_885_508),
            324_827,
        ))
        val halimCurb = origin(Landmark(
            "Terminal Keberangkatan Bandara Halim Perdanakusuma",
            "node/10965050356",
            PointE6(-6_265_133, 106_885_904),
            324_823,
        ))
        // Asset venue ID is the OSM way ID multiplied by four, plus one for a way.
        val plaza = city.venues.single { it.id == 119_742_886L * 4 + 1 }
        assertEquals("Plaza Semanggi", plaza.name)
        assertEquals(PointE6(-6_219_811, 106_814_487), plaza.point)

        val result = FairSearch.rank(city, sharedOrigins + halimParking, Metric.DISTANCE)
        val winner = assertNotNull(result.venues.firstOrNull())
        val fromPlaza = plaza.point.metresTo(winner.venue.point)
        val evidence = "${winner.venue.name} (asset venue ${winner.venue.id}, road node ${winner.venue.node}), " +
            "${winner.venue.point}, ${fromPlaza.toInt()} m from Plaza Semanggi, " +
            "trips ${winner.perFriendCosts} m, longest ${winner.longestTrip} m, ${result.checkedEdges} edge evaluations"
        println(evidence)
        assertTrue(fromPlaza <= 2_000, evidence)
        assertTrue(winner.longestTrip in 8_000L..12_000L, evidence)
        assertEquals(6_953_845_885L * 4, winner.venue.id, evidence)
        assertEquals(11_915L, winner.longestTrip, evidence)

        // The car park and the departure curb join the same one-way loop at different points.
        val curbRanked = FairSearch.rank(city, sharedOrigins + halimCurb, Metric.DISTANCE).venues
        val curb = curbRanked.first()
        println(
            "Halim departure curb sensitivity: ${curb.venue.name} (asset venue ${curb.venue.id}), " +
                "${curb.perFriendCosts} m, longest trip ${curb.longestTrip} m",
        )
        assertEquals(6_883_918_985L * 4, curb.venue.id)
        assertEquals(12_039L, curb.longestTrip)
        val parkingWinnerFromCurb = curbRanked.single { it.venue.id == winner.venue.id }
        assertEquals(12_063L, parkingWinnerFromCurb.perFriendCosts.last())
    }

    private data class Landmark(val name: String, val osm: String, val point: PointE6, val roadNode: Int)
}
