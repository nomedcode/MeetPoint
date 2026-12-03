package com.example.meetpoint

import android.graphics.RectF
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityFiles
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.FairSearch
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.SearchReplay
import com.example.meetpoint.engine.search.TravelMode
import java.io.FilterInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile
import kotlin.concurrent.thread
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.mapbox.common.Cancelable
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.extension.style.layers.generated.LineLayer
import com.mapbox.maps.extension.style.layers.getLayer

@RunWith(AndroidJUnit4::class)
class PerformanceSmokeTest {
    @Test
    fun bandungAllCategories() = measure(City.BANDUNG, bandungFriends)

    @Test
    fun bandungCafes() = measure(City.BANDUNG, bandungFriends, VenueCategory.CAFE)

    @Test
    fun jabodetabekAllCategories() = measure(City.JABODETABEK, jabodetabekFriends)

    @Test
    fun jabodetabekCafes() = measure(City.JABODETABEK, jabodetabekFriends, VenueCategory.CAFE)

    /** The friend cap's memory case: six friends plus both road start indexes held at once. */
    @Test
    fun jabodetabekSixFriendsWithStartIndexes() = measure(
        City.JABODETABEK,
        jabodetabekFriends + jabodetabekFriends.take(2).map { it.copy(mode = if (it.mode == TravelMode.CAR) TravelMode.MOTORBIKE else TravelMode.CAR) },
        withStartIndexes = true,
        searchBudgetMs = 2_000,
    )

    @Test
    fun bandungReplayFourFriends() = measureReplay(City.BANDUNG, bandungFriends)

    @Test
    fun bandungReplaySixFriends() = measureReplay(City.BANDUNG, bandungFriends, addedFriends = 2)

    @Test
    fun jabodetabekReplayFourFriends() = measureReplay(City.JABODETABEK, jabodetabekFriends)

    @Test
    fun jabodetabekReplaySixFriends() = measureReplay(City.JABODETABEK, jabodetabekFriends, addedFriends = 2)

    /** Adds friends at the first starts with the other mode, snapped again as the app does for a new mode. */
    private fun withOtherModes(roads: RoadGraph, indexes: Map<TravelMode, RoadStartIndex>, friends: List<Origin>, count: Int) =
        friends + friends.take(count).map {
            val mode = if (it.mode == TravelMode.CAR) TravelMode.MOTORBIKE else TravelMode.CAR
            val point = PointE6(roads.latitudes[it.node], roads.longitudes[it.node])
            Origin(checkNotNull(indexes.getValue(mode).nearest(point)), mode)
        }

