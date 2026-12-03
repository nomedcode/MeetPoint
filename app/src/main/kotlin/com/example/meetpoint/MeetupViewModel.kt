package com.example.meetpoint

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.SearchResult
import com.example.meetpoint.engine.search.TravelMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class StartPoint(val label: String?, val point: PointE6)
internal data class MeetupFriend(val name: String, val start: StartPoint, val origin: Origin)
internal data class PlaceLookup(val options: List<StartPoint>, val notice: MeetupNotice? = null)

internal interface MeetupDataSource {
    suspend fun lookup(city: City, query: String): PlaceLookup
    suspend fun currentLocation(): PointE6?
    suspend fun snap(city: City, point: PointE6, mode: TravelMode): Origin?
    suspend fun rank(city: City, friends: List<Origin>, categories: Set<VenueCategory>): SearchResult
    suspend fun venueStreet(venue: Venue): String?
    suspend fun replay(city: City, friends: List<Origin>, categories: Set<VenueCategory>): ReplayDisplay
    suspend fun routes(city: City, friends: List<Origin>, venue: Venue): RouteDisplay
}

internal enum class MeetupNotice {
    LOCATION_DENIED, LOCATION_UNAVAILABLE, OUTSIDE_AREA, GEOCODER_UNAVAILABLE, PLACE_NOT_FOUND,
    NAME_REQUIRED, START_REQUIRED, NO_ROAD, LOAD_FAILED, NO_CATEGORY_RESULTS, NO_REACHABLE_VENUE,
}

internal enum class DraftOperation { SEARCH, LOCATION, SNAP }

internal sealed interface MeetupState {
    data object Home : MeetupState

    data class Draft(
        val city: City,
        val editIndex: Int? = null,
        val name: String = "",
        val mode: TravelMode = TravelMode.CAR,
        val query: String = "",
        val options: List<StartPoint> = emptyList(),
        val start: StartPoint? = null,
        val operation: DraftOperation? = null,
        val notice: MeetupNotice? = null,
        val confirmDiscard: Boolean = false,
        /** The focused travel-mode editor: only [mode] changes, and back leaves the friend as saved. */
        val modeOnly: Boolean = false,
    ) : MeetupState {
        val busy: Boolean get() = operation != null
    }

    data class Friends(val city: City, val friends: List<MeetupFriend>) : MeetupState {
        val canAddFriend: Boolean get() = friends.size < MAX_FRIENDS
    }

    data class Results(
        val city: City,
        val friends: List<MeetupFriend>,
        val category: VenueCategory? = null,
        val venues: List<RankedVenue> = emptyList(),
        val selectedId: Long? = null,
        val busy: Boolean = true,
        val notice: MeetupNotice? = null,
        val replay: ReplayState = ReplayState.Off,
        val venueStreets: Map<Long, String> = emptyMap(),
        /** Every friend's fastest route to the winner, shown without animation once it is found. */
        val routes: RouteDisplay? = null,
        val checkedRoads: Long = 0,
    ) : MeetupState
}

internal val RankedVenue.hasLongTrip get() = longestTrip > 7_200

/**
 * Each friend adds one per-node cost array to the search (about 6.9 MB in Jabodetabek). Eight friends
 * peaked at 146.1 MB against the 150 MB budget and missed the 2 s search budget under load, so the
 * cap is six (138.2 MB and 1.39 s measured by PerformanceSmokeTest).
 */
internal const val MAX_FRIENDS = 6

internal class MeetupViewModel(private val source: MeetupDataSource) : ViewModel() {
    private val current = MutableStateFlow<MeetupState>(MeetupState.Home)
    val state = current.asStateFlow()

    private var area: City? = null
    private var friends = emptyList<MeetupFriend>()
    private var request: Job? = null
    private var requestId = 0L
    private var streetLookup: Job? = null

    fun selectArea(city: City) {
        invalidateRequest()
        streetLookup?.cancel()
        if (city != area) {
            area = city
            friends = emptyList()
        }
        current.value = MeetupState.Friends(city, friends)
    }

