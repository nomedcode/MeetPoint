package com.example.meetpoint

import android.content.res.Configuration
import android.graphics.RectF
import android.graphics.PointF
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.Venue
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale

private const val STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
private const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
private const val SOURCE_ID = "meetup-points"
private const val HALO_LAYER = "meetup-halo"
private const val CONNECTOR_LAYER = "meetup-connectors"
private const val PIN_LAYER = "meetup-alternatives"
private const val CENTER_LAYER = "meetup-center"
private const val SELECTED_LAYER = "meetup-selected"
private const val START_LAYER = "meetup-start"
internal const val FRIENDS_LAYER = "meetup-friend-starts"
internal const val FRIEND_NAMES_LAYER = "meetup-friend-names"
internal const val REPLAY_SOURCE = "meetpoint-replay-source"
/** Bucket layers are `meetpoint-replay-line-0` through `meetpoint-replay-line-29`, earliest first. */
internal const val REPLAY_LAYER = "meetpoint-replay-line"
internal const val WINNING_ROUTES_LAYER = "meetpoint-winning-routes"
private const val WINNING_ROUTES_SOURCE = "meetpoint-winning-routes-source"
private const val REPLAY_IDLE_TIMEOUT_MS = 15_000L
private const val PIN_TOUCH_DP = 24f
private const val PIN_GAP_DP = 32f

internal data class ResultsPanelContent(val expanded: Boolean, val venues: List<Venue>)

/** How much of the map's bottom edge a panel covers and which Results content was measured. */
internal data class MapPanelInset(val height: Dp, val results: ResultsPanelContent? = null)
internal val LocalMapPanelInset = staticCompositionLocalOf { MapPanelInset(0.dp) }

