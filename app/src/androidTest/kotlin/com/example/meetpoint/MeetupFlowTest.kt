package com.example.meetpoint

import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.graphics.RectF
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.Routes
import com.example.meetpoint.engine.search.SearchResult
import com.example.meetpoint.engine.search.SearchReplay
import com.example.meetpoint.engine.search.TravelMode
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.thread
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MeetupFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun opacityRevealsRealTraceGeometry() {
        val source = FakeData()
        val graph = RoadGraph(
            intArrayOf(-6_900_000, -6_900_000), intArrayOf(107_600_000, 107_601_000),
            intArrayOf(0, 1, 1), intArrayOf(1), intArrayOf(100), intArrayOf(1), intArrayOf(1), intArrayOf(1),
            intArrayOf(0, 0), intArrayOf(), intArrayOf(),
        )
        val city = CityData(City.BANDUNG, graph, listOf(source.restaurant.venue.copy(node = 1)), emptyList())
        val replay = SearchReplay.record(city, listOf(Origin(0, TravelMode.CAR)), VenueCategory.entries.toSet())
        val geoJson = checkNotNull(buildReplayBuckets(ReplayDisplay(replay, graph)) {})
        val mapRef = AtomicReference<MapLibreMap>()
        val styleRef = AtomicReference<Style>()
        val viewRef = AtomicReference<MapView>()
        val idle = CountDownLatch(1)
        compose.setContent {
            AndroidView(
                factory = { context ->
                    MapLibre.getInstance(context.applicationContext)
                    MapView(context).apply {
                        viewRef.set(this)
                        onCreate(null)
                        onStart()
                        onResume()
                        getMapAsync { map ->
                            map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-6.9, 107.6005), 16.0))
                            map.setStyle(Style.Builder().fromJson("""{"version":8,"sources":{},"layers":[]}""")) { style ->
                                style.addSource(GeoJsonSource("spike-source", geoJson))
                                style.addLayer(
                                    LineLayer("spike-line", "spike-source")
                                        .withProperties(lineColor("#ff0000"), lineWidth(8f), lineOpacity(0f)),
                                )
                                addOnDidBecomeIdleListener { idle.countDown() }
                                mapRef.set(map)
                                styleRef.set(style)
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            DisposableEffect(Unit) {
                onDispose {
                    viewRef.get()?.apply { onPause(); onStop(); onDestroy() }
                }
            }
        }
        compose.waitUntil(15_000) { styleRef.get() != null }
        fun rendered(): Int {
            var count = 0
            compose.runOnUiThread {
                val map = mapRef.get()
                val point = map.projection.toScreenLocation(LatLng(-6.9, 107.6005))
                count = map.queryRenderedFeatures(RectF(point.x - 10, point.y - 10, point.x + 10, point.y + 10), "spike-line").size
            }
            return count
        }
        // Let the transparent layer be laid out, then check it still reports nothing as drawn.
        assertTrue(idle.await(15, TimeUnit.SECONDS))
        assertEquals(0, rendered())
        compose.runOnUiThread { styleRef.get().getLayer("spike-line")?.setProperties(lineOpacity(1f)) }
        compose.waitUntil(15_000) { rendered() > 0 }
    }

    @Test
    fun wideMapRevealsShortRoadsBeforeShowingTheWinningRoute() = revealAtWideZoom(spread = true)

    @Test
    fun largeSearchAnimatesOnlyTheWinningRouteAtWideZoom() = revealAtWideZoom(spread = false)

    private fun revealAtWideZoom(spread: Boolean) {
        val edges = 60
        val latitude = -6_900_000
        val west = 107_600_000
        val step = 150
        val wideZoom = 10.0
        val center = LatLng(latitude / 1e6, (west + edges * step / 2) / 1e6)
        val graph = RoadGraph(
            IntArray(edges + 1) { latitude }, IntArray(edges + 1) { west + it * step },
            IntArray(edges + 2) { it.coerceAtMost(edges) }, IntArray(edges) { it + 1 },
            IntArray(edges) { 17 }, IntArray(edges) { 1 }, IntArray(edges) { 1 }, IntArray(edges) { 1 },
            IntArray(edges + 1), intArrayOf(), intArrayOf(),
        )
        val venue = Venue(1, "Cafe", VenueCategory.CAFE, graph.point(edges), edges)
        val city = CityData(City.BANDUNG, graph, listOf(venue), emptyList())
        val origin = Origin(0, TravelMode.CAR)
        val replay = SearchReplay.record(city, listOf(origin), setOf(VenueCategory.CAFE))
        val routes = RouteDisplay(Routes.fastest(city, listOf(origin), edges), listOf(origin), graph)
        val playback = mutableStateOf<ReplayState.Playing?>(null)
        val root = AtomicReference<View>()
        val map = AtomicReference<MapLibreMap>()
        compose.setContent {
            val host = LocalView.current
            SideEffect { root.set(host.rootView) }
            MeetPointTheme {
                MeetupMap(
                    MapScene(
                        City.BANDUNG, venues = listOf(venue), playback = playback.value, routes = routes,
                        friends = listOf(MeetupFriend("Dewi", StartPoint(null, graph.point(0)), origin)),
                    ), {}, {},
                    styleUrl = "",
                    onReplayFinished = { if (playback.value === it) playback.value = null },
                )
            }
        }
        compose.waitUntil(15_000) {
            compose.runOnUiThread { findMap(root.get())?.getMapAsync { map.set(it) } }
            map.get() != null
        }
        // The route is drawn as soon as the style is ready, without any replay layers.
        compose.waitUntil(15_000) {
            var drawn = false
            compose.runOnUiThread {
                val style = map.get().style ?: return@runOnUiThread
                assertTrue(replayLayerIds().none { style.getLayer(it) != null })
                drawn = style.getLayer(WINNING_ROUTES_LAYER) != null
            }
            drawn
        }
        val renderedBuckets = mutableSetOf<Int>()
        compose.runOnUiThread {
            map.get().moveCamera(CameraUpdateFactory.newLatLngZoom(center, wideZoom))
            playback.value = ReplayState.Playing(if (spread) ReplayDisplay(replay, graph) else null)
        }
        compose.waitUntil(30_000) {
            var routesOnly = false
            compose.runOnUiThread {
                val loaded = map.get()
                val style = loaded.style ?: return@runOnUiThread
                val point = loaded.projection.toScreenLocation(center)
                val extent = RectF(point.x - 30, point.y - 10, point.x + 30, point.y + 10)
                val layers = replayLayerIds().filter { style.getLayer(it) != null }
                if (layers.isNotEmpty()) {
                    assertNull("Static routes stay hidden during playback", style.getLayer(WINNING_ROUTES_LAYER))
                    assertEquals(wideZoom, loaded.cameraPosition.zoom, 0.01)
                    loaded.queryRenderedFeatures(extent, *layers.toTypedArray()).forEach {
                        renderedBuckets.add(it.getNumberProperty("t").toInt())
                    }
                }
                routesOnly = renderedBuckets.isNotEmpty() && style.getSource(REPLAY_SOURCE) == null && layers.isEmpty() &&
                    loaded.queryRenderedFeatures(extent, WINNING_ROUTES_LAYER).any {
                        it.getNumberProperty("friend").toInt() == 0
                    }
            }
            routesOnly
        }
        assertTrue("Expected multiple rendered replay buckets before the final route, got $renderedBuckets", renderedBuckets.size > 1)
        compose.runOnUiThread { assertEquals(wideZoom, map.get().cameraPosition.zoom, 0.01) }
    }

    @Test
    fun friendNamesSitAboveTheirDotsOnTheRealMap() {
        val start = PointE6(-6_900_000, 107_600_000)
        val friends = listOf("Dewi", "Rafi").mapIndexed { index, name ->
            val point = start.copy(longitude = start.longitude + index * 3_000)
            MeetupFriend(name, StartPoint(null, point), Origin(0, TravelMode.CAR))
        }
        val root = AtomicReference<View>()
        val map = AtomicReference<MapLibreMap>()
        compose.setContent {
            val host = LocalView.current
            SideEffect { root.set(host.rootView) }
            MeetPointTheme { MeetupMap(MapScene(City.BANDUNG, friends = friends), {}, {}) }
        }
        compose.waitUntil(20_000) {
            compose.runOnUiThread { findMap(root.get())?.getMapAsync { map.set(it) } }
            map.get() != null
        }
        compose.waitUntil(30_000) {
            var labelled = false
            compose.runOnUiThread {
                val loaded = map.get()
                if (loaded.style?.getLayer(FRIEND_NAMES_LAYER) == null) return@runOnUiThread
                loaded.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-6.9, 107.6015), 14.0))
                val view = findMap(root.get())!!
                val names = loaded.queryRenderedFeatures(
                    RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()), FRIEND_NAMES_LAYER,
                ).map { it.getStringProperty("name") }.toSet()
                labelled = names == setOf("Dewi", "Rafi")
            }
            labelled
        }
    }

    @Test
    fun replayGeometryOutOfMemoryReportsFailureWithoutCrashing() {
        val graph = RoadGraph(
            intArrayOf(-6_900_000, -6_900_000), intArrayOf(107_600_000, 107_601_000),
            intArrayOf(0, 1, 1), intArrayOf(1), intArrayOf(100), intArrayOf(1), intArrayOf(1), intArrayOf(1),
            intArrayOf(0, 0), intArrayOf(), intArrayOf(),
        )
        val venue = Venue(1, "Cafe", VenueCategory.CAFE, PointE6(-6_900_000, 107_601_000), 1)
        val city = CityData(City.BANDUNG, graph, listOf(venue), emptyList())
        val display = ReplayDisplay(SearchReplay.record(city, listOf(Origin(0, TravelMode.CAR)), setOf(VenueCategory.CAFE)), graph)
        val playing = ReplayState.Playing(display)
        val failed = AtomicReference<ReplayState.Playing>()
        compose.setContent {
            MeetPointTheme {
                MeetupMap(
                    MapScene(City.BANDUNG, venues = listOf(venue), playback = playing), {}, {},
                    onReplayFailed = { failed.set(it) },
                    buildBuckets = { _, _ -> throw OutOfMemoryError("replay geometry") },
                )
            }
        }
        compose.waitUntil(30_000) { failed.get() != null }
        assertTrue(failed.get() === playing)
        compose.onNodeWithTag("meetup-map").assertIsDisplayed()
    }

    @Test
    fun sixFriendJabodetabekReplayRendersOnRealMap() {
        val origins = listOf(
            Origin(786_967, TravelMode.CAR), Origin(543_091, TravelMode.MOTORBIKE),
            Origin(551_647, TravelMode.CAR), Origin(324_823, TravelMode.MOTORBIKE),
            Origin(786_967, TravelMode.MOTORBIKE), Origin(543_091, TravelMode.CAR),
        )
        val sample = AtomicBoolean(true)
        val peakPss = AtomicLong(Debug.getPss() * 1024)
        val sampler = thread(name = "replay-map-memory", isDaemon = true) {
            while (sample.get()) {
                peakPss.accumulateAndGet(Debug.getPss() * 1024, ::maxOf)
                SystemClock.sleep(250)
            }
        }
        try {
            val display = runBlocking {
                withTimeout(60_000) { AppContainer(context).replay(City.JABODETABEK, origins, VenueCategory.entries.toSet()) }
            }
            val winner = display.replay.result.venues.first().venue
            val routes = runBlocking {
                withTimeout(60_000) { AppContainer(context).routes(City.JABODETABEK, origins, winner) }
            }
            // A route that only repeats an earlier friend's roads keeps that friend's color, so it has no lines.
            val routeFriends = Regex("\"friend\":(\\d+)").findAll(checkNotNull(buildRouteBuckets(routes) {}))
                .map { it.groupValues[1].toInt() }.toSet()
            val root = AtomicReference<View>()
            val map = AtomicReference<MapLibreMap>()
            val geometryMs = AtomicLong(-1)
            val geometryAt = AtomicLong(-1)
            val stages = LongArray(3) { -1 } // style loaded, all layers installed, first replay frame
            val stagePss = LongArray(3)
            var clockAtFirstFrame = -2
            val started = SystemClock.elapsedRealtime()
            val activeReplay = mutableStateOf<ReplayState.Playing?>(ReplayState.Playing(display))
            val friends = origins.mapIndexed { index, origin ->
                MeetupFriend("Friend ${index + 1}", StartPoint(null, display.roads.point(origin.node)), origin)
            }
            compose.setContent {
                val host = LocalView.current
                SideEffect { root.set(host.rootView) }
                MeetPointTheme {
                    MeetupMap(
                        MapScene(
                            City.JABODETABEK, venues = display.replay.result.venues.map { it.venue },
                            playback = activeReplay.value, routes = routes, friends = friends,
                        ),
                        {}, {},
                        buildBuckets = { replay, checkpoint ->
                            val begin = SystemClock.elapsedRealtime()
                            buildReplayBuckets(replay, checkpoint).also {
                                geometryMs.set(SystemClock.elapsedRealtime() - begin)
                                geometryAt.set(SystemClock.elapsedRealtime() - started)
                            }
                        },
                        onReplayFinished = { activeReplay.value = null },
                    )
                }
            }
            compose.waitUntil(20_000) {
                compose.runOnUiThread { findMap(root.get())?.getMapAsync { map.set(it) } }
                map.get() != null
            }
            fun mark(stage: Int) {
                if (stages[stage] < 0) {
                    stages[stage] = SystemClock.elapsedRealtime() - started
                    stagePss[stage] = peakPss.get()
                }
            }
            val layerIds = replayLayerIds()
            fun revealed(style: Style) = layerIds.count { (style.getLayer(it) as? LineLayer)?.lineOpacity?.value == 1f }
            val revealedAtFrames = mutableSetOf<Int>() // touched on the main thread only
            var frames: MapView.OnDidFinishRenderingFrameListener? = null
            try {
                compose.waitUntil(90_000) {
                    var rendered = false
                    compose.runOnUiThread {
                        val loaded = map.get()
                        val style = loaded.style
                        val view = findMap(root.get())
                        if (style != null) mark(0)
                        if (style != null && view != null && layerIds.all { style.getLayer(it) != null }) {
                            mark(1)
                            if (frames == null) {
                                frames = MapView.OnDidFinishRenderingFrameListener { _, _, _ ->
                                    val count = loaded.style?.let(::revealed) ?: 0
                                    if (count > 0) {
                                        if (stages[2] < 0) clockAtFirstFrame = count - 1
                                        mark(2)
                                        revealedAtFrames.add(count)
                                    }
                                }.also(view::addOnDidFinishRenderingFrameListener)
                            }
                        }
                        if (view != null && style?.getLayer(WINNING_ROUTES_LAYER) != null) {
                            val visibleFriends = loaded.queryRenderedFeatures(
                                RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()), WINNING_ROUTES_LAYER,
                            ).map { it.getNumberProperty("friend").toInt() }.toSet()
                            rendered = visibleFriends == routeFriends && style.getSource(REPLAY_SOURCE) == null
                        }
                    }
                    rendered
                }
            } finally {
                compose.runOnUiThread { frames?.let { findMap(root.get())?.removeOnDidFinishRenderingFrameListener(it) } }
            }
            var framesDuringReveal = 0
            compose.runOnUiThread { framesDuringReveal = revealedAtFrames.count { it < REPLAY_BUCKETS } }
            Log.i(
                "MeetPointPerformance",
                "replay map area=jabodetabek friends=6 renderMs=${SystemClock.elapsedRealtime() - started} peakPssBytes=${peakPss.get()} " +
                    "styleAtMs=${stages[0]} geometryMs=${geometryMs.get()} geometryDoneAtMs=${geometryAt.get()} " +
                    "layersAtMs=${stages[1]} firstFrameAtMs=${stages[2]} clockAtFirstFrame=$clockAtFirstFrame " +
                    "revealStepsDrawn=$framesDuringReveal " +
                    "peakPssAtStyle=${stagePss[0]} peakPssAtLayers=${stagePss[1]} peakPssAtFirstFrame=${stagePss[2]}",
            )
            assertTrue("reveal must still be running at the first frame: $clockAtFirstFrame", clockAtFirstFrame in 0 until REPLAY_BUCKETS / 2)
            assertTrue("reveal steps drawn: $framesDuringReveal", framesDuringReveal >= REPLAY_BUCKETS / 2)
        } finally {
            sample.set(false)
            sampler.join()
        }
    }

    @Test
    fun cancellingReplayReleasesRealCityLock() = runBlocking {
        val container = AppContainer(context)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val replay = async(Dispatchers.Default) {
            container.replayAtCheckpoint(
                City.BANDUNG, listOf(Origin(1_592, TravelMode.MOTORBIKE)), VenueCategory.entries.toSet(),
            ) {
                entered.countDown()
                release.await(15, TimeUnit.SECONDS)
            }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { entered.await(15, TimeUnit.SECONDS) })
            replay.cancel()
        } finally {
            release.countDown()
        }
        withTimeout(10_000) { replay.join() }
        val lookup = withTimeout(10_000) { container.lookup(City.BANDUNG, "Stasiun Bandung") }
        assertTrue(lookup.options.isNotEmpty())
    }

    @Test
    fun visualizeButtonKeepsItsSizeShowsNoLegendAndCanReplay() {
        val source = FakeData()
        val replayGate = CompletableDeferred<Unit>()
        source.replayGate = replayGate
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> })
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            for (name in listOf("Dewi", "Rafi")) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start)
                model.addFriend()
            }
            model.showResults()
        }
        val button = compose.onNodeWithTag("visualize-button").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
        val idleBounds = button.fetchSemanticsNode().boundsInRoot
        val backBounds = compose.onNodeWithContentDescription(context.getString(R.string.back))
            .fetchSemanticsNode().boundsInRoot
        assertTrue(backBounds.right <= idleBounds.left)
        assertTrue(idleBounds.bottom <= top("results-panel-toggle"))
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.routes != null }
        compose.runOnIdle { assertTrue((model.state.value as MeetupState.Results).replay is ReplayState.Off) }
        button.performClick()
        compose.onNodeWithText(context.getString(R.string.preparing_replay)).assertIsDisplayed()
        button.assertIsNotEnabled()
        assertEquals(idleBounds, button.fetchSemanticsNode().boundsInRoot)
        replayGate.complete(Unit)
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.replay is ReplayState.Playing }
        compose.onNodeWithText(context.getString(R.string.preparing_replay)).assertDoesNotExist()
        compose.onNodeWithText("Dewi").assertDoesNotExist()
        compose.onNodeWithText("Rafi").assertDoesNotExist()
        assertEquals(idleBounds, button.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            model.replayFinished((model.state.value as MeetupState.Results).replay as ReplayState.Playing)
        }
        compose.onNode(hasText("All at once:", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("One by one:", substring = true)).assertDoesNotExist()
        assertEquals(idleBounds, button.fetchSemanticsNode().boundsInRoot)
        button.performClick()
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.replay is ReplayState.Playing }
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("venue-5").assertIsDisplayed()
    }

    @Test
    fun addsFriendsAndShowsEstimatedEtas() {
        val source = FakeData()
        var directions: PointE6? = null
        var mapMounts = 0
        var mapAttachments = 0
        val model = MeetupViewModel(source)
        val sceneRef = AtomicReference<MapScene>()
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(
                    model,
                    requestLocation = model::locationDenied,
                    openDirections = { directions = it },
                    mapContent = { scene, tapMap, selectVenue ->
                        SideEffect { sceneRef.set(scene) }
                        DisposableEffect(Unit) {
                            mapMounts++
                            onDispose { }
                        }
                        // Keep fake map pins in the visible strip above the expanded panel.
                        Column(
                            Modifier.fillMaxSize().padding(top = 88.dp).testTag("test-map"),
                            verticalArrangement = Arrangement.Top,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AndroidView(
                                factory = { context ->
                                    object : View(context) {
                                        override fun onAttachedToWindow() {
                                            super.onAttachedToWindow()
                                            mapAttachments++
                                        }
                                    }
                                },
                                modifier = Modifier.size(1.dp),
                            )
                            if (scene.venues.isEmpty()) {
                                TextButton(onClick = { tapMap(source.start) }, modifier = Modifier.testTag("map-tap")) {
                                    Text("Test start")
                                }
                            } else {
                                Text(scene.venues.first().id.toString(), Modifier.testTag("map-winner"))
                                scene.venues.forEach { venue ->
                                    TextButton(
                                        onClick = { selectVenue(venue.id) },
                                        modifier = Modifier.testTag("pin-${venue.id}"),
                                    ) { Text(venue.name) }
                                }
                            }
                        }
                    },
                )
            }
        }
        compose.onNodeWithTag("city-bandung").performClick()
        for (name in listOf("Dewi", "Rafi")) {
            compose.onNodeWithTag("open-add-friend").performClick()
            compose.onNodeWithTag("friend-name").performTextInput(name)
            compose.onNodeWithTag("map-tap").performClick()
            compose.onNodeWithTag("save-friend").performClick()
            compose.waitForIdle()
        }
        compose.runOnIdle { assertEquals(listOf(source.start, source.start), sceneRef.get().friends.map { it.start.point }) }
        compose.onNodeWithTag("compare-venues").performClick()
        compose.onNodeWithTag("venue-5").assertDoesNotExist()
        val bar = hasAnyAncestor(hasTestTag("results-panel-toggle"))
        val barName = compose.onNode(hasText("Warung") and bar, useUnmergedTree = true)
        val barStreet = compose.onNode(hasText("Jalan Braga") and bar, useUnmergedTree = true)
        assertTrue(barName.fetchSemanticsNode().boundsInRoot.top < barStreet.fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithTag("results-panel-toggle").performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertEquals("Map mounts across screen transitions", 1, mapMounts)
            assertEquals("Native map attachments across screen transitions", 1, mapAttachments)
            assertEquals(listOf(source.start, source.start), sceneRef.get().friends.map { it.start.point })
        }

        // The engine ranks venue 5 first even though its longest trip is longer: the UI must not re-sort.
        compose.onNodeWithTag("venue-5").assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        compose.onNodeWithTag("map-winner").assertTextEquals("5")
        assertTrue(top("venue-5") < top("venue-2"))
        assertCard(5, "Warung", dewi = 121, rafi = 2, warning = true)
        assertCard(2, "Kedai", dewi = 6, rafi = 2, warning = false)
        assertTrue(
            inCard(5, "Warung").fetchSemanticsNode().boundsInRoot.top <
                inCard(5, "Jalan Braga").fetchSemanticsNode().boundsInRoot.top,
        )
        inCard(2, "Jalan Braga").assertDoesNotExist()

        compose.onNodeWithTag("pin-2").performClick()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("map-winner").assertTextEquals("5")
        compose.onNodeWithTag("venue-5").performClick()
        compose.onNodeWithTag("venue-5").assertIsSelected()
        compose.onNodeWithTag("pin-2").performClick()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }

        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        compose.onNodeWithTag("venue-5").assertDoesNotExist()
        compose.onNodeWithTag("pin-5").assertDoesNotExist()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("map-winner").assertTextEquals("2")
    }

    @Test
    fun cardsStayUsableWhenMapFailsToLoad() {
        val source = FakeData()
        var directions: PointE6? = null
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(
                    model,
                    requestLocation = model::locationDenied,
                    openDirections = { directions = it },
                    mapContent = { scene, tapMap, selectVenue ->
                        MeetupMap(
                            scene, tapMap, selectVenue, styleUrl = "https://127.0.0.1:9/style.json",
                            onReplayFailed = model::replayFailed,
                            buildBuckets = { _, _ -> """{"type":"FeatureCollection","features":[]}""" },
                        )
                    },
                )
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            for (name in listOf("Dewi", "Rafi")) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start)
                model.addFriend()
            }
            model.showResults()
        }
        val unavailable = context.getString(R.string.map_unavailable)
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTextCount(unavailable) > 0
        }
        compose.onNodeWithText(unavailable).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.map_attribution)).assertIsDisplayed()
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("venue-2").performClick()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        compose.onNodeWithTag("venue-5").assertDoesNotExist()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("visualize-button").performClick()
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.replay == ReplayState.Failed }
        compose.onNodeWithText(context.getString(R.string.replay_failed)).assertIsDisplayed()
        compose.onNodeWithTag("venue-2").assertIsSelected()
    }

    @Test
    fun overlappingRealMapPinsCanEachSelectTheirVenue() {
        val point = PointE6(-6_900_000, 107_600_000)
        val venues = (1L..5L).map { Venue(it, "Venue $it", VenueCategory.CAFE, point, 0) }
        val selected = mutableStateOf<Long?>(null)
        compose.setContent {
            MeetPointTheme {
                MeetupMap(MapScene(City.BANDUNG, venues = venues), tapMap = {}, selectVenue = { selected.value = it })
            }
        }
        compose.waitUntil(30_000) { compose.onAllNodesWithTextCount(context.getString(R.string.map_loading)) == 0 }
        val gap = 32f * context.resources.displayMetrics.density
        val positions = spreadMapPins(List(5) { MapPinPosition(0f, 0f) }, gap)
        for ((index, position) in positions.withIndex()) {
            compose.onNodeWithTag("meetup-map").performTouchInput {
                click(Offset(center.x + position.x, center.y + position.y))
            }
            compose.waitUntil(5_000) { selected.value == venues[index].id }
        }
    }

    @Test
    fun realMapPinSelectsCardAndDirectionsUseOriginalVenue() {
        val source = FakeData()
        val streetGate = CompletableDeferred<Unit>()
        source.streetGate = streetGate
        val model = MeetupViewModel(source)
        var directions: PointE6? = null
        val root = AtomicReference<View>()
        val map = AtomicReference<MapLibreMap>()
        compose.setContent {
            val view = LocalView.current
            SideEffect { root.set(view.rootView) }
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = { directions = it })
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            for ((index, name) in listOf("Dewi", "Rafi").withIndex()) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start.copy(latitude = source.start.latitude + index * 40_000))
                model.addFriend()
            }
        }
        compose.waitUntil(20_000) {
            compose.runOnUiThread { findMap(root.get())?.getMapAsync { map.set(it) } }
            map.get() != null
        }
        compose.waitUntil(20_000) {
            var markers = 0
            compose.runOnUiThread {
                val view = findMap(root.get())!!
                if (map.get().style?.getLayer(FRIENDS_LAYER) != null) {
                    markers = map.get().queryRenderedFeatures(
                        RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()), FRIENDS_LAYER,
                    ).map { it.getNumberProperty("friend").toInt() }.toSet().size
                }
            }
            markers == 2
        }
        compose.onNodeWithTag("compare-venues").performClick()
        val mapNode = compose.onNodeWithTag("meetup-map")
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.busy == false }
        val mapBounds = mapNode.fetchSemanticsNode().boundsInRoot
        val backBottom = compose.onNodeWithContentDescription(context.getString(R.string.back))
            .fetchSemanticsNode().boundsInRoot.bottom
        fun waitForWinner(id: Long) {
            val exposed = RectF(0f, backBottom - mapBounds.top, mapBounds.width, top("results-panel-toggle") - mapBounds.top)
            compose.waitUntil(10_000) {
                var visible = false
                compose.runOnUiThread {
                    visible = map.get().queryRenderedFeatures(exposed, "meetup-center").any {
                        it.getStringProperty("id") == id.toString()
                    }
                }
                visible
            }
        }
        val visibleMap = RectF(0f, backBottom - mapBounds.top, mapBounds.width, top("results-panel-toggle") - mapBounds.top)
        var pin: Offset? = null
        compose.waitUntil(20_000) {
            compose.runOnUiThread {
                val loaded = map.get()
                val friends = loaded.queryRenderedFeatures(visibleMap, FRIENDS_LAYER)
                    .map { it.getNumberProperty("friend").toInt() }.toSet()
                val winner = loaded.queryRenderedFeatures(visibleMap, "meetup-center").any {
                    it.getStringProperty("id") == source.restaurant.venue.id.toString()
                }
                if (friends == setOf(0, 1) && winner) {
                    val cafe = loaded.queryRenderedFeatures(visibleMap, "meetup-alternatives")
                        .firstOrNull { it.getStringProperty("id") == source.cafe.venue.id.toString() }
                    val point = cafe?.geometry() as? Point
                    if (point != null) {
                        val pixel = loaded.projection.toScreenLocation(LatLng(point.latitude(), point.longitude()))
                        pin = Offset(pixel.x, pixel.y)
                    }
                }
            }
            pin != null
        }
        mapNode.performTouchInput { click(checkNotNull(pin)) }
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.selectedId == source.cafe.venue.id }
        compose.runOnIdle {
            map.get().moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-6.9, 107.6), 10.0))
            streetGate.complete(Unit)
        }
        compose.onNodeWithText("Jalan Braga").assertIsDisplayed()
        compose.runOnIdle { assertEquals(10.0, map.get().cameraPosition.zoom, 0.01) }

        compose.onNodeWithTag("results-panel-toggle").performClick()
        waitForWinner(source.restaurant.venue.id)
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }

        compose.runOnIdle { map.get().moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-6.95, 107.75), 14.0)) }
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        waitForWinner(source.cafe.venue.id)
    }

    @Test
    fun categoryChangeFitsWinnerAboveTheResizedPanel() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        val root = AtomicReference<View>()
        val map = AtomicReference<MapLibreMap>()
        compose.setContent {
            val view = LocalView.current
            SideEffect { root.set(view.rootView) }
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { scene, tap, select ->
                    MeetupMap(scene, tap, select, styleUrl = "")
                })
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            for (name in listOf("Dewi", "Rafi")) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start)
                model.addFriend()
            }
            model.showResults()
        }
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-MALL").performClick()
        compose.onNodeWithTag("venue-5").assertDoesNotExist()
        compose.waitUntil(15_000) {
            compose.runOnUiThread { findMap(root.get())?.getMapAsync { map.set(it) } }
            map.get() != null
        }
        compose.runOnIdle { map.get().moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-6.95, 107.75), 14.0)) }
        val emptyPanelTop = top("results-panel-toggle")
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-all").performClick()
        val panelTop = top("results-panel-toggle")
        assertTrue(panelTop < emptyPanelTop)
        val mapTop = top("meetup-map")
        val backBottom = compose.onNodeWithContentDescription(context.getString(R.string.back))
            .fetchSemanticsNode().boundsInRoot.bottom
        compose.waitUntil(10_000) {
            var visible = false
            compose.runOnUiThread {
                val winner = map.get().projection.toScreenLocation(LatLng(-6.9, 107.6))
                visible = winner.y in (backBottom - mapTop)..(panelTop - mapTop)
            }
            visible
        }
    }

    @Test
    fun backOffersToKeepOrDiscardFriendChanges() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> })
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            model.openAddFriend()
            model.setName("Dewi")
            model.tapMap(source.start)
        }
        compose.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
        compose.onNodeWithText(context.getString(R.string.discard_draft_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.keep_editing)).performClick()
        compose.runOnIdle { assertEquals("Dewi", (model.state.value as MeetupState.Draft).name) }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText(context.getString(R.string.discard_draft_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.discard_draft)).performClick()
        compose.onNodeWithTag("open-add-friend").assertIsDisplayed()
        compose.runOnIdle { assertTrue((model.state.value as MeetupState.Friends).friends.isEmpty()) }
    }

    @Test
    fun iconBackButtonsAreLabelledAndReturn() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> })
            }
        }
        val back = compose.onNodeWithContentDescription(context.getString(R.string.back))
        compose.onNodeWithTag("city-bandung").performClick()
        compose.onNodeWithTag("open-add-friend").performClick()
        back.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        compose.onNodeWithTag("open-add-friend").assertIsDisplayed()

        compose.runOnIdle {
            for (name in listOf("Dewi", "Rafi")) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start)
                model.addFriend()
            }
        }
        compose.onNodeWithTag("compare-venues").performClick()
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("venue-5").assertIsSelected()
        back.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        val removeDewi = compose.onNodeWithContentDescription(context.getString(R.string.remove_friend, "Dewi"))
        removeDewi.assertIsDisplayed().performClick()
        removeDewi.assertDoesNotExist()
        compose.onNodeWithTag("compare-venues").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.change_area)).performClick()
        compose.onNodeWithTag("city-jabodetabek").assertIsDisplayed()
    }

    @Test
    fun findsLocalPlaceBeforeGeocoderAndRejectsOtherAreaStarts() = runBlocking {
        val container = AppContainer(context)
        val lookup = container.lookup(City.BANDUNG, "Stasiun Bandung")
        assertNull(lookup.notice)
        assertTrue(lookup.options.isNotEmpty())
        assertTrue(lookup.options.all { City.BANDUNG.contains(it.point) })
        val jakarta = PointE6(-6_175_400, 106_827_100)
        assertNull(container.snap(City.BANDUNG, jakarta, TravelMode.CAR))
        assertNull(container.snap(City.BANDUNG, lookup.options.first().point, TravelMode.TRANSIT))
        assertTrue(container.snap(City.BANDUNG, lookup.options.first().point, TravelMode.CAR) != null)
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun replayLayerIds() = (0 until REPLAY_BUCKETS).map { "$REPLAY_LAYER-$it" }

    private fun findMap(view: View): MapView? {
        if (view is MapView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) findMap(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private fun inCard(id: Long, text: String): SemanticsNodeInteraction =
        compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("venue-$id")), useUnmergedTree = true)

    private fun assertCard(id: Long, name: String, dewi: Int, rafi: Int, warning: Boolean) {
        inCard(id, name).assertIsDisplayed()
        inCard(id, context.getString(R.string.friend_estimated_trip, "Dewi", dewi)).assertIsDisplayed()
        inCard(id, context.getString(R.string.friend_estimated_trip, "Rafi", rafi)).assertIsDisplayed()
        val warningNode = inCard(id, context.getString(R.string.long_trip_warning))
        if (warning) warningNode.assertIsDisplayed() else warningNode.assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private class FakeData : MeetupDataSource {
        val start = PointE6(-6_900_000, 107_600_000)
        val restaurant = RankedVenue(
            Venue(5, "Warung", VenueCategory.RESTAURANT, start, 0),
            listOf(7_201, 61),
        )
        val cafe = RankedVenue(
            Venue(2, "Kedai", VenueCategory.CAFE, start.copy(latitude = start.latitude + 10), 0),
            listOf(301, 120),
        )
        var replayGate: CompletableDeferred<Unit>? = null
        var streetGate: CompletableDeferred<Unit>? = null

        override suspend fun lookup(city: City, query: String) = PlaceLookup(emptyList())
        override suspend fun currentLocation(): PointE6? = null
        override suspend fun snap(city: City, point: PointE6, mode: TravelMode) = Origin(0, mode)
        override suspend fun rank(city: City, friends: List<Origin>, categories: Set<VenueCategory>) =
            SearchResult(listOf(restaurant, cafe).filter { it.venue.category in categories }, 5, true)
        override suspend fun venueStreet(venue: Venue): String? {
            streetGate?.await()
            return "Jalan Braga".takeIf { venue.id == restaurant.venue.id }
        }
        override suspend fun replay(city: City, friends: List<Origin>, categories: Set<VenueCategory>): ReplayDisplay {
            replayGate?.await()
            val roads = RoadGraph(
                intArrayOf(start.latitude), intArrayOf(start.longitude), intArrayOf(0, 0),
                intArrayOf(), intArrayOf(), intArrayOf(), intArrayOf(), intArrayOf(),
                intArrayOf(0), intArrayOf(), intArrayOf(),
            )
            val data = CityData(city, roads, listOf(restaurant.venue, cafe.venue), emptyList())
            return ReplayDisplay(SearchReplay.record(data, friends, categories), roads)
        }
        override suspend fun routes(city: City, friends: List<Origin>, venue: Venue): RouteDisplay {
            val roads = RoadGraph(
                intArrayOf(start.latitude), intArrayOf(start.longitude), intArrayOf(0, 0),
                intArrayOf(), intArrayOf(), intArrayOf(), intArrayOf(), intArrayOf(),
                intArrayOf(0), intArrayOf(), intArrayOf(),
            )
            return RouteDisplay(friends.map { intArrayOf() }, friends, roads)
        }
    }
}