    fun openAddFriend() {
        val list = current.value as? MeetupState.Friends ?: return
        if (!list.canAddFriend) return
        current.value = MeetupState.Draft(list.city)
    }

    fun editFriend(index: Int) {
        val list = current.value as? MeetupState.Friends ?: return
        val friend = list.friends.getOrNull(index) ?: return
        current.value = MeetupState.Draft(
            list.city,
            editIndex = index,
            name = friend.name,
            mode = friend.origin.mode,
            start = friend.start,
        )
    }

    /** Saving goes through [addFriend], so the unchanged start is re-snapped for the new mode. */
    fun editMode(index: Int) {
        editFriend(index)
        updateDraft { it.copy(modeOnly = true) }
    }

    fun removeFriend(index: Int) {
        val list = current.value as? MeetupState.Friends ?: return
        friends = list.friends.filterIndexed { position, _ -> position != index }
        current.value = list.copy(friends = friends)
    }

    fun back() {
        invalidateRequest()
        streetLookup?.cancel()
        current.value = when (val screen = current.value) {
            MeetupState.Home, is MeetupState.Friends -> MeetupState.Home
            is MeetupState.Draft -> if (!screen.modeOnly && draftChanged(screen)) {
                screen.copy(operation = null, confirmDiscard = true)
            } else {
                MeetupState.Friends(screen.city, friends)
            }
            is MeetupState.Results -> MeetupState.Friends(screen.city, friends)
        }
    }

    fun keepDraft() = updateDraft { it.copy(confirmDiscard = false) }

    fun discardDraft() {
        val draft = current.value as? MeetupState.Draft ?: return
        if (draft.confirmDiscard) current.value = MeetupState.Friends(draft.city, friends)
    }

    private fun draftChanged(draft: MeetupState.Draft): Boolean {
        val original = draft.editIndex?.let(friends::getOrNull)
        return draft.name != (original?.name ?: "") ||
            draft.mode != (original?.origin?.mode ?: TravelMode.CAR) ||
            draft.start != original?.start || draft.query.isNotEmpty()
    }

    fun setName(name: String) = editDraft { it.copy(name = name, notice = null) }

    fun setMode(mode: TravelMode) = editDraft { it.copy(mode = mode, notice = null) }

    fun setQuery(query: String) = editDraft {
        if (it.operation == DraftOperation.SEARCH) invalidateRequest()
        it.copy(
            query = query,
            options = emptyList(),
            operation = it.operation.takeUnless { work -> work == DraftOperation.SEARCH },
            notice = null,
        )
    }

    fun searchPlaces() {
        val draft = current.value as? MeetupState.Draft ?: return
        if (draft.query.isBlank() || draft.operation == DraftOperation.SNAP) return
        current.value = draft.copy(operation = DraftOperation.SEARCH, notice = null, options = emptyList())
        launchRequest(
            work = { source.lookup(draft.city, draft.query.trim()) },
            result = { lookup ->
                updateDraft {
                    it.copy(options = lookup.options, operation = null, notice = lookup.notice)
                }
            },
            failed = ::onDraftFailure,
        )
    }

    fun tapMap(point: PointE6) = chooseStart(StartPoint(null, point))

    fun chooseStart(start: StartPoint) {
        val draft = current.value as? MeetupState.Draft ?: return
        if (draft.operation == DraftOperation.SNAP) return
        invalidateRequest()
        setStart(draft, start)
    }

    fun locationDenied() = editDraft { it.copy(notice = MeetupNotice.LOCATION_DENIED) }

    fun useCurrentLocation() {
        val draft = current.value as? MeetupState.Draft ?: return
        if (draft.operation == DraftOperation.SNAP) return
        current.value = draft.copy(operation = DraftOperation.LOCATION, notice = null)
        launchRequest(
            work = { source.currentLocation() },
            result = { point ->
                val latest = current.value as? MeetupState.Draft ?: return@launchRequest
                if (point == null) {
                    current.value = latest.copy(operation = null, notice = MeetupNotice.LOCATION_UNAVAILABLE)
                } else {
                    setStart(latest, StartPoint(null, point))
                }
            },
            failed = { updateDraft { it.copy(operation = null, notice = MeetupNotice.LOCATION_UNAVAILABLE) } },
        )
    }

