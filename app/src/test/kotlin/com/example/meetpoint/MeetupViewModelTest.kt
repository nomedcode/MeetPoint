package com.example.meetpoint

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.SearchResult
import com.example.meetpoint.engine.search.SearchReplay
import com.example.meetpoint.engine.search.TravelMode
import com.google.gson.JsonParser
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class MeetupViewModelTest {
    private val bandung = PointE6(-6_900_000, 107_600_000)
    private val jakarta = PointE6(-6_200_000, 106_800_000)
    private val station = StartPoint("Stasiun Bandung", bandung)

    @Test
    fun replayCancellationIgnoresLateResultsAndKeepsVenues() = scenario { model, source ->
        addTwo(model)
        source.rankResult = SearchResult(listOf(ranked(1)), 3, true)
        model.showResults()
        advanceUntilIdle()
        source.deferReplay = true
        model.setVisualize(true)
        runCurrent()
        assertIs<ReplayState.Loading>(model.results.replay)
        val old = source.pendingReplays.single()
        model.setVisualize(false)
        old.resume(replayDisplay())
        advanceUntilIdle()
        assertIs<ReplayState.Off>(model.results.replay)
        assertEquals(1L, model.results.venues.single().venue.id)
    }

    @Test
    fun categoryChangeAndBackCancelReplay() = scenario { model, source ->
        addTwo(model)
        source.rankResult = SearchResult(listOf(ranked(1)), 3, true)
        model.showResults()
        advanceUntilIdle()
        source.deferReplay = true
        model.setVisualize(true)
        runCurrent()
        val old = source.pendingReplays.single()
        model.setCategory(VenueCategory.CAFE)
        advanceUntilIdle()
        old.resume(replayDisplay())
        advanceUntilIdle()
        assertIs<ReplayState.Off>(model.results.replay)
        model.setVisualize(true)
        runCurrent()
        val second = source.pendingReplays.last()
        model.back()
        second.resume(replayDisplay())
        advanceUntilIdle()
        assertIs<MeetupState.Friends>(model.state.value)
    }

    @Test
    fun replayCompletionKeepsVenueSelectedWhileLoading() = scenario { model, source ->
        addTwo(model)
        source.rankResult = SearchResult(listOf(ranked(1), ranked(2)), 3, true)
        model.showResults()
        advanceUntilIdle()
        source.deferReplay = true
        model.setVisualize(true)
        runCurrent()
        model.selectVenue(2)
        source.pendingReplays.single().resume(replayDisplay())
        advanceUntilIdle()
        assertEquals(2L, model.results.selectedId)
        assertIs<ReplayState.Ready>(model.results.replay)
    }

    @Test
    fun replayOutOfMemoryShowsFailureAndKeepsResults() = scenario { model, source ->
        addTwo(model)
        source.rankResult = SearchResult(listOf(ranked(1)), 3, true)
        model.showResults()
        advanceUntilIdle()
        source.deferReplay = true
        model.setVisualize(true)
        runCurrent()
        source.pendingReplays.single().resumeWithException(OutOfMemoryError("trace"))
        advanceUntilIdle()
        assertIs<ReplayState.Failed>(model.results.replay)
        assertEquals(2, model.results.friends.size)
        assertEquals(1L, model.results.venues.single().venue.id)
    }

    @Test
    fun mapReplayFailureOnlyFailsTheShownReplay() = scenario { model, source ->
        addTwo(model)
        source.rankResult = SearchResult(listOf(ranked(1)), 3, true)
        model.showResults()
        advanceUntilIdle()
        val shown = replayDisplay()
        model.replayFailed(shown)
        assertIs<ReplayState.Off>(model.results.replay)
        source.replayResult = shown
        model.setVisualize(true)
        advanceUntilIdle()
        model.replayFailed(replayDisplay())
        assertIs<ReplayState.Ready>(model.results.replay)
        model.replayFailed(shown)
        assertIs<ReplayState.Failed>(model.results.replay)
        model.setVisualize(false)
        assertIs<ReplayState.Off>(model.results.replay)
    }

    @Test
    fun replayFinishReplacesTheTraceAndIgnoresLateCallbacks() = scenario { model, source ->
        addTwo(model)
        source.rankResult = SearchResult(listOf(ranked(1), ranked(2)), 3, true)
        model.showResults()
        advanceUntilIdle()
        val old = replayDisplay()
        val shown = replayDisplay()
        source.replayResult = shown
        model.setVisualize(true)
        advanceUntilIdle()
        model.selectVenue(2)

        model.replayFinished(old, "stale")
        assertEquals(ReplayState.Ready(shown), model.results.replay)
        model.replayFinished(shown, "winning routes")
        model.replayFailed(shown)
        model.replayFinished(shown, null)
        assertEquals(ReplayState.Finished("winning routes"), model.results.replay)
        assertEquals(2L, model.results.selectedId)

        model.setVisualize(false)
        model.replayFinished(shown, "stale")
        assertIs<ReplayState.Off>(model.results.replay)
    }

    @Test
    fun winningRoutesFollowTheFastestDirectedRoadsForEachMode() {
        val graph = RoadGraph(
            intArrayOf(-6_900_000, -6_901_000, -6_902_000, -6_903_000),
            intArrayOf(107_600_000, 107_601_000, 107_602_000, 107_603_000),
            intArrayOf(0, 3, 4, 5, 5), intArrayOf(1, 2, 3, 3, 3), intArrayOf(100, 100, 10, 100, 100),
            intArrayOf(1, 8, 7, 1, 1), intArrayOf(-1, 1, 6, -1, 1), intArrayOf(1, 1, 1, 1, 1),
            intArrayOf(0, 1, 1, 1, 1, 1), intArrayOf(-6_900_500), intArrayOf(107_600_500),
        )
        val city = CityData(City.BANDUNG, graph, listOf(Venue(1, "Cafe", VenueCategory.CAFE, bandung, 3)), emptyList())
        val origins = listOf(Origin(0, TravelMode.CAR), Origin(0, TravelMode.MOTORBIKE), Origin(3, TravelMode.CAR))
        val replay = SearchReplay.record(city, origins, setOf(VenueCategory.CAFE))
        val display = ReplayDisplay(replay, graph)
        val routes = assertNotNull(buildWinningRoutes(display, origins) {})
        val features = JsonParser.parseString(routes).asJsonObject.getAsJsonArray("features").associate {
            val feature = it.asJsonObject
            val geometry = feature.getAsJsonObject("geometry")
            assertEquals("LineString", geometry["type"].asString)
            feature.getAsJsonObject("properties")["friend"].asInt to geometry["coordinates"].toString()
        }
        assertEquals(2, routes.split("LineString").size - 1)
        assertEquals(
            mapOf(
                0 to "[[107.6,-6.9],[107.6005,-6.9005],[107.601,-6.901],[107.603,-6.903]]",
                1 to "[[107.6,-6.9],[107.602,-6.902],[107.603,-6.903]]",
            ),
            features,
        )
        assertFailsWith<InterruptedException> { buildWinningRoutes(display, origins) { throw InterruptedException() } }
        val stationary = listOf(origins.last())
        val stationaryReplay = SearchReplay.record(city, stationary, setOf(VenueCategory.CAFE))
        assertNull(buildWinningRoutes(ReplayDisplay(stationaryReplay, graph), stationary) {})
        assertNull(buildWinningRoutes(replayDisplay(), emptyList()) {})
    }

    @Test
    fun replayGeometryUsesDirectedEndpointsAndInteriorPoints() {
        val graph = RoadGraph(
            intArrayOf(-6_900_000, -6_901_000), intArrayOf(107_600_000, 107_601_000),
            intArrayOf(0, 1, 2), intArrayOf(1, 0), intArrayOf(100, 100),
            intArrayOf(1, 1), intArrayOf(1, 1), intArrayOf(1, 1),
            intArrayOf(0, 1, 2), intArrayOf(-6_900_500, -6_900_500), intArrayOf(107_600_500, 107_600_500),
        )
        val city = CityData(City.BANDUNG, graph, listOf(Venue(1, "Cafe", VenueCategory.CAFE, bandung, 1)), emptyList())
        val replay = SearchReplay.record(city, listOf(Origin(0, TravelMode.CAR)), setOf(VenueCategory.CAFE))
        val display = ReplayDisplay(replay, graph)
        val geometry = assertNotNull(buildReplayBuckets(display) {})
        assertTrue("[107.6,-6.9],[107.6005,-6.9005],[107.601,-6.901]" in geometry)
        assertFalse("[107.601,-6.901],[107.6005,-6.9005],[107.6,-6.9]" in geometry)
        assertFailsWith<InterruptedException> { buildReplayBuckets(display) { throw InterruptedException() } }
    }

    @Test
    fun replayGeometryDrawsEachRoadOncePerFriend() {
        val graph = RoadGraph(
            intArrayOf(-6_900_000, -6_901_000), intArrayOf(107_600_000, 107_601_000),
            intArrayOf(0, 2, 3), intArrayOf(1, 1, 0), intArrayOf(100, 100, 100),
            intArrayOf(1, 1, 1), intArrayOf(1, 1, 1), intArrayOf(1, 1, 1),
            intArrayOf(0, 1, 2, 3), intArrayOf(-6_900_500, -6_900_800, -6_900_500), intArrayOf(107_600_500, 107_600_200, 107_600_500),
        )
        val city = CityData(City.BANDUNG, graph, listOf(Venue(1, "Cafe", VenueCategory.CAFE, bandung, 1)), emptyList())
        val replay = SearchReplay.record(city, listOf(Origin(0, TravelMode.CAR), Origin(0, TravelMode.MOTORBIKE)), setOf(VenueCategory.CAFE))
        assertEquals(6, replay.events.size)
        val geometry = assertNotNull(buildReplayBuckets(ReplayDisplay(replay, graph)) {})
        // One source for every friend: each feature is one friend's roads for one time bucket.
        val keys = JsonParser.parseString(geometry).asJsonObject.getAsJsonArray("features").map {
            val properties = it.asJsonObject.getAsJsonObject("properties")
            properties["friend"].asInt to properties["t"].asInt
        }
        assertEquals(setOf(0, 1), keys.map { it.first }.toSet())
        assertTrue(keys.all { it.second in 0 until REPLAY_BUCKETS })
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(2, geometry.split("[107.6,-6.9],[107.6005,-6.9005],[107.601,-6.901]").size - 1)
        assertEquals(2, geometry.split("[107.6,-6.9],[107.6002,-6.9008],[107.601,-6.901]").size - 1)
        assertFalse("[107.601,-6.901],[107.6005,-6.9005],[107.6,-6.9]" in geometry)
    }

    @Test
    fun backAsksBeforeDiscardingChangedDraftAndPreservesItOnCancel() = scenario { model, _ ->
        model.selectArea(City.BANDUNG)
        model.openAddFriend()
        model.setName("Dewi")
        model.setQuery("Stasiun")
        model.chooseStart(station)
        model.setMode(TravelMode.MOTORBIKE)
        model.back()
        assertTrue(model.draft.confirmDiscard)
        model.keepDraft()
        assertFalse(model.draft.confirmDiscard)
        assertEquals("Dewi", model.draft.name)
        assertEquals("Stasiun", model.draft.query)
        assertEquals(station, model.draft.start)
        assertEquals(TravelMode.MOTORBIKE, model.draft.mode)
        model.back()
        model.discardDraft()
        assertTrue(assertIs<MeetupState.Friends>(model.state.value).friends.isEmpty())
    }

    @Test
    fun backSkipsConfirmationForUnchangedDraftAndProtectsEditedFriend() = scenario { model, _ ->
        model.selectArea(City.BANDUNG)
        model.openAddFriend()
        model.back()
        assertIs<MeetupState.Friends>(model.state.value)
        add(model, "Ana")
        model.editFriend(0)
        model.back()
        assertIs<MeetupState.Friends>(model.state.value)
        model.editFriend(0)
        model.setName("Changed")
        model.back()
        assertTrue(model.draft.confirmDiscard)
        model.keepDraft()
        assertEquals("Changed", model.draft.name)
        model.back()
        model.discardDraft()
        assertEquals("Ana", assertIs<MeetupState.Friends>(model.state.value).friends.single().name)
    }

    @Test
    fun backInvalidatesPendingLookupWithoutLosingDraft() = scenario { model, source ->
        model.selectArea(City.BANDUNG)
        model.openAddFriend()
        model.setQuery("Station")
        source.deferLookup = true
        model.searchPlaces()
        runCurrent()
        model.back()
        assertTrue(model.draft.confirmDiscard)
        model.keepDraft()
        source.pendingLookup!!.resume(PlaceLookup(listOf(station)))
        advanceUntilIdle()
        assertEquals("Station", model.draft.query)
        assertTrue(model.draft.options.isEmpty())
        assertFalse(model.draft.busy)
    }

    @Test
    fun pinLayoutSeparatesCoincidentAndNearbyPointsWithoutMovingDistantPoints() {
        val originals = listOf(
            MapPinPosition(0f, 0f), MapPinPosition(0f, 0f), MapPinPosition(1f, 1f),
            MapPinPosition(0f, 0f), MapPinPosition(200f, 200f),
        )
        val laidOut = spreadMapPins(originals, 28f)
        assertEquals(originals.first(), laidOut.first())
        assertEquals(originals.last(), laidOut.last())
        for (i in laidOut.indices) for (j in 0 until i) {
            val dx = laidOut[i].x - laidOut[j].x
            val dy = laidOut[i].y - laidOut[j].y
            assertTrue(dx * dx + dy * dy >= 28f * 28f)
        }
        assertEquals(1, closestMapPin(laidOut, laidOut[1], 24f))
        assertNull(closestMapPin(laidOut, MapPinPosition(500f, 500f), 24f))
    }

    @Test
    fun pinLayoutKeepsCoincidentPinsInsideShortMapWhenRoomExists() {
        val bounds = MapPinBounds(0f, 0f, 400f, 64f)
        val pins = spreadMapPins(List(5) { MapPinPosition(200f, 32f) }, 28f, bounds)
        assertTrue(pins.all { it.x in bounds.left..bounds.right && it.y in bounds.top..bounds.bottom })
        assertEquals(5, pins.distinct().size)
    }

    @Test
    fun pinLayoutKeepsAlternativeVisibleWhenOriginalIsNearMapEdge() {
        val bounds = MapPinBounds(12f, 12f, 388f, 188f)
        val pins = spreadMapPins(List(2) { MapPinPosition(8f, 100f) }, 32f, bounds)
        assertEquals(MapPinPosition(8f, 100f), pins.first())
        assertTrue(bounds.contains(pins.last()))
    }

    @Test
    fun deniedLocationKeepsManualStartUsable() = scenario { model, source ->
        model.selectArea(City.BANDUNG)
        model.openAddFriend()
        model.addFriend()
        assertEquals(MeetupNotice.NAME_REQUIRED, model.draft.notice)
        model.setName("  Dewi ")
        model.addFriend()
        assertEquals(MeetupNotice.START_REQUIRED, model.draft.notice)
        model.locationDenied()
        assertEquals(MeetupNotice.LOCATION_DENIED, model.draft.notice)
        assertEquals(0, source.locationCalls)
        model.tapMap(bandung)
        model.setMode(TravelMode.MOTORBIKE)
        model.addFriend()
        advanceUntilIdle()
        val friend = assertIs<MeetupState.Friends>(model.state.value).friends.single()
        assertEquals("Dewi", friend.name)
        assertEquals(bandung, friend.start.point)
        assertEquals(TravelMode.MOTORBIKE, friend.origin.mode)
    }

    @Test
    fun missingGeocoderAndLocationKeepSearchAndMapAvailable() = scenario { model, source ->
        model.selectArea(City.BANDUNG)
        model.openAddFriend()
        model.setQuery("Stasiun")
        source.lookup = PlaceLookup(emptyList(), MeetupNotice.GEOCODER_UNAVAILABLE)
        model.searchPlaces()
        advanceUntilIdle()
        assertEquals(MeetupNotice.GEOCODER_UNAVAILABLE, model.draft.notice)
        model.useCurrentLocation()
        advanceUntilIdle()
        assertEquals(MeetupNotice.LOCATION_UNAVAILABLE, model.draft.notice)

        source.lookup = PlaceLookup(listOf(station))
        model.searchPlaces()
        advanceUntilIdle()
        model.chooseStart(model.draft.options.single())
        assertEquals(station, model.draft.start)
        source.location = bandung.copy(latitude = bandung.latitude + 100)
        model.useCurrentLocation()
        advanceUntilIdle()
        assertEquals(source.location, model.draft.start?.point)
        assertNull(model.draft.notice)
    }

    @Test
    fun rejectsStartingPointInOtherAreaFromMapSearchAndGps() = scenario { model, source ->
        model.selectArea(City.BANDUNG)
        model.openAddFriend()
        model.tapMap(jakarta)
        assertEquals(MeetupNotice.OUTSIDE_AREA, model.draft.notice)
        model.chooseStart(StartPoint("Jakarta", jakarta))
        assertNull(model.draft.start)
        source.location = jakarta
        model.useCurrentLocation()
        advanceUntilIdle()
        assertEquals(MeetupNotice.OUTSIDE_AREA, model.draft.notice)
        assertNull(model.draft.start)
    }

    @Test
    fun failedSnapAndLoadLeaveDraftEditable() = scenario { model, source ->
        model.selectArea(City.BANDUNG)
        model.openAddFriend()
        model.setName("Dewi")
        model.chooseStart(station)
        source.snapAvailable = false
        model.addFriend()
        advanceUntilIdle()
        assertEquals(MeetupNotice.NO_ROAD, model.draft.notice)
        source.fail = true
        model.addFriend()
        advanceUntilIdle()
        assertEquals(MeetupNotice.LOAD_FAILED, model.draft.notice)
        assertEquals(station, model.draft.start)
        assertFalse(model.draft.busy)
    }

    @Test
    fun distinguishesCategoryMissFromNoJointlyReachableVenue() = scenario { model, source ->
        addTwo(model)
        source.rankResult = SearchResult(emptyList(), 3, true)
        model.showResults()
        advanceUntilIdle()
        assertEquals(MeetupNotice.NO_CATEGORY_RESULTS, model.results.notice)
        source.rankResult = SearchResult(emptyList(), 3, false)
        model.setCategory(VenueCategory.CAFE)
        advanceUntilIdle()
        assertEquals(MeetupNotice.NO_REACHABLE_VENUE, model.results.notice)
    }

    @Test
    fun longestTripWarningAndSelectionUseEngineOrder() = scenario { model, source ->
        addTwo(model)
        val first = ranked(1, 7_200L)
        val second = ranked(2, 7_201L)
        source.rankResult = SearchResult(listOf(first, second), 3, true)
        model.showResults()
        advanceUntilIdle()
        assertEquals(listOf(first, second), model.results.venues)
        assertFalse(first.hasLongTrip)
        assertTrue(second.hasLongTrip)
        assertEquals(1L, model.results.selectedId)
        model.selectVenue(2)
        assertEquals(2L, model.results.selectedId)
        assertEquals(1L, model.results.venues.first().venue.id)
        model.selectVenue(99)
        assertEquals(2L, model.results.selectedId)
    }

    @Test
    fun keepsEngineOrderWhenItDiffersFromLongestTripOrder() = scenario { model, source ->
        addTwo(model)
        val winner = ranked(9, 7_300L)
        val alternative = ranked(3, 60L)
        source.rankResult = SearchResult(listOf(winner, alternative), 3, true)
        model.showResults()
        advanceUntilIdle()
        assertEquals(listOf(winner, alternative), model.results.venues)
        assertEquals(9L, model.results.selectedId)
    }

    @Test
    fun rankFailureThenRetryRecovers() = scenario { model, source ->
        addTwo(model)
        source.rankFailures = 1
        source.rankResult = SearchResult(listOf(ranked(1)), 3, true)
        model.showResults()
        advanceUntilIdle()
        assertEquals(MeetupNotice.LOAD_FAILED, model.results.notice)
        assertFalse(model.results.busy)
        assertTrue(model.results.venues.isEmpty())
        model.retryResults()
        advanceUntilIdle()
        assertNull(model.results.notice)
        assertEquals(listOf(ranked(1)), model.results.venues)
        assertEquals(listOf(VenueCategory.entries.toSet(), VenueCategory.entries.toSet()), source.categories)
    }

    @Test
    fun editReplacesOnlyThatFriendAndRemoveDropsIt() = scenario { model, _ ->
        model.selectArea(City.BANDUNG)
        add(model, "Ana")
        model.showResults()
        assertIs<MeetupState.Friends>(model.state.value)
        add(model, "Budi")
        add(model, "Citra")
        model.editFriend(1)
        assertEquals("Budi", model.draft.name)
        model.setName("Bayu")
        model.setMode(TravelMode.MOTORBIKE)
        model.addFriend()
        advanceUntilIdle()
        model.removeFriend(0)
        val friends = assertIs<MeetupState.Friends>(model.state.value).friends
        assertEquals(listOf("Bayu", "Citra"), friends.map { it.name })
        assertEquals(listOf(TravelMode.MOTORBIKE, TravelMode.CAR), friends.map { it.origin.mode })
    }

    @Test
    fun capsFriendsAtSixButKeepsEditingAvailable() = scenario { model, _ ->
        model.selectArea(City.JABODETABEK)
        val start = StartPoint("Monas", jakarta)
        repeat(6) { add(model, "Friend $it", start) }
        val full = assertIs<MeetupState.Friends>(model.state.value)
        assertEquals(6, full.friends.size)
        assertFalse(full.canAddFriend)
        model.openAddFriend()
        assertIs<MeetupState.Friends>(model.state.value)
        model.editFriend(0)
        assertEquals("Friend 0", model.draft.name)
    }

    @Test
    fun lookupUsesLocalPlacesBeforeGeocoder() = runTest {
        var geocoded = 0
        val online = PlaceLookup(listOf(StartPoint("Online", bandung)))
        val local = lookupPlaces(listOf(station)) { geocoded++; online }
        assertEquals(PlaceLookup(listOf(station)), local)
        assertEquals(0, geocoded)
        assertEquals(online, lookupPlaces(emptyList()) { geocoded++; online })
        assertEquals(1, geocoded)
    }

    @Test
    fun convertsOnlyValidDegrees() {
        assertEquals(PointE6(-6_917_500, 107_619_123), pointFromDegrees(-6.9175, 107.6191234))
        assertNull(pointFromDegrees(Double.NaN, 107.6))
        assertNull(pointFromDegrees(-91.0, 107.6))
        assertNull(pointFromDegrees(-6.9, 180.5))
    }

    @Test
    fun ignoresResultAfterCityChange() = scenario { model, source ->
        addTwo(model)
        source.deferRanks = true
        model.showResults()
        runCurrent()
        val old = source.pendingRanks.single()
        model.back()
        model.back()
        model.selectArea(City.JABODETABEK)
        old.resume(SearchResult(listOf(ranked(1)), 3, true))
        advanceUntilIdle()
        val state = assertIs<MeetupState.Friends>(model.state.value)
        assertEquals(City.JABODETABEK, state.city)
        assertTrue(state.friends.isEmpty())
    }

    @Test
    fun ignoresResultAfterCategoryChange() = scenario { model, source ->
        addTwo(model)
        source.deferRanks = true
        model.showResults()
        runCurrent()
        model.setCategory(VenueCategory.CAFE)
        runCurrent()
        assertEquals(listOf(VenueCategory.entries.toSet(), setOf(VenueCategory.CAFE)), source.categories)
        val current = ranked(2)
        source.pendingRanks[1].resume(SearchResult(listOf(current), 3, true))
        runCurrent()
        source.pendingRanks[0].resume(SearchResult(listOf(ranked(1)), 3, true))
        advanceUntilIdle()
        assertEquals(listOf(current), model.results.venues)
        assertEquals(VenueCategory.CAFE, model.results.category)
    }

    @Test
    fun streetLookupDoesNotBlockReplayAndSkipsMissingOrFailedAddresses() = scenario { model, source ->
        addTwo(model)
        val venues = (1L..4L).map { id ->
            val ranked = ranked(id)
            ranked.copy(venue = ranked.venue.copy(point = bandung.copy(latitude = bandung.latitude + id.toInt())))
        }
        source.rankResult = SearchResult(venues, 3, true)
        source.replayResult = replayDisplay()
        source.deferStreets = true
        model.showResults()
        runCurrent()
        assertEquals(venues, model.results.venues)
        assertFalse(model.results.busy)
        assertTrue(model.results.venueStreets.isEmpty())

        model.setVisualize(true)
        runCurrent()
        val ready = assertIs<ReplayState.Ready>(model.results.replay)
        model.replayFinished(ready.display, "routes")
        source.pendingStreets.getValue(1L).single().resume(null)
        runCurrent()
        source.pendingStreets.getValue(2L).single().resumeWithException(IOException())
        runCurrent()
        source.pendingStreets.getValue(3L).single().resume("  ")
        runCurrent()
        source.pendingStreets.getValue(4L).single().resume("Jalan Braga")
        advanceUntilIdle()
        assertEquals(mapOf(4L to "Jalan Braga"), model.results.venueStreets)
        assertEquals(ReplayState.Finished("routes"), model.results.replay)
        assertEquals(venues.map { it.venue }, source.streetVenues)
    }

    @Test
    fun ignoresStreetResultsAfterCategoryChangeOrLeavingResults() = scenario { model, source ->
        addTwo(model)
        val venue = ranked(1)
        source.rankResult = SearchResult(listOf(venue), 3, true)
        source.deferStreets = true
        model.showResults()
        runCurrent()
        val firstVisit = source.pendingStreets.getValue(1L).single()
        model.setCategory(VenueCategory.CAFE)
        runCurrent()
        val categoryLookup = source.pendingStreets.getValue(1L).last()
        model.back()
        model.showResults()
        runCurrent()
        source.pendingStreets.getValue(1L).last().resume("Jalan Baru")
        categoryLookup.resume("Old category")
        firstVisit.resume("Old visit")
        advanceUntilIdle()
        assertEquals(mapOf(1L to "Jalan Baru"), model.results.venueStreets)
    }

    @Test
    fun nearestNodeCanDepartTowardMainRoadsForSelectedMode() {
        val car = RoadStartIndex(roads(), TravelMode.CAR)
        val motorbike = RoadStartIndex(roads(), TravelMode.MOTORBIKE)
        val point = { node: Int -> bandung.copy(longitude = bandung.longitude + node * 100) }
        assertEquals(3, car.nearest(point(3)))
        assertEquals(3, car.nearest(point(4)))
        assertEquals(6, car.nearest(point(6)))
        assertEquals(3, motorbike.nearest(point(6)))
        assertEquals(1, motorbike.nearest(point(1)))
        assertNull(RoadStartIndex(roads(allowEdges = false), TravelMode.CAR).nearest(bandung))
    }

    private fun roads(allowEdges: Boolean = true): RoadGraph {
        val edge = if (allowEdges) 1 else RoadGraph.BLOCKED
        return RoadGraph(
            IntArray(7) { bandung.latitude }, IntArray(7) { bandung.longitude + it * 100 },
            intArrayOf(0, 2, 3, 4, 5, 5, 5, 6), intArrayOf(1, 4, 2, 0, 0, 1),
            IntArray(6) { 1 }, IntArray(6) { edge }, intArrayOf(edge, edge, edge, edge, edge, RoadGraph.BLOCKED),
            IntArray(6) { edge }, IntArray(7), intArrayOf(), intArrayOf(),
        )
    }

    private fun TestScope.addTwo(model: MeetupViewModel) {
        model.selectArea(City.BANDUNG)
        repeat(2) { index -> add(model, "Friend ${index + 1}") }
    }

    private fun TestScope.add(model: MeetupViewModel, name: String, start: StartPoint = station) {
        model.openAddFriend()
        model.setName(name)
        model.chooseStart(start)
        model.addFriend()
        advanceUntilIdle()
    }

    private fun ranked(id: Long, cost: Long = 60) =
        RankedVenue(Venue(id, "Venue $id", VenueCategory.CAFE, bandung, 1), listOf(cost, 50))

    private fun replayDisplay(): ReplayDisplay {
        val graph = roads()
        val city = CityData(City.BANDUNG, graph, emptyList(), emptyList())
        return ReplayDisplay(SearchReplay.record(city, emptyList(), emptySet()), graph)
    }

    private fun scenario(block: suspend TestScope.(MeetupViewModel, FakeData) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val source = FakeData()
            block(MeetupViewModel(source), source)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private val MeetupViewModel.draft get() = assertIs<MeetupState.Draft>(state.value)
    private val MeetupViewModel.results get() = assertIs<MeetupState.Results>(state.value)

    private class FakeData : MeetupDataSource {
        var lookup = PlaceLookup(emptyList())
        var deferLookup = false
        var pendingLookup: Continuation<PlaceLookup>? = null
        var location: PointE6? = null
        var locationCalls = 0
        var snapAvailable = true
        var fail = false
        var deferRanks = false
        var deferReplay = false
        var deferStreets = false
        var replayResult: ReplayDisplay? = null
        var rankFailures = 0
        var rankResult = SearchResult(emptyList(), 0, false)
        val categories = mutableListOf<Set<VenueCategory>>()
        val pendingRanks = mutableListOf<Continuation<SearchResult>>()
        val pendingReplays = mutableListOf<Continuation<ReplayDisplay>>()
        val streetVenues = mutableListOf<Venue>()
        val pendingStreets = mutableMapOf<Long, MutableList<Continuation<String?>>>()

        override suspend fun lookup(city: City, query: String): PlaceLookup =
            if (deferLookup) suspendCoroutine { pendingLookup = it } else lookup
        override suspend fun currentLocation(): PointE6? {
            locationCalls++
            return location
        }
        override suspend fun snap(city: City, point: PointE6, mode: TravelMode): Origin? {
            check(!fail)
            return if (snapAvailable) Origin(1, mode) else null
        }
        override suspend fun rank(city: City, friends: List<Origin>, categories: Set<VenueCategory>): SearchResult {
            this.categories.add(categories)
            if (rankFailures > 0) {
                rankFailures--
                error("rank failed")
            }
            return if (deferRanks) suspendCoroutine { pendingRanks.add(it) } else rankResult
        }
        override suspend fun replay(city: City, friends: List<Origin>, categories: Set<VenueCategory>): ReplayDisplay =
            if (deferReplay) suspendCoroutine { pendingReplays.add(it) } else checkNotNull(replayResult)
        override suspend fun venueStreet(venue: Venue): String? =
            if (deferStreets) {
                streetVenues.add(venue)
                suspendCoroutine { pendingStreets.getOrPut(venue.id, ::mutableListOf).add(it) }
            } else {
                null
            }
    }
}
