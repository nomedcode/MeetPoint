package com.example.meetpoint

import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.graphics.Bitmap
import android.graphics.Color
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.thread
import com.mapbox.common.Cancelable
import com.mapbox.common.MapboxOptions
import com.mapbox.geojson.Feature
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.MapInitOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.ScreenBox
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.CircleLayer
import com.mapbox.maps.extension.style.layers.generated.LineLayer
import com.mapbox.maps.extension.style.layers.getLayer
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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
        useLocalMapboxStyle()
        val viewRef = AtomicReference<MapView>()
        val layer = AtomicReference<LineLayer>()
        val idle = CountDownLatch(1)
        compose.setContent {
            AndroidView(
                factory = { context ->
                    MapView(context, MapInitOptions(context, textureView = true, styleUri = null)).apply {
                        viewRef.set(this)
                        val map = mapboxMap
                        map.setCamera(Point.fromLngLat(107.6005, -6.9), 16.0)
                        map.loadStyle(EMPTY_MAP_STYLE) { style ->
                            style.addSource(geoJsonSource("spike-source") { data(geoJson) })
                            val line = LineLayer("spike-line", "spike-source")
                                .lineColor("#ff0000").lineWidth(8.0).lineOpacity(0.0)
                            style.addLayer(line)
                            map.subscribeMapIdle { idle.countDown() }
                            layer.set(line)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        assertTrue(idle.await(15, TimeUnit.SECONDS))
        fun redPixels(): Int {
            val snapshot = CompletableFuture<Bitmap>()
            compose.runOnUiThread {
                viewRef.get().snapshot { bitmap -> snapshot.complete(bitmap) }
            }
            val image = snapshot.get(5, TimeUnit.SECONDS)
            return (0 until image.height).sumOf { y ->
                (0 until image.width).count { x ->
                    val pixel = image.getPixel(x, y)
                    Color.red(pixel) > 200 && Color.green(pixel) < 50 && Color.blue(pixel) < 50
                }
            }
        }
        assertEquals(0, redPixels())
        compose.runOnUiThread { layer.get().lineOpacity(1.0) }
        compose.waitUntil(15_000) { redPixels() > 0 }
    }

    @Test
    fun tokenFreeLaunchKeepsTheMapFallbackAndAttribution() {
        assumeTrue(context.getString(R.string.mapbox_access_token).isBlank())
        val root = AtomicReference<View>()
        compose.setContent {
            val host = LocalView.current
            SideEffect { root.set(host.rootView) }
            MeetPointTheme { MeetupMap(MapScene(City.BANDUNG), {}, {}) }
        }
        compose.onNodeWithText(context.getString(R.string.map_unavailable)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.map_attribution)).assertIsDisplayed()
        compose.runOnIdle { assertNull(findMap(root.get())) }
    }

    @Test
    fun tokenFreeDraftKeepsMapNoticeClearOfCurrentLocation() {
        assumeTrue(context.getString(R.string.mapbox_access_token).isBlank())
        val model = MeetupViewModel(FakeData())
        compose.setContent {
            MeetPointTheme { MeetupScreen(model, requestLocation = model::locationDenied, openDirections = {}) }
        }
        compose.runOnIdle { model.selectArea(City.BANDUNG) }
        val noticeText = context.getString(R.string.map_unavailable)
        val friendsNotice = compose.onNodeWithText(noticeText).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val friendsAttribution = compose.onNodeWithText(context.getString(R.string.map_attribution))
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Map notice must stay clear of attribution", !friendsNotice.overlaps(friendsAttribution))
        val changeArea = compose.onNodeWithText(context.getString(R.string.change_area)).assertIsDisplayed()
        val recenter = compose.onNodeWithTag("recenter").assertIsDisplayed()
        assertTrue(
            "Recenter must stay clear of Change area",
            !changeArea.fetchSemanticsNode().boundsInRoot.overlaps(recenter.fetchSemanticsNode().boundsInRoot),
        )
        compose.runOnIdle { model.openAddFriend() }
        val notice = compose.onNodeWithText(noticeText).assertIsDisplayed()
        assertTrue(
            "Friends must display the complete map notice",
            friendsNotice.height + 1f >= notice.fetchSemanticsNode().boundsInRoot.height,
        )
        val attribution = compose.onNodeWithText(context.getString(R.string.map_attribution)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.tap_map_to_adjust)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.start_not_set)).assertDoesNotExist()
        val location = compose.onNodeWithTag("current-location").assertIsDisplayed()
        val locationBounds = location.fetchSemanticsNode().boundsInRoot
        val searchBounds = compose.onNodeWithTag("place-query").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Place search must leave the map attribution visible",
            !searchBounds.overlaps(attribution.fetchSemanticsNode().boundsInRoot),
        )
        assertTrue(
            "Map unavailable and place search must stay clear of Current location",
            !notice.fetchSemanticsNode().boundsInRoot.overlaps(locationBounds) && !searchBounds.overlaps(locationBounds),
        )
        location.performTouchInput { click() }
        compose.onNodeWithTag("search-after-location-denied").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("place-query").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Focused, true),
        )
    }

    @Test
    fun emptyFriendsOffersAddAndEnablesCompareAfterTwoFriends() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme { MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> }) }
        }
        compose.runOnIdle { model.selectArea(City.BANDUNG) }
        compose.onNodeWithTag("empty-friends").assertIsDisplayed()
        compose.onNodeWithTag("compare-venues").assertIsNotEnabled()
        compose.onNodeWithTag("open-add-friend").assertIsEnabled().performClick()
        compose.runOnIdle {
            model.setName("Dewi")
            model.tapMap(source.start)
            model.addFriend()
        }
        compose.onNodeWithTag("empty-friends").assertDoesNotExist()
        compose.onNodeWithTag("compare-venues").assertIsNotEnabled()
        compose.runOnIdle {
            model.openAddFriend()
            model.setName("Rafi")
            model.tapMap(source.start)
            model.addFriend()
        }
        compose.onNodeWithTag("compare-venues").assertIsEnabled()
    }

    @Test
    fun failedAndEmptyResultsOfferRecoveryWithThePanelCollapsedOrExpanded() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme { MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> }) }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            source.rankFails = true
        }
        addTestFriends(model, source)
        compose.onNodeWithTag("compare-venues").performClick()
        assertPoliteNotice(R.string.load_failed)
        compose.runOnIdle { source.rankFails = false }
        compose.onNodeWithTag("try-again").performClick()
        compose.onNodeWithTag("directions").assertIsDisplayed()

        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-MALL").performClick()
        assertPoliteNotice(R.string.no_category_results)
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("show-all-categories").performClick()
        compose.onNodeWithTag("directions").assertIsDisplayed()

        compose.runOnIdle {
            source.jointlyReachable = false
            model.retryResults()
        }
        assertPoliteNotice(R.string.no_reachable_venue)
        compose.onNodeWithTag("edit-friends").performClick()
        compose.onNodeWithTag("compare-venues").assertIsEnabled()
        compose.runOnIdle { assertEquals(2, (model.state.value as MeetupState.Friends).friends.size) }
    }

    private fun assertPoliteNotice(message: Int) {
        compose.onNodeWithText(context.getString(message)).assertIsDisplayed().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        )
    }

    @Test
    fun areaContinuesOnlyAfterASelection() {
        val model = MeetupViewModel(FakeData())
        compose.setContent {
            MeetPointTheme { MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> }) }
        }
        compose.onNodeWithTag("continue-area").assertIsNotEnabled()
            .assertTextEquals(context.getString(R.string.select_area))
        compose.onNodeWithTag("city-bandung").performClick().assertIsSelected()
        compose.onNodeWithTag("city-jabodetabek").assertIsNotSelected()
        compose.onNodeWithTag("continue-area").assertIsEnabled()
            .assertTextEquals(context.getString(R.string.continue_in_area, context.getString(R.string.city_bandung)))
            .performClick()
        compose.runOnIdle { assertEquals(City.BANDUNG, (model.state.value as MeetupState.Friends).city) }
        compose.onNodeWithTag("friends-count")
            .assertTextEquals(context.resources.getQuantityString(R.plurals.friends_added, 0, 0))
    }

    @Test
    fun modeButtonOpensTravelModeAndUpdateSavesIt() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme { MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> }) }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            model.openAddFriend()
            model.setName("Dewi")
            model.tapMap(source.start)
            model.addFriend()
        }
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Friends)?.friends?.size == 1 }
        compose.onNodeWithContentDescription(context.getString(R.string.change_travel_mode, "Dewi"))
            .assertTouchHeightIsEqualTo(48.dp).performClick()
        compose.onNodeWithText(context.getString(R.string.travel_mode)).assertIsDisplayed()
        compose.onNodeWithTag("mode-option-CAR").assertIsSelected()
        compose.onNodeWithTag("mode-option-MOTORBIKE").performClick().assertIsSelected()
        compose.onNodeWithTag("update-mode").performClick()
        compose.waitUntil(5_000) {
            (model.state.value as? MeetupState.Friends)?.friends?.single()?.origin?.mode == TravelMode.MOTORBIKE
        }
    }

    @Test
    fun wideMapRevealsShortRoadsBeforeShowingTheWinningRoute() = revealAtWideZoom(spread = true)

    @Test
    fun largeSearchAnimatesOnlyTheWinningRouteAtWideZoom() = revealAtWideZoom(spread = false)

    private fun revealAtWideZoom(spread: Boolean) {
        useLocalMapboxStyle()
        val edges = 60
        val latitude = -6_900_000
        val west = 107_600_000
        val step = 150
        val wideZoom = 10.0
        val center = Point.fromLngLat((west + edges * step / 2) / 1e6, latitude / 1e6)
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
        val map = AtomicReference<MapboxMap>()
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
            compose.runOnUiThread { findMap(root.get())?.mapboxMap?.let(map::set) }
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
        val winnerPulsed = AtomicBoolean(false)
        lateinit var pulseFrames: Cancelable
        compose.runOnUiThread {
            pulseFrames = map.get().subscribeRenderFrameFinished {
                val halo = map.get().style?.getLayer("meetup-halo") as? CircleLayer
                if ((halo?.circleRadius ?: 0.0) > 22.0) winnerPulsed.set(true)
            }
            map.get().setCamera(center, wideZoom)
            playback.value = ReplayState.Playing(if (spread) ReplayDisplay(replay, graph) else null)
        }
        try {
            compose.waitUntil(30_000) {
                val loaded = map.get()
                var playing = false
                var routesRestored = false
                val visibleLayers = mutableListOf<String>()
                val roads = renderedFeatures(loaded, visibleLayers) {
                    val style = loaded.style ?: return@renderedFeatures null
                    val layers = replayLayerIds().mapNotNull { style.getLayer(it) as? LineLayer }
                    playing = layers.isNotEmpty()
                    routesRestored = !playing && style.getSource(REPLAY_SOURCE) == null &&
                        style.getLayer(WINNING_ROUTES_LAYER) != null
                    if (playing) {
                        assertNull("Static routes stay hidden during playback", style.getLayer(WINNING_ROUTES_LAYER))
                        assertEquals(wideZoom, loaded.cameraState.zoom, 0.01)
                        layers.filter { it.lineOpacity == 1.0 }.mapTo(visibleLayers) { it.layerId }
                    } else if (routesRestored) {
                        val halo = style.getLayer("meetup-halo") as? CircleLayer
                        assertEquals(22.0, halo?.circleRadius ?: 0.0, 0.01)
                        visibleLayers.add(WINNING_ROUTES_LAYER)
                    }
                    if (visibleLayers.isEmpty()) return@renderedFeatures null
                    val point = loaded.pixelForCoordinate(center)
                    RectF(point.x.toFloat() - 30, point.y.toFloat() - 10, point.x.toFloat() + 30, point.y.toFloat() + 10)
                }
                if (playing) roads.forEach { renderedBuckets.add(it.getNumberProperty("t").toInt()) }
                routesRestored && renderedBuckets.isNotEmpty() && roads.any { it.getNumberProperty("friend").toInt() == 0 }
            }
        } finally {
            compose.runOnUiThread { pulseFrames.cancel() }
        }
        assertTrue("Expected multiple rendered replay buckets before the final route, got $renderedBuckets", renderedBuckets.size > 1)
        assertTrue("Winner halo expands before static routes are restored", winnerPulsed.get())
        compose.runOnUiThread { assertEquals(wideZoom, map.get().cameraState.zoom, 0.01) }
    }

    @Test
    fun friendNamesSitAboveTheirDotsOnTheRealMap() {
        useLocalMapboxStyle()
        val start = PointE6(-6_900_000, 107_600_000)
        val friends = listOf("Dewi", "Rafi").mapIndexed { index, name ->
            val point = start.copy(longitude = start.longitude + index * 3_000)
            MeetupFriend(name, StartPoint(null, point), Origin(0, TravelMode.CAR))
        }
        val root = AtomicReference<View>()
        val map = AtomicReference<MapboxMap>()
        compose.setContent {
            val host = LocalView.current
            SideEffect { root.set(host.rootView) }
            MeetPointTheme { MeetupMap(MapScene(City.BANDUNG, friends = friends), {}, {}, styleUrl = "") }
        }
        compose.waitUntil(20_000) {
            compose.runOnUiThread { findMap(root.get())?.mapboxMap?.let(map::set) }
            map.get() != null
        }
        compose.waitUntil(30_000) {
            val loaded = map.get()
            val names = renderedFeatures(loaded, listOf(FRIEND_NAMES_LAYER)) {
                if (loaded.style?.getLayer(FRIEND_NAMES_LAYER) == null) return@renderedFeatures null
                loaded.setCamera(Point.fromLngLat(107.6015, -6.9), 14.0)
                findMap(root.get())?.mapBounds()
            }
            names.map { it.getStringProperty("name") }.toSet() == setOf("Dewi", "Rafi")
        }
    }

    @Test
    fun replayGeometryOutOfMemoryReportsFailureWithoutCrashing() {
        useLocalMapboxStyle()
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
                    styleUrl = "",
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
        useLocalMapboxStyle()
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
            val map = AtomicReference<MapboxMap>()
            val geometryMs = AtomicLong(-1)
            val geometryAt = AtomicLong(-1)
            val replayFailed = AtomicBoolean(false)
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
                        styleUrl = "",
                        buildBuckets = { replay, checkpoint ->
                            val begin = SystemClock.elapsedRealtime()
                            buildReplayBuckets(replay, checkpoint).also {
                                geometryMs.set(SystemClock.elapsedRealtime() - begin)
                                geometryAt.set(SystemClock.elapsedRealtime() - started)
                            }
                        },
                        onReplayFailed = { replayFailed.set(true) },
                        onReplayFinished = { activeReplay.value = null },
                    )
                }
            }
            compose.waitUntil(20_000) {
                compose.runOnUiThread { findMap(root.get())?.mapboxMap?.let(map::set) }
                map.get() != null
            }
            fun mark(stage: Int) {
                if (stages[stage] < 0) {
                    stages[stage] = SystemClock.elapsedRealtime() - started
                    stagePss[stage] = peakPss.get()
                }
            }
            val layerIds = replayLayerIds()
            fun revealed(style: Style) = layerIds.count { (style.getLayer(it) as? LineLayer)?.lineOpacity == 1.0 }
            val revealedAtFrames = mutableSetOf<Int>() // touched on the main thread only
            var frames: Cancelable? = null
            var visibleRouteFriends = emptySet<Int>()
            try {
                compose.waitUntil(90_000) {
                    check(!replayFailed.get()) {
                        "Replay failed with stage times ${stages.contentToString()} and geometry ready at ${geometryAt.get()} ms"
                    }
                    val loaded = map.get()
                    val visible = renderedFeatures(loaded, listOf(WINNING_ROUTES_LAYER)) {
                        val style = loaded.style ?: return@renderedFeatures null
                        mark(0)
                        if (layerIds.all { style.getLayer(it) != null } && frames == null) {
                            mark(1)
                            frames = loaded.subscribeRenderFrameFinished {
                                val count = loaded.style?.let(::revealed) ?: 0
                                if (count > 0) {
                                    if (stages[2] < 0) clockAtFirstFrame = count - 1
                                    mark(2)
                                    revealedAtFrames.add(count)
                                }
                            }
                        }
                        if (style.getLayer(WINNING_ROUTES_LAYER) == null || style.getSource(REPLAY_SOURCE) != null) {
                            return@renderedFeatures null
                        }
                        findMap(root.get())?.mapBounds()
                    }
                    visibleRouteFriends = visible.map { it.getNumberProperty("friend").toInt() }.toSet()
                    visibleRouteFriends == routeFriends
                }
            } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
                throw AssertionError(
                    "Stages ${stages.contentToString()}, visible routes $visibleRouteFriends, expected $routeFriends",
                    error,
                )
            } finally {
                compose.runOnUiThread { frames?.cancel() }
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
        compose.onNodeWithTag("replay-playing").assertIsDisplayed().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        )
        compose.onNodeWithText("Dewi").assertDoesNotExist()
        compose.onNodeWithText("Rafi").assertDoesNotExist()
        assertEquals(idleBounds, button.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            model.replayFinished((model.state.value as MeetupState.Results).replay as ReplayState.Playing)
        }
        compose.onNodeWithTag("replay-playing").assertDoesNotExist()
        compose.onNode(hasText("All at once:", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("One by one:", substring = true)).assertDoesNotExist()
        assertEquals(idleBounds, button.fetchSemanticsNode().boundsInRoot)
        button.performClick()
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.replay is ReplayState.Playing }
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("venue-5").assertIsDisplayed()
    }

    @Test
    fun cancelSearchReturnsToFriends() {
        val rankGate = CompletableDeferred<Unit>()
        val source = FakeData().apply { this.rankGate = rankGate }
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> })
            }
        }
        addTestFriends(model, source)
        compose.onNodeWithTag("compare-venues").performClick()
        compose.onNodeWithText(context.getString(R.string.finding_fairest_venue)).assertIsDisplayed()
        val details = context.resources.getQuantityString(
            R.plurals.balancing_travel_times, 2, 2, context.getString(R.string.city_bandung),
        )
        compose.onNodeWithText(details).assertIsDisplayed()
        compose.onNodeWithTag("cancel-search").assertIsDisplayed().performClick()
        compose.onNodeWithTag("compare-venues").assertIsDisplayed()
        rankGate.complete(Unit)
        compose.runOnIdle {
            assertEquals(listOf("Dewi", "Rafi"), (model.state.value as MeetupState.Friends).friends.map { it.name })
        }
    }

    @Test
    fun collapsedDirectionsFollowsTheSelectedAlternative() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        var directions: PointE6? = null
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = { directions = it }, mapContent = { _, _, _ -> })
            }
        }
        addTestFriends(model, source)
        compose.onNodeWithTag("compare-venues").performClick()
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("venue-2").performClick()
        val etaRange = context.getString(R.string.trip_minutes_range, 2, 6)
        compose.onNodeWithText(etaRange).assertIsDisplayed()
        compose.onNodeWithTag("results-panel-toggle").performClick()
        compose.onNodeWithTag("venue-2").assertDoesNotExist()
        val summary = hasAnyAncestor(hasTestTag("results-panel-toggle"))
        compose.onNode(hasText(source.cafe.venue.name) and summary, useUnmergedTree = true).assertIsDisplayed()
        val alternative = context.getString(R.string.alternative_venue_summary, etaRange)
        compose.onNode(hasText(alternative) and summary, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("directions").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }
    }

    private fun addTestFriends(model: MeetupViewModel, source: FakeData) = compose.runOnIdle {
        model.selectArea(City.BANDUNG)
        for (name in listOf("Dewi", "Rafi")) {
            model.openAddFriend()
            model.setName(name)
            model.tapMap(source.start)
            model.addFriend()
        }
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
        compose.onNodeWithTag("continue-area").performClick()
        for (name in listOf("Dewi", "Rafi")) {
            compose.onNodeWithTag("open-add-friend").performClick()
            compose.onNodeWithTag("friend-name").performTextInput(name)
            // The test map's button sits under the search bar, so click it directly rather than by touch.
            compose.onNodeWithTag("map-tap").performSemanticsAction(SemanticsActions.OnClick)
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
        val bestMatch = context.getString(R.string.best_match)
        inCard(5, bestMatch).assertIsDisplayed()
        inCard(2, bestMatch).assertDoesNotExist()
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

        val rankGate = CompletableDeferred<Unit>()
        compose.runOnIdle { source.rankGate = rankGate }
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        compose.onNodeWithTag("category-picker").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("cancel-search").assertDoesNotExist()
        rankGate.complete(Unit)
        compose.onNodeWithTag("venue-5").assertDoesNotExist()
        compose.onNodeWithTag("pin-5").assertDoesNotExist()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("map-winner").assertTextEquals("2")
    }

    @Test
    fun cardsStayUsableWhenMapFailsToLoad() {
        useLocalMapboxStyle()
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
        useLocalMapboxStyle()
        val point = PointE6(-6_900_000, 107_600_000)
        val venues = (1L..5L).map { Venue(it, "Venue $it", VenueCategory.CAFE, point, 0) }
        val selected = mutableStateOf<Long?>(null)
        val root = AtomicReference<View>()
        compose.setContent {
            val host = LocalView.current
            SideEffect { root.set(host.rootView) }
            MeetPointTheme {
                MeetupMap(
                    MapScene(City.BANDUNG, venues = venues), tapMap = {}, selectVenue = { selected.value = it }, styleUrl = "",
                )
            }
        }
        compose.waitUntil(30_000) { compose.onAllNodesWithTextCount(context.getString(R.string.map_loading)) == 0 }
        val view = compose.runOnIdle { checkNotNull(findMap(root.get())) }
        val map = view.mapboxMap
        val layers = listOf("meetup-center", "meetup-alternatives")
        var pins = emptyList<Feature>()
        compose.waitUntil(15_000) {
            pins = renderedFeatures(map, layers) { view.mapBounds() }
                .distinctBy { it.getStringProperty("id") }
            pins.size == venues.size
        }
        for (venue in venues) {
            val feature = pins.single { it.getStringProperty("id") == venue.id.toString() }
            val point = feature.geometry() as Point
            val pixel = compose.runOnIdle { map.pixelForCoordinate(point) }
            compose.onNodeWithTag("meetup-map").performTouchInput {
                click(Offset(pixel.x.toFloat(), pixel.y.toFloat()))
            }
            compose.waitUntil(5_000) { selected.value == venue.id }
        }
        val moved = CountDownLatch(1)
        val idle = compose.runOnIdle {
            map.subscribeMapIdle { moved.countDown() }.also {
                map.setCamera(Point.fromLngLat(106.8, -6.2), 14.0)
            }
        }
        try {
            assertTrue(moved.await(10, TimeUnit.SECONDS))
            assertTrue(renderedFeatures(map, layers + "meetup-connectors") { view.mapBounds() }.isEmpty())
        } finally {
            compose.runOnIdle { idle.cancel() }
        }
    }

    @Test
    fun realMapPinSelectsCardAndDirectionsUseOriginalVenue() {
        useLocalMapboxStyle()
        val cafeStreet = "Jalan Asia Afrika"
        val source = FakeData(cafeStreet = cafeStreet)
        val streetGate = CompletableDeferred<Unit>()
        source.streetGate = streetGate
        val model = MeetupViewModel(source)
        var directions: PointE6? = null
        val root = AtomicReference<View>()
        val map = AtomicReference<MapboxMap>()
        compose.setContent {
            val view = LocalView.current
            SideEffect { root.set(view.rootView) }
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = { directions = it }, mapContent = { scene, tap, select ->
                    MeetupMap(scene, tap, select, styleUrl = "")
                })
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
            compose.runOnUiThread { findMap(root.get())?.mapboxMap?.let(map::set) }
            map.get() != null
        }
        compose.waitUntil(20_000) {
            val loaded = map.get()
            val markers = renderedFeatures(loaded, listOf(FRIENDS_LAYER)) {
                if (loaded.style?.getLayer(FRIENDS_LAYER) == null) return@renderedFeatures null
                findMap(root.get())?.mapBounds()
            }
            markers.map { it.getNumberProperty("friend").toInt() }.toSet().size == 2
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
                renderedFeatures(map.get(), listOf("meetup-center")) { exposed }.any {
                    it.getStringProperty("id") == id.toString()
                }
            }
        }
        val visibleMap = RectF(0f, backBottom - mapBounds.top, mapBounds.width, top("results-panel-toggle") - mapBounds.top)
        var pin: Offset? = null
        var previous: Offset? = null
        compose.waitUntil(20_000) {
            val loaded = map.get()
            val features = renderedFeatures(loaded, listOf(FRIENDS_LAYER, "meetup-center", "meetup-alternatives")) { visibleMap }
            val friends = features.filter { it.hasProperty("friend") }.map { it.getNumberProperty("friend").toInt() }.toSet()
            val winner = features.any { it.getStringProperty("id") == source.restaurant.venue.id.toString() }
            if (friends == setOf(0, 1) && winner) {
                val cafe = features.firstOrNull { it.getStringProperty("id") == source.cafe.venue.id.toString() }
                val point = cafe?.geometry() as? Point
                if (point != null) {
                    compose.runOnUiThread {
                        val pixel = loaded.pixelForCoordinate(point)
                        val current = Offset(pixel.x.toFloat(), pixel.y.toFloat())
                        // The camera refits after the panel settles; tap only once the pin stops moving.
                        if (previous?.let { (it - current).getDistance() < 1f } == true) pin = current
                        previous = current
                    }
                }
            }
            pin != null
        }
        mapNode.performTouchInput { click(checkNotNull(pin)) }
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.selectedId == source.cafe.venue.id }
        compose.runOnIdle {
            map.get().setCamera(Point.fromLngLat(107.6, -6.9), 10.0)
            streetGate.complete(Unit)
        }
        compose.waitUntil(5_000) {
            (model.state.value as? MeetupState.Results)?.venueStreets?.get(source.cafe.venue.id) == cafeStreet
        }
        compose.onNodeWithText(cafeStreet).assertIsDisplayed()
        compose.onNodeWithText("Jalan Braga").assertDoesNotExist()
        compose.runOnIdle { assertEquals(10.0, map.get().cameraState.zoom, 0.01) }

        compose.onNodeWithTag("results-panel-toggle").performClick()
        waitForWinner(source.restaurant.venue.id)
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }

        compose.runOnIdle { map.get().setCamera(Point.fromLngLat(107.75, -6.95), 14.0) }
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        waitForWinner(source.cafe.venue.id)
    }

    @Test
    fun categoryChangeFitsWinnerAboveTheResizedPanel() {
        useLocalMapboxStyle()
        val source = FakeData()
        val model = MeetupViewModel(source)
        val root = AtomicReference<View>()
        val map = AtomicReference<MapboxMap>()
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
            compose.runOnUiThread { findMap(root.get())?.mapboxMap?.let(map::set) }
            map.get() != null
        }
        compose.runOnIdle { map.get().setCamera(Point.fromLngLat(107.75, -6.95), 14.0) }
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
                val winner = map.get().pixelForCoordinate(Point.fromLngLat(107.6, -6.9))
                visible = winner.y.toFloat() in (backBottom - mapTop)..(panelTop - mapTop)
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
        compose.onNodeWithTag("continue-area").performClick()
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

    private fun renderedFeatures(map: MapboxMap, layers: List<String>, bounds: () -> RectF?): List<Feature> {
        val queried = CompletableFuture<List<Feature>>()
        compose.runOnUiThread {
            val rect = bounds()
            if (rect == null) queried.complete(emptyList())
            else map.queryFeatures(rect, layers) { queried.complete(it) }
        }
        return queried.get(5, TimeUnit.SECONDS)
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

    private class FakeData(private val cafeStreet: String? = null) : MeetupDataSource {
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
        var rankGate: CompletableDeferred<Unit>? = null
        var streetGate: CompletableDeferred<Unit>? = null
        var rankFails = false
        var jointlyReachable = true

        override suspend fun lookup(city: City, query: String) = PlaceLookup(emptyList())
        override suspend fun currentLocation(): PointE6? = null
        override suspend fun snap(city: City, point: PointE6, mode: TravelMode) = Origin(0, mode)
        override suspend fun rank(city: City, friends: List<Origin>, categories: Set<VenueCategory>): SearchResult {
            rankGate?.await()
            check(!rankFails)
            if (!jointlyReachable) return SearchResult(emptyList(), 5, false)
            return SearchResult(listOf(restaurant, cafe).filter { it.venue.category in categories }, 5, true)
        }
        override suspend fun venueStreet(venue: Venue): String? {
            streetGate?.await()
            return when (venue.id) {
                restaurant.venue.id -> "Jalan Braga"
                cafe.venue.id -> cafeStreet
                else -> null
            }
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

internal fun useLocalMapboxStyle() {
    // MapView requires a nonempty value even for an entirely local style. This sentinel is not an API token.
    if (MapboxOptions.accessToken.isBlank()) MapboxOptions.accessToken = "meetpoint-local-renderer-test"
}

internal fun MapView.mapBounds() = RectF(0f, 0f, width.toFloat(), height.toFloat())

internal fun MapboxMap.setCamera(center: Point, zoom: Double) {
    setCamera(CameraOptions.Builder().center(center).zoom(zoom).build())
}

internal fun MapboxMap.queryFeatures(bounds: RectF, layers: List<String>, result: (List<Feature>) -> Unit) {
    val box = ScreenBox(
        ScreenCoordinate(bounds.left.toDouble(), bounds.top.toDouble()),
        ScreenCoordinate(bounds.right.toDouble(), bounds.bottom.toDouble()),
    )
    queryRenderedFeatures(RenderedQueryGeometry(box), RenderedQueryOptions(layers, null)) { response ->
        result(response.value.orEmpty().map { it.queriedFeature.feature })
    }
}