    fun addFriend() {
        val draft = current.value as? MeetupState.Draft ?: return
        if (draft.operation == DraftOperation.SNAP) return
        val name = draft.name.trim()
        val start = draft.start
        if (name.isEmpty() || start == null) {
            val notice = if (name.isEmpty()) MeetupNotice.NAME_REQUIRED else MeetupNotice.START_REQUIRED
            current.value = draft.copy(notice = notice)
            return
        }
        current.value = draft.copy(operation = DraftOperation.SNAP, notice = null)
        launchRequest(
            work = { source.snap(draft.city, start.point, draft.mode) },
            result = { origin ->
                if (origin == null) {
                    updateDraft { it.copy(operation = null, notice = MeetupNotice.NO_ROAD) }
                } else {
                    val friend = MeetupFriend(name, start, origin)
                    friends = if (draft.editIndex == null) {
                        friends + friend
                    } else {
                        friends.mapIndexed { index, existing -> if (index == draft.editIndex) friend else existing }
                    }
                    current.value = MeetupState.Friends(draft.city, friends)
                }
            },
            failed = ::onDraftFailure,
        )
    }

    fun showResults() {
        val list = current.value as? MeetupState.Friends ?: return
        if (list.friends.size < 2) return
        rank(MeetupState.Results(list.city, list.friends))
    }

    fun setCategory(category: VenueCategory?) {
        val results = current.value as? MeetupState.Results ?: return
        if (category != results.category) rank(results.copy(category = category))
    }

    fun retryResults() {
        val results = current.value as? MeetupState.Results ?: return
        rank(results)
    }

    fun selectVenue(id: Long) {
        val results = current.value as? MeetupState.Results ?: return
        if (results.venues.any { it.venue.id == id }) current.value = results.copy(selectedId = id)
    }

    /**
     * Plays the search once: the explored roads when the search was small enough to draw, otherwise only the
     * winner routes. Ignored while a playback is loading or running.
     */
    fun visualize() {
        val results = current.value as? MeetupState.Results ?: return
        if (results.busy || results.venues.isEmpty()) return
        if (results.replay != ReplayState.Off && results.replay != ReplayState.Failed) return
        current.value = results.copy(replay = ReplayState.Loading)
        val friends = results.friends.map { it.origin }
        val categories = results.category?.let(::setOf) ?: allCategories
        val spread = results.checkedRoads <= SPREAD_ROAD_LIMIT
        launchRequest(
            work = {
                val routes = results.routes ?: try {
                    source.routes(results.city, friends, results.venues.first().venue)
                } catch (error: OutOfMemoryError) {
                    throw TooLarge(error)
                }.also { found ->
                    // Keep the routes even if the replay below fails.
                    currentCoroutineContext().ensureActive()
                    (current.value as? MeetupState.Results)?.let { current.value = it.copy(routes = found) }
                }
                // A trace too large for memory falls back to animating only the routes.
                val display = if (spread) {
                    try {
                        source.replay(results.city, friends, categories)
                    } catch (_: OutOfMemoryError) {
                        null
                    }
                } else {
                    null
                }
                routes to display
            },
            result = { (routes, display) ->
                (current.value as? MeetupState.Results)?.let {
                    current.value = it.copy(routes = routes, replay = ReplayState.Playing(display))
                }
            },
            failed = {
                (current.value as? MeetupState.Results)?.let { current.value = it.copy(replay = ReplayState.Failed) }
            },
        )
    }

    /** The map could not draw [playing]; ignored unless it is still the playback on screen. */
    fun replayFailed(playing: ReplayState.Playing) {
        val results = current.value as? MeetupState.Results ?: return
        if (results.replay === playing) current.value = results.copy(replay = ReplayState.Failed)
    }

