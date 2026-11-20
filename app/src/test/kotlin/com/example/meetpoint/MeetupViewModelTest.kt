package com.example.meetpoint

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.SearchResult
import com.example.meetpoint.engine.search.TravelMode
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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
        var rankFailures = 0
        var rankResult = SearchResult(emptyList(), 0, false)
        val categories = mutableListOf<Set<VenueCategory>>()
        val pendingRanks = mutableListOf<Continuation<SearchResult>>()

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
    }
}