    private fun measureReplay(area: City, baseFriends: List<Origin>, addedFriends: Int = 0) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        Runtime.getRuntime().gc()
        val initialManaged = managedBytes()
        val initialNative = Debug.getNativeHeapAllocatedSize()
        val peakManaged = AtomicLong(initialManaged)
        val peakPss = AtomicLong(Debug.getPss() * 1024)
        val sampling = AtomicBoolean(true)
        val sampler = thread(name = "replay-memory-sample", isDaemon = true) {
            var nextPssSample = 0L
            while (sampling.get()) {
                peakManaged.accumulateAndGet(managedBytes(), ::maxOf)
                if (SystemClock.elapsedRealtime() >= nextPssSample) {
                    peakPss.accumulateAndGet(Debug.getPss() * 1024, ::maxOf)
                    nextPssSample = SystemClock.elapsedRealtime() + 250
                }
                SystemClock.sleep(5)
            }
        }
        try {
            val city = CityFiles.read(area) { name ->
                context.assets.open("cities/${area.id}/$name")
            }
            val indexes = listOf(TravelMode.CAR, TravelMode.MOTORBIKE).associateWith { RoadStartIndex(city.roads, it) }
            val friends = withOtherModes(city.roads, indexes, baseFriends, addedFriends)
            val start = SystemClock.elapsedRealtimeNanos()
            val replay = SearchReplay.record(city, friends, VenueCategory.entries.toSet())
            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - start) / NANOS_PER_MILLISECOND
            peakManaged.accumulateAndGet(managedBytes(), ::maxOf)
            val nativeDelta = (Debug.getNativeHeapAllocatedSize() - initialNative).coerceAtLeast(0)
            val engineBytes = peakManaged.get() - initialManaged + nativeDelta
            val geometryStart = SystemClock.elapsedRealtimeNanos()
            val geometry = buildReplayBuckets(ReplayDisplay(replay, city.roads)) {}
            val geometryMs = (SystemClock.elapsedRealtimeNanos() - geometryStart) / NANOS_PER_MILLISECOND
            val geometryChars = geometry?.length?.toLong() ?: 0L
            peakPss.accumulateAndGet(Debug.getPss() * 1024, ::maxOf)
            val evidence = "replay area=${area.id} friends=${friends.size} preparationMs=$elapsedMs " +
                "events=${replay.events.size} engineBytes=$engineBytes indexes=${indexes.size} " +
                "geometryMs=$geometryMs geometryChars=$geometryChars peakPssBytes=${peakPss.get()}"
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$evidence\n") })
            Log.i("MeetPointPerformance", evidence)
            assertTrue(evidence, replay.events.size.toLong() == replay.result.checkedEdges)
            assertTrue(evidence, engineBytes <= 150_000_000)
        } finally {
            sampling.set(false)
            sampler.join()
        }
    }

    private fun measure(
        area: City,
        friends: List<Origin>,
        category: VenueCategory? = null,
        withStartIndexes: Boolean = false,
        searchBudgetMs: Long = 1_000,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val assetDirectory = "cities/${area.id}"
        val assetBytes = ZipFile(context.applicationInfo.sourceDir).use { apk ->
            listOf("roads.bin", "venues.bin", "places.bin").sumOf { name ->
                checkNotNull(apk.getEntry("assets/$assetDirectory/$name")).size
            }
        }
        Runtime.getRuntime().gc()
        val initialManaged = managedBytes()
        val initialNative = Debug.getNativeHeapAllocatedSize()
        val peakManaged = AtomicLong(initialManaged)
        val sampling = AtomicBoolean(true)
        val sampler = thread(name = "engine-memory-sample", isDaemon = true) {
            while (sampling.get()) {
                peakManaged.accumulateAndGet(managedBytes(), ::maxOf)
                SystemClock.sleep(5)
            }
        }
        try {
            var assetReadNanos = 0L
            val partLoadNanos = linkedMapOf<String, Long>()
            val loadStart = SystemClock.elapsedRealtimeNanos()
            val city = CityFiles.read(area) { name ->
                val partStart = SystemClock.elapsedRealtimeNanos()
                val asset = context.assets.open("$assetDirectory/$name")
                object : FilterInputStream(asset) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        val start = SystemClock.elapsedRealtimeNanos()
                        return try {
                            super.read(buffer, offset, length)
                        } finally {
                            assetReadNanos += SystemClock.elapsedRealtimeNanos() - start
                        }
                    }

                    override fun close() {
                        super.close()
                        partLoadNanos[name] = SystemClock.elapsedRealtimeNanos() - partStart
                    }
                }
            }
            val loadMs = (SystemClock.elapsedRealtimeNanos() - loadStart) / NANOS_PER_MILLISECOND
            peakManaged.accumulateAndGet(managedBytes(), ::maxOf)
            val loadedNative = Debug.getNativeHeapAllocatedSize()
            val startIndexes = if (withStartIndexes) {
                listOf(TravelMode.CAR, TravelMode.MOTORBIKE).map { RoadStartIndex(city.roads, it) }
            } else {
                emptyList()
            }
            peakManaged.accumulateAndGet(managedBytes(), ::maxOf)

            val searchStart = SystemClock.elapsedRealtimeNanos()
            val result = if (category == null) {
                FairSearch.rank(city, friends)
            } else {
                FairSearch.rank(city, friends, categories = setOf(category))
            }
            val searchMs = (SystemClock.elapsedRealtimeNanos() - searchStart) / NANOS_PER_MILLISECOND
            peakManaged.accumulateAndGet(managedBytes(), ::maxOf)
            val nativeDelta = (maxOf(loadedNative, Debug.getNativeHeapAllocatedSize()) - initialNative)
                .coerceAtLeast(0)
            val engineBytes = peakManaged.get() - initialManaged + nativeDelta
            val winner = result.venues.firstOrNull()
            val alternatives = result.venues.drop(1)
            val partLoadMs = partLoadNanos.entries.joinToString(",") { (name, nanos) ->
                "$name:${nanos / NANOS_PER_MILLISECOND}"
            }
            val evidence = "area=${area.id} category=${category ?: "ALL"} assetsBytes=$assetBytes " +
                "cityLoadMs=$loadMs friends=${friends.size} searchMs=$searchMs startIndexes=${startIndexes.size} " +
                "assetReadMs=${assetReadNanos / NANOS_PER_MILLISECOND} partLoadMs=$partLoadMs " +
                "incrementalEngineBytes=$engineBytes " +
                "checkedEdges=${result.checkedEdges} winner=${winner?.venue?.name} alternatives=${alternatives.size}"
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$evidence\n") })
            Log.i("MeetPointPerformance", evidence)
            assertTrue(evidence, result.anyJointlyReachableVenue)
            val center = checkNotNull(winner) { evidence }.venue.point
            assertTrue(evidence, alternatives.size <= 4)
            assertTrue(evidence, alternatives.all { center.metresTo(it.venue.point) < 1_000.0 })
            assertTrue(evidence, category == null || result.venues.all { it.venue.category == category })
            assertTrue(evidence, loadMs <= 2_000)
            assertTrue(evidence, searchMs <= searchBudgetMs)
            assertTrue(evidence, engineBytes <= 150_000_000)
        } finally {
            sampling.set(false)
            sampler.join()
        }
    }

    private fun managedBytes(): Long = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }

    private companion object {
        const val NANOS_PER_MILLISECOND = 1_000_000.0
        val bandungFriends = listOf(
            Origin(1_592, TravelMode.MOTORBIKE), Origin(186_076, TravelMode.CAR),
            Origin(169_258, TravelMode.MOTORBIKE), Origin(25_159, TravelMode.CAR),
        )
        val jabodetabekFriends = listOf(
            Origin(786_967, TravelMode.CAR), Origin(543_091, TravelMode.MOTORBIKE),
            Origin(551_647, TravelMode.CAR), Origin(324_823, TravelMode.MOTORBIKE),
        )
    }
}