    fun replayFinished(playing: ReplayState.Playing) {
        val results = current.value as? MeetupState.Results ?: return
        if (results.replay === playing) current.value = results.copy(replay = ReplayState.Off)
    }

    private fun rank(results: MeetupState.Results) {
        streetLookup?.cancel()
        val loading = results.copy(
            venues = emptyList(), selectedId = null, busy = true, notice = null,
            replay = ReplayState.Off, venueStreets = emptyMap(), routes = null, checkedRoads = 0,
        )
        current.value = loading
        val categories = results.category?.let(::setOf) ?: allCategories
        launchRequest(
            work = { source.rank(results.city, results.friends.map { it.origin }, categories) },
            result = { result ->
                val notice = when {
                    result.venues.isNotEmpty() -> null
                    result.anyJointlyReachableVenue -> MeetupNotice.NO_CATEGORY_RESULTS
                    else -> MeetupNotice.NO_REACHABLE_VENUE
                }
                current.value = loading.copy(
                    venues = result.venues,
                    selectedId = result.venues.firstOrNull()?.venue?.id,
                    busy = false,
                    notice = notice,
                    checkedRoads = result.checkedEdges,
                )
                if (result.venues.isNotEmpty()) {
                    lookupStreets(result.venues)
                    lookupRoutes(results.city, results.friends.map { it.origin }, result.venues.first().venue)
                }
            },
            failed = { current.value = loading.copy(busy = false, notice = MeetupNotice.LOAD_FAILED) },
        )
    }

    /** A failure leaves the routes hidden; Visualize search looks them up again and reports its own failure. */
    private fun lookupRoutes(city: City, friends: List<Origin>, winner: Venue) {
        launchRequest(
            work = {
                try {
                    source.routes(city, friends, winner)
                } catch (error: OutOfMemoryError) {
                    throw TooLarge(error)
                }
            },
            result = { routes ->
                (current.value as? MeetupState.Results)?.let { current.value = it.copy(routes = routes) }
            },
            failed = {},
        )
    }

    private fun lookupStreets(venues: List<RankedVenue>) {
        streetLookup = viewModelScope.launch {
            for (ranked in venues) {
                val venue = ranked.venue
                launch {
                    val street = try {
                        source.venueStreet(venue)?.trim()?.takeIf(String::isNotEmpty)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    ensureActive()
                    val latest = current.value as? MeetupState.Results
                    if (street != null && latest != null) {
                        current.value = latest.copy(venueStreets = latest.venueStreets + (venue.id to street))
                    }
                }
            }
        }
    }

    private fun setStart(draft: MeetupState.Draft, start: StartPoint) {
        current.value = if (draft.city.contains(start.point)) {
            draft.copy(start = start, options = emptyList(), operation = null, notice = null)
        } else {
            draft.copy(operation = null, notice = MeetupNotice.OUTSIDE_AREA)
        }
    }

    private fun editDraft(edit: (MeetupState.Draft) -> MeetupState.Draft) =
        updateDraft { if (it.operation == DraftOperation.SNAP) it else edit(it) }

    private fun updateDraft(edit: (MeetupState.Draft) -> MeetupState.Draft) {
        val draft = current.value as? MeetupState.Draft ?: return
        current.value = edit(draft)
    }

    private fun onDraftFailure() =
        updateDraft { it.copy(operation = null, notice = MeetupNotice.LOAD_FAILED) }

    private fun invalidateRequest() {
        requestId++
        request?.cancel()
        request = null
    }

    private fun <T> launchRequest(work: suspend () -> T, result: (T) -> Unit, failed: () -> Unit) {
        invalidateRequest()
        val id = requestId
        request = viewModelScope.launch {
            try {
                val value = work()
                if (id == requestId) result(value)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (id == requestId) failed()
            }
        }
    }

    private companion object {
        val allCategories = VenueCategory.entries.toSet()
    }

    private class TooLarge(cause: OutOfMemoryError) : Exception(cause)
}