/** Hosts MapLibre for a meetup. Style, tile or network failures show a notice; the caller's cards stay usable. */
@Composable
internal fun MeetupMap(
    scene: MapScene,
    tapMap: (PointE6) -> Unit,
    selectVenue: (Long) -> Unit,
    styleUrl: String = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) DARK_STYLE_URL else STYLE_URL,
    onReplayFailed: (ReplayState.Playing) -> Unit = {},
    buildBuckets: (ReplayDisplay, () -> Unit) -> String? = ::buildReplayBuckets,
    onReplayFinished: (ReplayState.Playing) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    val attributionAlignment = if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Alignment.BottomCenter
    } else {
        Alignment.BottomStart
    }
    val panelInset = LocalMapPanelInset.current
    val inset = panelInset.height
    val accent = MaterialTheme.colorScheme.primary.hex()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.hex()
    val ring = MaterialTheme.colorScheme.onSurface.hex()
    val outline = MaterialTheme.colorScheme.surface.hex()
    val infoTint = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onTap by rememberUpdatedState(tapMap)
    val onSelect by rememberUpdatedState(selectVenue)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var styleRequested by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val description = stringResource(R.string.map_description)
    val view = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(context)
    }

    DisposableEffect(context) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                offline = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }

            override fun onLost(network: Network) {
                offline = true
            }
        }
        if (connectivity == null) {
            onDispose { }
        } else {
            offline = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true
            connectivity.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
            onDispose { connectivity.unregisterNetworkCallback(callback) }
        }
    }

    // The style and pin colors are set when the view is created. Theme changes recreate the activity.
    DisposableEffect(view, lifecycle) {
        val failure = MapView.OnDidFailLoadingMapListener { failed = true }
        view.addOnDidFailLoadingMapListener(failure)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> view.onCreate(null)
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        view.getMapAsync { loaded ->
            loaded.uiSettings.isRotateGesturesEnabled = false
            // The logo collided with the attribution text; MapLibre's license does not require it.
            loaded.uiSettings.isLogoEnabled = false
            loaded.uiSettings.attributionGravity = Gravity.BOTTOM or Gravity.END
            loaded.uiSettings.setAttributionTintColor(infoTint)
            loaded.addOnMapClickListener { latLng ->
                val screen = loaded.projection.toScreenLocation(latLng)
                val reach = PIN_TOUCH_DP * view.resources.displayMetrics.density
                val area = RectF(screen.x - reach, screen.y - reach, screen.x + reach, screen.y + reach)
                val hits = loaded.queryRenderedFeatures(area, CENTER_LAYER, PIN_LAYER, SELECTED_LAYER)
                    .mapNotNull { feature ->
                        val point = feature.geometry() as? Point ?: return@mapNotNull null
                        val id = feature.getStringProperty("id")?.toLongOrNull() ?: return@mapNotNull null
                        val position = loaded.projection.toScreenLocation(LatLng(point.latitude(), point.longitude()))
                        id to MapPinPosition(position.x, position.y)
                    }
                val hit = closestMapPin(hits.map { it.second }, MapPinPosition(screen.x, screen.y), reach)
                    ?.let { hits[it].first }
                if (hit != null) {
                    onSelect(hit)
                } else {
                    pointFromDegrees(latLng.latitude, latLng.longitude)?.let(onTap)
                }
                true
            }
            map = loaded
        }
        onDispose {
            lifecycle.removeObserver(observer)
            view.removeOnDidFailLoadingMapListener(failure)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }

    val loadedMap = map
    // An offline launch can use a cached style. Retry an unfinished load when connectivity returns.
    LaunchedEffect(loadedMap, offline) {
        if (loadedMap == null || style != null || offline && styleRequested) return@LaunchedEffect
        styleRequested = true
        loadedMap.setStyle(styleUrl) { ready ->
            ready.addSource(GeoJsonSource(SOURCE_ID, FeatureCollection.fromFeatures(emptyList())))
            ready.addLayer(
                LineLayer(CONNECTOR_LAYER, SOURCE_ID)
                    .withFilter(kindIs("connector"))
                    .withProperties(lineColor(muted), lineWidth(1.5f)),
            )
            // The halo marks the two points that matter: where a friend starts and where everyone meets.
            ready.addLayer(
                CircleLayer(HALO_LAYER, SOURCE_ID)
                    .withFilter(Expression.any(kindIs("winner"), kindIs("start")))
                    .withProperties(circleRadius(22f), circleColor(accent), circleOpacity(0.25f)),
            )
            ready.addLayer(pointLayer(PIN_LAYER, "alternative", muted, outline, 7f))
            ready.addLayer(pointLayer(CENTER_LAYER, "winner", accent, outline, 10f))
            ready.addLayer(pointLayer(START_LAYER, "start", accent, outline, 8f))
            ready.addLayer(
                CircleLayer(FRIENDS_LAYER, SOURCE_ID)
                    .withFilter(kindIs("friend"))
                    .withProperties(
                        circleRadius(8f), circleColor(friendColor()), circleStrokeColor(outline), circleStrokeWidth(2f),
                    ),
            )
            // Names sit above the dots in theme text colors with a halo, so they stay readable on any tile.
            ready.addLayer(
                SymbolLayer(FRIEND_NAMES_LAYER, SOURCE_ID)
                    .withFilter(kindIs("friend"))
                    .withProperties(
                        textField(Expression.get("name")), textFont(arrayOf("Noto Sans Bold")), textSize(12f),
                        textAnchor(Property.TEXT_ANCHOR_BOTTOM), textOffset(arrayOf(0f, -1.1f)),
                        textColor(ring), textHaloColor(outline), textHaloWidth(1.5f),
                        textAllowOverlap(true), textIgnorePlacement(true),
                    ),
            )
            ready.addLayer(
                CircleLayer(SELECTED_LAYER, SOURCE_ID)
                    .withFilter(Expression.eq(Expression.get("selected"), Expression.literal("true")))
                    .withProperties(
                        circleRadius(14f),
                        circleColor("rgba(0,0,0,0)"),
                        circleStrokeColor(ring),
                        circleStrokeWidth(3f),
                    ),
            )
            style = ready
            failed = false
        }
    }
    val insetPx = with(density) { inset.roundToPx() }
    val marginPx = with(density) { 8.dp.roundToPx() }
    LaunchedEffect(loadedMap, insetPx) {
        loadedMap?.uiSettings?.setAttributionMargins(0, 0, marginPx, insetPx + marginPx)
    }
    val city = scene.city
    val winner = scene.venues.firstOrNull()?.point
    val resultsExpanded = scene.resultsExpanded
    LaunchedEffect(loadedMap, city, winner, scene.ranking, statusBarPx, resultsExpanded == null) {
        if (scene.ranking || resultsExpanded != null) return@LaunchedEffect
        loadedMap?.moveCamera(
            when {
                winner != null -> CameraUpdateFactory.newLatLngZoom(winner.latLng(), 14.0)
                city != null -> CameraUpdateFactory.newLatLngZoom(city.center(), city.zoom())
                else -> {
                    val overviewPx = with(density) { 48.dp.roundToPx() }
                    CameraUpdateFactory.newLatLngBounds(
                        allAreas(), overviewPx, overviewPx + statusBarPx, overviewPx, overviewPx + insetPx,
                    )
                }
            },
        )
    }
    val friendStarts = scene.friends.map { it.start.point }
    val side = with(density) { 32.dp.roundToPx() }
    val backClearance = with(density) { 80.dp.roundToPx() }
    val clearBackAbove = viewSize.height - insetPx > statusBarPx + backClearance + side * 2
    val resultsLeft = if (clearBackAbove) side else backClearance
    val resultsTop = statusBarPx + if (clearBackAbove) backClearance else side
    val measuredPanel by rememberUpdatedState(panelInset)
    val resultsPanel = scene.resultsPanelContent
    LaunchedEffect(loadedMap, friendStarts, resultsPanel, scene.ranking, viewSize, statusBarPx) {
        if (loadedMap == null || resultsPanel == null || scene.ranking) return@LaunchedEffect
        val points = if (resultsPanel.expanded) listOfNotNull(winner) else friendStarts + listOfNotNull(winner)
        if (points.isEmpty()) return@LaunchedEffect
        // Wait for the intended panel layout. Later street labels do not refit the camera.
        val measured = snapshotFlow { measuredPanel }.first { it.results == resultsPanel }
        val panelHeight = with(density) { measured.height.roundToPx() }
        val bottom = panelHeight + side
        val backFitsAbove = viewSize.height - panelHeight > statusBarPx + backClearance + side * 2
        val left = if (backFitsAbove) side else backClearance
        val top = statusBarPx + if (backFitsAbove) backClearance else side
        if (viewSize.height <= top + bottom || viewSize.width <= left + side) return@LaunchedEffect
        val bounds = LatLngBounds.from(
            (points.maxOf { it.latitude } + 1) / 1e6, (points.maxOf { it.longitude } + 1) / 1e6,
            (points.minOf { it.latitude } - 1) / 1e6, (points.minOf { it.longitude } - 1) / 1e6,
        )
        val camera = loadedMap.getCameraForLatLngBounds(bounds, intArrayOf(left, top, side, bottom))
        if (camera != null) {
            loadedMap.cameraPosition = CameraPosition.Builder(camera).zoom(camera.zoom.coerceAtMost(14.0)).build()
        }
    }
    DisposableEffect(loadedMap, style, scene, density, insetPx, statusBarPx, resultsLeft, resultsTop) {
        val source = style?.getSourceAs<GeoJsonSource>(SOURCE_ID)
        val update = {
            if (loadedMap != null && source != null) {
                val edge = 12f * density.density
                val left = if (resultsExpanded != null) resultsLeft.toFloat() else edge
                val top = if (resultsExpanded != null) resultsTop.toFloat() else statusBarPx + edge
                val bounds = MapPinBounds(left, top, view.width - edge, view.height - insetPx - edge)
                source.setGeoJson(scene.features(loadedMap, PIN_GAP_DP * density.density, bounds))
            }
        }
        val listener = MapLibreMap.OnCameraMoveListener { update() }
        val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        loadedMap?.addOnCameraMoveListener(listener)
        view.addOnLayoutChangeListener(layoutListener)
        update()
        onDispose {
            loadedMap?.removeOnCameraMoveListener(listener)
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }
    val replayFailed by rememberUpdatedState(onReplayFailed)
    val replayFinished by rememberUpdatedState(onReplayFinished)
    val replayBuckets by rememberUpdatedState(buildBuckets)
    LaunchedEffect(scene.playback) {
        val playing = scene.playback ?: return@LaunchedEffect
        val routes = scene.routes
        try {
            val played = coroutineScope {
                val geoJson = withContext(Dispatchers.Default) {
                    val job = currentCoroutineContext()
                    val spread = playing.spread
                    if (spread != null) {
                        replayBuckets(spread) { job.ensureActive() }
                    } else {
                        routes?.let { buildRouteBuckets(it) { job.ensureActive() } }
                    }
                } ?: return@coroutineScope true
                val ready = withTimeoutOrNull(REPLAY_IDLE_TIMEOUT_MS) {
                    snapshotFlow { style to failed }.first { (ready, failed) -> ready != null || failed }.first
                } ?: return@coroutineScope false
                installReplay(ready, view, geoJson)
                true
            }
            if (played) replayFinished(playing) else replayFailed(playing)
        } catch (_: OutOfMemoryError) {
            replayFailed(playing)
        }
    }
    // The routes are drawn without animation and hidden while a playback runs.
    var routeLines by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(scene.routes) {
        routeLines = null
        val routes = scene.routes ?: return@LaunchedEffect
        routeLines = try {
            withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                buildRouteBuckets(routes) { job.ensureActive() }
            }
        } catch (_: OutOfMemoryError) {
            null
        }
    }
    val showRoutes = scene.playback == null
    DisposableEffect(style, routeLines, showRoutes) {
        val ready = style
        val lines = routeLines
        val shown = if (showRoutes && ready != null && lines != null) {
            // Short route segments must survive simplification at city-wide zoom, as in the replay.
            ready.addSource(GeoJsonSource(WINNING_ROUTES_SOURCE, lines, GeoJsonOptions().withTolerance(0.05f)))
            ready.addLayerBelow(
                LineLayer(WINNING_ROUTES_LAYER, WINNING_ROUTES_SOURCE).withProperties(
                    lineColor(friendColor()), lineWidth(4f),
                    lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                ),
                CENTER_LAYER,
            )
            ready
        } else {
            null
        }
        onDispose {
            shown?.removeLayer(WINNING_ROUTES_LAYER)
            shown?.removeSource(WINNING_ROUTES_SOURCE)
        }
    }

    Box(Modifier.fillMaxSize().testTag("meetup-map").semantics { contentDescription = description }) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().onSizeChanged { viewSize = it })
        Box(Modifier.fillMaxSize().padding(bottom = inset)) {
            if (failed || offline) {
                // Keep the notice above the attribution near the bottom of the visible map.
                MapNote(R.string.map_unavailable, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
            } else if (style == null) {
                MapNote(R.string.map_loading, Modifier.align(Alignment.Center))
            }
            Text(
                stringResource(R.string.map_attribution),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(attributionAlignment)
                    .padding(start = 8.dp, end = 44.dp, bottom = 8.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.small)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun MapNote(@StringRes text: Int, modifier: Modifier) {
    Text(
        stringResource(text),
        modifier = modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

private fun kindIs(kind: String) = Expression.eq(Expression.get("kind"), Expression.literal(kind))

private fun pointLayer(id: String, kind: String, color: String, stroke: String, radius: Float) =
    CircleLayer(id, SOURCE_ID)
        .withFilter(kindIs(kind))
        .withProperties(circleRadius(radius), circleColor(color), circleStrokeColor(stroke), circleStrokeWidth(2f))

private fun friendColor(): Expression = Expression.match(
    Expression.mod(Expression.get("friend"), Expression.literal(replayColors.size)),
    Expression.color(replayColors.first().toArgb()),
    *replayColors.mapIndexed { index, color -> Expression.stop(index, Expression.color(color.toArgb())) }.toTypedArray(),
)

private fun Color.hex(): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and toArgb())

/**
 * Adds the bucketed roads, either every friend's checked roads or only the winner routes, as one source and one
 * transparent line layer per time bucket, waits until
 * MapLibre has laid them out, then reveals the buckets over about three seconds and pulses the winner.
 * Remove the temporary layers when the animation completes or is cancelled.
 */
private suspend fun installReplay(
    ready: Style,
    view: MapView,
    geoJson: String,
) = withContext(Dispatchers.Main.immediate) {
    val layerIds = (0 until REPLAY_BUCKETS).map { "$REPLAY_LAYER-$it" }
    var sourceAdded = false
    try {
        // Keep short roads at city-wide zoom while still simplifying dense geometry.
        ready.addSource(GeoJsonSource(REPLAY_SOURCE, geoJson, GeoJsonOptions().withTolerance(0.05f)))
        sourceAdded = true
        val color = friendColor()
        layerIds.forEachIndexed { bucket, layerId ->
            ready.addLayerBelow(
                LineLayer(layerId, REPLAY_SOURCE)
                    .withFilter(Expression.eq(Expression.get("t"), Expression.literal(bucket)))
                    .withProperties(
                        lineColor(color), lineWidth(3f), lineOpacity(0f),
                        lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                CENTER_LAYER,
            )
        }
        // Reveal only once the hidden layers are laid out; a map that never settles still starts after the timeout.
        withTimeoutOrNull(REPLAY_IDLE_TIMEOUT_MS) { view.awaitIdle() }
        for (layerId in layerIds) {
            ready.getLayer(layerId)?.setProperties(lineOpacity(1f))
            delay(100)
        }
        val halo = ready.getLayerAs<CircleLayer>(HALO_LAYER)
        for (radius in listOf(26f, 30f, 26f, 22f)) {
            halo?.setProperties(circleRadius(radius))
            delay(100)
        }
    } finally {
        ready.getLayerAs<CircleLayer>(HALO_LAYER)?.setProperties(circleRadius(22f))
        layerIds.forEach { ready.removeLayer(it) }
        if (sourceAdded) ready.removeSource(REPLAY_SOURCE)
    }
}

private suspend fun MapView.awaitIdle() = suspendCancellableCoroutine { continuation ->
    val listener = object : MapView.OnDidBecomeIdleListener {
        override fun onDidBecomeIdle() {
            removeOnDidBecomeIdleListener(this)
            if (continuation.isActive) continuation.resume(Unit)
        }
    }
    addOnDidBecomeIdleListener(listener)
    continuation.invokeOnCancellation { post { removeOnDidBecomeIdleListener(listener) } }
}

private fun allAreas(): LatLngBounds = LatLngBounds.from(
    City.entries.maxOf { it.north } / 1e6,
    City.entries.maxOf { it.east } / 1e6,
    City.entries.minOf { it.south } / 1e6,
    City.entries.minOf { it.west } / 1e6,
)

internal data class MapPinPosition(val x: Float, val y: Float) {
    fun distanceSquared(other: MapPinPosition): Float =
        (x - other.x) * (x - other.x) + (y - other.y) * (y - other.y)
}

internal data class MapPinBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(point: MapPinPosition, padding: Float = 0f) =
        point.x in (left - padding)..(right + padding) && point.y in (top - padding)..(bottom + padding)
}

internal fun spreadMapPins(
    points: List<MapPinPosition>,
    gap: Float,
    bounds: MapPinBounds? = null,
): List<MapPinPosition> {
    val placed = mutableListOf<MapPinPosition>()
    val offsets = (-4..4).flatMap { x -> (-4..4).map { y -> x to y } }
        .sortedBy { (x, y) -> x * x + y * y }
    for (point in points) {
        fun available(candidate: MapPinPosition) = placed.all { it.distanceSquared(candidate) >= gap * gap }
        val candidates = offsets.asSequence()
            .map { (x, y) -> MapPinPosition(point.x + x * gap, point.y + y * gap) }
            .filter(::available)
        val position = if (available(point)) point else {
            candidates.firstOrNull { bounds != null && bounds.contains(point, gap) && bounds.contains(it) }
                ?: candidates.firstOrNull()
            ?: generateSequence(5) { it + 1 }
                .map { MapPinPosition(point.x + it * gap, point.y) }
                .first(::available)
        }
        placed.add(position)
    }
    return placed
}

internal fun closestMapPin(points: List<MapPinPosition>, touch: MapPinPosition, reach: Float): Int? =
    points.indices.minByOrNull { points[it].distanceSquared(touch) }
        ?.takeIf { points[it].distanceSquared(touch) <= reach * reach }

private fun MapScene.features(map: MapLibreMap, gap: Float, bounds: MapPinBounds): FeatureCollection {
    val projection = map.projection
    val points = venues.map { it.point } + friends.map { it.start.point }
    val positions = points.map {
        val point = projection.toScreenLocation(it.latLng())
        MapPinPosition(point.x, point.y)
    }
    val spread = spreadMapPins(positions, gap, bounds)
    val displayPoints = points.mapIndexed { index, point ->
        if (positions[index] == spread[index]) {
            point.geoPoint()
        } else {
            val position = spread[index]
            val location = projection.fromScreenLocation(PointF(position.x, position.y))
            Point.fromLngLat(location.longitude, location.latitude)
        }
    }
    val features = venues.mapIndexed { index, venue ->
        Feature.fromGeometry(displayPoints[index]).apply {
            addStringProperty("id", venue.id.toString())
            addStringProperty("kind", if (index == 0) "winner" else "alternative")
            addStringProperty("selected", (venue.id == selectedId).toString())
        }
    } + friends.indices.map { index ->
        Feature.fromGeometry(displayPoints[venues.size + index]).apply {
            addStringProperty("kind", "friend")
            addNumberProperty("friend", index)
            addStringProperty("name", friends[index].name)
        }
    } + points.mapIndexedNotNull { index, point ->
        if (positions[index] == spread[index]) null else {
            Feature.fromGeometry(LineString.fromLngLats(listOf(point.geoPoint(), displayPoints[index]))).apply {
                addStringProperty("kind", "connector")
            }
        }
    } + listOfNotNull(
        start?.let {
            Feature.fromGeometry(it.geoPoint()).apply {
                addStringProperty("kind", "start")
                addStringProperty("selected", "false")
            }
        },
    )
    return FeatureCollection.fromFeatures(features)
}

private fun PointE6.geoPoint(): Point = Point.fromLngLat(longitude / 1e6, latitude / 1e6)

private fun PointE6.latLng() = LatLng(latitude / 1e6, longitude / 1e6)

private fun City.center() = LatLng((south + north) / 2e6, (west + east) / 2e6)

private fun City.zoom() = when (this) {
    City.BANDUNG -> 11.0
    City.JABODETABEK -> 9.5
}