@RunWith(AndroidJUnit4::class)
class ReplayTapPerformanceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bandungTapFourFriends() = measureTap(City.BANDUNG, bandungStarts)

    @Test
    fun bandungTapSixFriends() = measureTap(City.BANDUNG, plusOtherModes(bandungStarts))

    @Test
    fun jabodetabekTapFourFriends() = measureTap(City.JABODETABEK, jabodetabekStarts)

    @Test
    fun jabodetabekTapSixFriends() = measureTap(City.JABODETABEK, plusOtherModes(jabodetabekStarts))

    /** Repeats the first two starts with the other mode, like the replay benchmark's six-friend runs. */
    private fun plusOtherModes(starts: List<Pair<PointE6, TravelMode>>) = starts + starts.take(2).map { (point, mode) ->
        point to if (mode == TravelMode.CAR) TravelMode.MOTORBIKE else TravelMode.CAR
    }

    /**
     * Drives the real screen, `AppContainer` and map, then times the Visualize button from the tap to the first
     * frame with a revealed road, to the frame with every bucket revealed (the winner pulse starts next), and to
     * the end of playback.
     */
    private fun measureTap(area: City, starts: List<Pair<PointE6, TravelMode>>) {
        useLocalMapboxStyle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val peakPss = AtomicLong(Debug.getPss() * 1024)
        val sampling = AtomicBoolean(true)
        val sampler = thread(name = "tap-memory-sample", isDaemon = true) {
            while (sampling.get()) {
                peakPss.accumulateAndGet(Debug.getPss() * 1024, ::maxOf)
                SystemClock.sleep(250)
            }
        }
        val root = AtomicReference<View>()
        val map = AtomicReference<MapboxMap>()
        var frames: Cancelable? = null
        // Nothing clears a view model built by hand, so the finally block stops its work like onCleared would;
        // otherwise the next test loads a second city while this one is still referenced.
        val model = MeetupViewModel(AppContainer(instrumentation.targetContext))
        try {
            compose.setContent {
                val host = LocalView.current
                SideEffect { root.set(host.rootView) }
                MeetPointTheme {
                    MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { scene, tap, select ->
                        MeetupMap(
                            scene, tap, select, styleUrl = "",
                            onReplayFailed = model::replayFailed, onReplayFinished = model::replayFinished,
                        )
                    })
                }
            }
            compose.runOnIdle { model.selectArea(area) }
            starts.forEachIndexed { index, (point, mode) ->
                compose.runOnIdle {
                    model.openAddFriend()
                    model.setName("Friend ${index + 1}")
                    model.setMode(mode)
                    model.tapMap(point)
                    model.addFriend()
                }
                compose.waitUntil(60_000) { (model.state.value as? MeetupState.Friends)?.friends?.size == index + 1 }
            }
            val rankStart = SystemClock.elapsedRealtime()
            compose.runOnIdle { model.showResults() }
            compose.waitUntil(60_000) { (model.state.value as? MeetupState.Results)?.busy == false }
            val rankMs = SystemClock.elapsedRealtime() - rankStart
            compose.waitUntil(60_000) { (model.state.value as? MeetupState.Results)?.routes != null }
            val routesMs = SystemClock.elapsedRealtime() - rankStart - rankMs
            compose.waitUntil(30_000) {
                compose.runOnUiThread {
                    findMap(root.get())?.mapboxMap?.let(map::set)
                    map.get()?.style != null
                }
            }

            val layerIds = (0 until REPLAY_BUCKETS).map { "$REPLAY_LAYER-$it" }
            val mapBounds = compose.onNodeWithTag("meetup-map").fetchSemanticsNode().boundsInRoot
            val backBottom = compose.onNodeWithContentDescription(instrumentation.targetContext.getString(R.string.back))
                .fetchSemanticsNode().boundsInRoot.bottom
            val panelTop = compose.onNodeWithTag("results-panel-toggle").fetchSemanticsNode().boundsInRoot.top
            val exposedMap = RectF(0f, backBottom - mapBounds.top, mapBounds.width, panelTop - mapBounds.top)
            check(!exposedMap.isEmpty) { "No exposed map area in ${area.id}" }
            val firstRoadAt = AtomicLong(-1)
            val allRoadsAt = AtomicLong(-1)
            compose.runOnUiThread {
                val loadedMap = map.get()
                var queryInFlight = false
                frames = loadedMap.subscribeRenderFrameFinished {
                    if (firstRoadAt.get() >= 0 && allRoadsAt.get() >= 0) return@subscribeRenderFrameFinished
                    val style = loadedMap.style ?: return@subscribeRenderFrameFinished
                    val revealed = layerIds.filter { (style.getLayer(it) as? LineLayer)?.lineOpacity == 1.0 }
                    val now = SystemClock.elapsedRealtime()
                    if (firstRoadAt.get() < 0 && revealed.isNotEmpty() && !queryInFlight) {
                        queryInFlight = true
                        loadedMap.queryFeatures(exposedMap, revealed) { roads ->
                            if (roads.isNotEmpty()) firstRoadAt.compareAndSet(-1, now)
                            queryInFlight = false
                        }
                    }
                    if (revealed.size == REPLAY_BUCKETS) allRoadsAt.compareAndSet(-1, now)
                }
            }
            var tapAt = -1L
            compose.onNodeWithTag("visualize-button").performSemanticsAction(SemanticsActions.OnClick) { click ->
                tapAt = SystemClock.elapsedRealtime()
                check(click()) { "Visualize click was rejected in ${area.id}" }
            }
            var spread: Boolean? = null
            compose.waitUntil(60_000) {
                val replay = (model.state.value as? MeetupState.Results)?.replay
                check(replay != ReplayState.Failed) { "Replay failed in ${area.id}" }
                if (replay is ReplayState.Playing) spread = replay.spread != null
                spread != null && replay == ReplayState.Off
            }
            val playbackMs = SystemClock.elapsedRealtime() - tapAt

            val results = model.state.value as MeetupState.Results
            val firstRoadMs = if (firstRoadAt.get() < 0) -1 else firstRoadAt.get() - tapAt
            val pulseStartMs = if (allRoadsAt.get() < 0) -1 else allRoadsAt.get() - tapAt
            val evidence = "tap area=${area.id} friends=${starts.size} nodes=${results.friends.map { it.origin.node }} " +
                "checkedRoads=${results.checkedRoads} spread=$spread rankMs=$rankMs routesMs=$routesMs " +
                "firstRoadMs=$firstRoadMs pulseStartMs=$pulseStartMs playbackMs=$playbackMs " +
                "peakPssBytes=${peakPss.get()}"
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$evidence\n") })
            Log.i("MeetPointPerformance", evidence)
            assertEquals(evidence, results.checkedRoads <= SPREAD_ROAD_LIMIT, spread)
            assertTrue(evidence, firstRoadMs in 0..5_000)
            assertTrue(evidence, pulseStartMs in firstRoadMs..playbackMs)
            assertTrue(evidence, peakPss.get() < 1_000_000_000)
        } finally {
            compose.runOnUiThread { frames?.cancel() }
            model.viewModelScope.cancel()
            sampling.set(false)
            sampler.join()
        }
    }

    private fun findMap(view: View?): MapView? {
        if (view is MapView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) findMap(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private companion object {
        // The coordinates of the engine benchmark nodes, so the tap tests snap friends through the real app.
        val bandungStarts = listOf(
            PointE6(-6_893_348, 107_609_567) to TravelMode.MOTORBIKE, PointE6(-6_912_625, 107_602_510) to TravelMode.CAR,
            PointE6(-6_925_382, 107_636_133) to TravelMode.MOTORBIKE, PointE6(-6_930_218, 107_586_548) to TravelMode.CAR,
        )
        val jabodetabekStarts = listOf(
            PointE6(-6_133_994, 106_813_665) to TravelMode.CAR, PointE6(-6_190_985, 106_767_567) to TravelMode.MOTORBIKE,
            PointE6(-6_289_200, 106_774_274) to TravelMode.CAR, PointE6(-6_265_087, 106_885_461) to TravelMode.MOTORBIKE,
        )
    }
}
