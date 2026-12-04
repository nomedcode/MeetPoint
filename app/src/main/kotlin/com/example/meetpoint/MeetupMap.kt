package com.example.meetpoint

import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.Venue
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.GlyphsRasterizationMode
import com.mapbox.maps.GlyphsRasterizationOptions
import com.mapbox.maps.MapInitOptions
import com.mapbox.maps.MapLoadingErrorType
import com.mapbox.maps.MapOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.ScreenBox
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.Style
import com.mapbox.maps.applyDefaultParams
import com.mapbox.maps.coroutine.awaitCameraForCoordinates
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.addLayerBelow
import com.mapbox.maps.extension.style.layers.generated.CircleLayer
import com.mapbox.maps.extension.style.layers.generated.FillLayer
import com.mapbox.maps.extension.style.layers.generated.LineLayer
import com.mapbox.maps.extension.style.layers.generated.SymbolLayer
import com.mapbox.maps.extension.style.layers.getLayerAs
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val SOURCE_ID = "meetup-points"
private const val COVERAGE_SOURCE = "meetup-coverage-source"
private const val COVERAGE_LAYER = "meetup-coverage"
private const val HALO_LAYER = "meetup-halo"
private const val CONNECTOR_LAYER = "meetup-connectors"
private const val PIN_LAYER = "meetup-alternatives"
private const val CENTER_LAYER = "meetup-center"
private const val SELECTED_LAYER = "meetup-selected"
private const val START_LAYER = "meetup-start"
internal const val FRIENDS_LAYER = "meetup-friend-starts"
internal const val FRIEND_NAMES_LAYER = "meetup-friend-names"
internal const val REPLAY_SOURCE = "meetpoint-replay-source"
internal const val REPLAY_LAYER = "meetpoint-replay-line"
internal const val WINNING_ROUTES_LAYER = "meetpoint-winning-routes"
private const val WINNING_ROUTES_SOURCE = "meetpoint-winning-routes-source"
private const val STYLE_TIMEOUT_MS = 15_000L
private const val REPLAY_SOURCE_TIMEOUT_MS = 15_000L
private const val PIN_TOUCH_DP = 24f
private const val PIN_GAP_DP = 32f
internal const val EMPTY_MAP_STYLE = """{"version":8,"sources":{},"layers":[]}"""
private val replayDataIds = AtomicLong()

internal data class ResultsPanelContent(val expanded: Boolean, val venues: List<Venue>)

/** The map area covered by the panel and the Results content that was measured. */
internal data class MapPanelInset(val height: Dp, val results: ResultsPanelContent? = null)
internal val LocalMapPanelInset = staticCompositionLocalOf { MapPanelInset(0.dp) }

internal data class MapNotice(@StringRes val message: Int, val retry: (() -> Unit)? = null)

@Composable
internal fun MeetupMap(
    scene: MapScene,
    tapMap: (PointE6) -> Unit,
    selectVenue: (Long) -> Unit,
    styleUrl: String? = null,
    onReplayFailed: (ReplayState.Playing) -> Unit = {},
    buildBuckets: (ReplayDisplay, () -> Unit) -> String? = ::buildReplayBuckets,
    onReplayFinished: (ReplayState.Playing) -> Unit = {},
    onMapNotice: ((MapNotice?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    val panelInset = LocalMapPanelInset.current
    val inset = panelInset.height
    val light = MaterialTheme.colorScheme.surface.luminance() >= 0.5f
    val accent = MaterialTheme.colorScheme.primary.hex()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.hex()
    val ring = MaterialTheme.colorScheme.onSurface.hex()
    val outline = MaterialTheme.colorScheme.surface.hex()
    val onTap by rememberUpdatedState(tapMap)
    val onSelect by rememberUpdatedState(selectVenue)
    val replayFailed by rememberUpdatedState(onReplayFailed)
    val replayFinished by rememberUpdatedState(onReplayFinished)
    val replayBuckets by rememberUpdatedState(buildBuckets)

    if (stringResource(R.string.mapbox_access_token).isBlank() && styleUrl == null) {
        LaunchedEffect(scene.playback) { scene.playback?.let(replayFailed) }
        val notice = MapNotice(R.string.map_unavailable)
        SideEffect { onMapNotice?.invoke(notice) }
        MapViewport(inset, notice.takeIf { onMapNotice == null })
        return
    }

    val view = remember(context) {
        val options = MapOptions.Builder().applyDefaultParams(context)
        if (styleUrl != null) {
            options.glyphsRasterizationOptions(
                GlyphsRasterizationOptions.Builder()
                    .rasterizationMode(GlyphsRasterizationMode.ALL_GLYPHS_RASTERIZED_LOCALLY)
                    .fontFamily("sans-serif")
                    .build(),
            )
        }
        MapView(context, MapInitOptions(context, mapOptions = options.build(), textureView = true, styleUri = null)).apply {
            gestures.rotateEnabled = false
            compass.enabled = false
            scalebar.enabled = false
        }
    }
    val map = view.mapboxMap
    var style by remember(view) { mutableStateOf<Style?>(null) }
    var failed by remember(view) { mutableStateOf(false) }
    var offline by remember(view) { mutableStateOf(false) }
    var reload by remember(view) { mutableStateOf(0) }
    val retry: () -> Unit = remember(view) { { reload++ } }
    var viewSize by remember(view) { mutableStateOf(IntSize.Zero) }

    DisposableEffect(view) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        if (connectivity != null) {
            offline = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true
        }
        // Synchronous ConnectivityManager reads can be stale inside callbacks, so trust the callback arguments.
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                offline = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
            override fun onLost(network: Network) {
                offline = true
            }
        }
        connectivity?.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        onDispose { connectivity?.unregisterNetworkCallback(callback) }
    }
    LaunchedEffect(offline) {
        if (!offline && failed) reload++
    }

    DisposableEffect(view, styleUrl, light, reload) {
        style = null
        failed = false
        var active = true
        var loaded = false
        val errors = map.subscribeMapLoadingError { error ->
            if (active && (error.type == MapLoadingErrorType.STYLE ||
                    (!loaded && (error.type == MapLoadingErrorType.SOURCE || error.type == MapLoadingErrorType.TILE)))
            ) {
                failed = true
            }
        }
        val ready = map.subscribeMapLoaded {
            if (active) {
                loaded = true
                failed = false
            }
        }
        map.loadStyle(if (styleUrl == null) standardStyle(light) else styleUrl.ifEmpty { EMPTY_MAP_STYLE }) { loadedStyle ->
            if (active) {
                loadedStyle.installOverlays(accent, muted, ring, outline, standard = styleUrl == null)
                style = loadedStyle
            }
        }
        onDispose {
            active = false
            errors.cancel()
            ready.cancel()
        }
    }

    DisposableEffect(view, style, scene.venues) {
        val currentStyle = style
        var pendingTap: Cancelable? = null
        var active = true
        val listener = OnMapClickListener { point ->
            pendingTap?.cancel()
            if (currentStyle == null || scene.venues.isEmpty()) {
                pointFromDegrees(point.latitude(), point.longitude())?.let(onTap)
            } else {
                val pixel = map.pixelForCoordinate(point)
                val reach = PIN_TOUCH_DP * view.resources.displayMetrics.density
                val box = ScreenBox(
                    ScreenCoordinate(pixel.x - reach, pixel.y - reach),
                    ScreenCoordinate(pixel.x + reach, pixel.y + reach),
                )
                pendingTap = map.queryRenderedFeatures(
                    RenderedQueryGeometry(box),
                    RenderedQueryOptions(listOf(CENTER_LAYER, PIN_LAYER, SELECTED_LAYER), null),
                ) { result ->
                    if (!active) return@queryRenderedFeatures
                    val hits = result.value.orEmpty().mapNotNull {
                        val feature = it.queriedFeature.feature
                        val location = feature.geometry() as? Point ?: return@mapNotNull null
                        val id = feature.getStringProperty("id")?.toLongOrNull() ?: return@mapNotNull null
                        val position = map.pixelForCoordinate(location).visiblePinPosition() ?: return@mapNotNull null
                        id to position
                    }
                    val touch = pixel.visiblePinPosition()
                    val hit = touch?.let { closestMapPin(hits.map { hit -> hit.second }, it, reach) }
                    if (hit != null) onSelect(hits[hit].first)
                    else pointFromDegrees(point.latitude(), point.longitude())?.let(onTap)
                }
            }
            true
        }
        view.gestures.addOnMapClickListener(listener)
        onDispose {
            active = false
            pendingTap?.cancel()
            view.gestures.removeOnMapClickListener(listener)
        }
    }

    val insetPx = with(density) { inset.roundToPx() }
    val marginPx = with(density) { 8.dp.toPx() }
    LaunchedEffect(view, insetPx, marginPx) {
        view.logo.updateSettings {
            marginBottom = insetPx + marginPx
            marginLeft = marginPx
        }
        view.attribution.updateSettings { marginBottom = insetPx + marginPx }
    }

    val city = scene.city
    val winner = scene.venues.firstOrNull()?.point
    val resultsExpanded = scene.resultsExpanded
    LaunchedEffect(map, city, winner, scene.ranking, statusBarPx, resultsExpanded == null, scene.recenter) {
        if (scene.ranking || resultsExpanded != null) return@LaunchedEffect
        val size = snapshotFlow { viewSize }.first { it.width > 0 && it.height > 0 }
        val center = winner?.geoPoint() ?: city?.center()
        if (center != null) {
            map.setCamera(CameraOptions.Builder().center(center).zoom(if (winner != null) 14.0 else city?.zoom())
                .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0)).build())
        } else {
            val edge = with(density) { 48.dp.toPx().toDouble() }
            val bottom = edge + insetPx
            val top = edge + statusBarPx
            if (size.height > top + bottom && size.width > edge * 2) {
                val camera = map.awaitCameraForCoordinates(
                    City.entries.flatMap { it.corners() },
                    CameraOptions.Builder().padding(EdgeInsets(top, edge, bottom, edge)).build(),
                )
                if (camera.center != null) map.setCamera(camera)
            }
        }
    }

    val friendStarts = scene.friends.map { it.start.point }
    val side = with(density) { 32.dp.roundToPx() }
    val backClearance = with(density) { 80.dp.roundToPx() }
    val clearBackAbove = viewSize.height - insetPx > statusBarPx + backClearance + side * 2
    val resultsLeft = if (clearBackAbove) side else backClearance
    val resultsTop = statusBarPx + if (clearBackAbove) backClearance else side
    val measuredPanel by rememberUpdatedState(panelInset)
    val resultsPanel = scene.resultsPanelContent
    LaunchedEffect(map, friendStarts, resultsPanel, scene.ranking, viewSize, statusBarPx) {
        if (resultsPanel == null || scene.ranking) return@LaunchedEffect
        val points = if (resultsPanel.expanded) listOfNotNull(winner) else friendStarts + listOfNotNull(winner)
        if (points.isEmpty()) return@LaunchedEffect
        // Wait for this panel's layout so late street labels do not refit the camera.
        val measured = snapshotFlow { measuredPanel }.first { it.results == resultsPanel }
        val panelHeight = with(density) { measured.height.roundToPx() }
        val bottom = panelHeight + side
        val backFitsAbove = viewSize.height - panelHeight > statusBarPx + backClearance + side * 2
        val left = if (backFitsAbove) side else backClearance
        val top = statusBarPx + if (backFitsAbove) backClearance else side
        if (viewSize.height <= top + bottom || viewSize.width <= left + side) return@LaunchedEffect
        val camera = map.awaitCameraForCoordinates(
            points.map { it.geoPoint() },
            CameraOptions.Builder()
                .padding(EdgeInsets(top.toDouble(), left.toDouble(), bottom.toDouble(), side.toDouble()))
                .build(),
            maxZoom = 14.0,
        )
        if (camera.center != null) map.setCamera(camera)
    }

    LaunchedEffect(style, city) {
        val areas = city?.let(::listOf) ?: City.entries
        style?.getSourceAs<GeoJsonSource>(COVERAGE_SOURCE)?.featureCollection(
            FeatureCollection.fromFeatures(areas.map { area ->
                val ringPoints = area.corners()
                Feature.fromGeometry(Polygon.fromLngLats(listOf(ringPoints + ringPoints.first())))
            }),
        )
    }

    DisposableEffect(view, style, scene, density, insetPx, statusBarPx, resultsLeft, resultsTop) {
        val source = style?.getSourceAs<GeoJsonSource>(SOURCE_ID)
        fun update() {
            if (source == null || view.width == 0 || view.height == 0) return
            val edge = 12f * density.density
            val left = if (resultsExpanded != null) resultsLeft.toFloat() else edge
            val top = if (resultsExpanded != null) resultsTop.toFloat() else statusBarPx + edge
            val bounds = MapPinBounds(left, top, view.width - edge, view.height - insetPx - edge)
            source.featureCollection(scene.features(map, PIN_GAP_DP * density.density, bounds))
        }
        val cameraChanges = map.subscribeCameraChanged { update() }
        val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        view.addOnLayoutChangeListener(layoutListener)
        update()
        onDispose {
            cameraChanges.cancel()
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }

    LaunchedEffect(view, styleUrl, light, reload, scene.playback) {
        val playing = scene.playback ?: return@LaunchedEffect
        try {
            val geoJson = withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                val spread = playing.spread
                if (spread != null) replayBuckets(spread) { job.ensureActive() }
                else scene.routes?.let { buildRouteBuckets(it) { job.ensureActive() } }
            }
            val played = if (geoJson == null) true else {
                val ready = withTimeoutOrNull(STYLE_TIMEOUT_MS) {
                    snapshotFlow { style to (failed || offline) }.first { (ready, unavailable) ->
                        ready != null || unavailable
                    }.first
                }
                ready != null && installReplay(ready, map, geoJson)
            }
            if (played) replayFinished(playing) else replayFailed(playing)
        } catch (_: OutOfMemoryError) {
            replayFailed(playing)
        }
    }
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
    DisposableEffect(style, routeLines, scene.playback == null) {
        val ready = style
        val lines = routeLines
        if (scene.playback == null && ready != null && lines != null) {
            ready.addSource(geoJsonSource(WINNING_ROUTES_SOURCE) { tolerance(0.05); data(lines) })
            ready.addLayerBelow(routeLayer(WINNING_ROUTES_LAYER, WINNING_ROUTES_SOURCE, 4.0), HALO_LAYER)
            onDispose {
                if (ready.isValid()) {
                    ready.removeStyleLayer(WINNING_ROUTES_LAYER)
                    ready.removeStyleSource(WINNING_ROUTES_SOURCE)
                }
            }
        } else {
            onDispose { }
        }
    }

    val notice = when {
        failed || offline -> MapNotice(R.string.map_unavailable, retry)
        style == null -> MapNotice(R.string.map_loading)
        else -> null
    }
    SideEffect { onMapNotice?.invoke(notice) }
    MapViewport(inset, notice.takeIf { onMapNotice == null }) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().onSizeChanged { viewSize = it })
    }
}

@Composable
private fun MapViewport(
    inset: Dp,
    notice: MapNotice?,
    content: @Composable () -> Unit = {},
) {
    val description = stringResource(R.string.map_description)
    val uriHandler = LocalUriHandler.current
    val attributionClearance = if (LocalDensity.current.fontScale >= 1.3f) 52.dp else 40.dp
    val attributionAlignment = if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Alignment.BottomCenter
    } else {
        Alignment.BottomEnd
    }
    Box(Modifier.fillMaxSize().testTag("meetup-map").semantics { contentDescription = description }) {
        content()
        Box(Modifier.fillMaxSize().padding(bottom = inset)) {
            if (notice != null) {
                val position = if (notice.message == R.string.map_loading) {
                    Modifier.align(Alignment.Center)
                } else {
                    Modifier.align(Alignment.BottomCenter).padding(bottom = attributionClearance)
                }
                MapNoticeContent(notice, position.padding(horizontal = 8.dp).widthIn(max = 360.dp))
            }
            Text(
                stringResource(R.string.map_attribution),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(attributionAlignment).padding(8.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.small)
                    .clickable {
                        try {
                            uriHandler.openUri("https://www.openstreetmap.org/copyright")
                        } catch (_: IllegalArgumentException) {
                            // The credit is still readable on devices without a browser.
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
internal fun MapNoticeContent(notice: MapNotice, modifier: Modifier = Modifier) {
    if (notice.message == R.string.map_loading) {
        Text(
            stringResource(notice.message),
            modifier = modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
                .padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    } else {
        val retry = notice.retry
        StatusBanner(
            stringResource(notice.message), modifier,
            action = if (retry != null) ({ StatusAction(R.string.try_again, "retry-map", retry) }) else null,
        )
    }
}

private fun standardStyle(light: Boolean): String {
    val colors = if (light) """
        "colorLand":"#F2F4F7","colorWater":"#C8CFD6","colorGreenspace":"#E6ECE8",
        "colorRoads":"#FFFFFF","colorTrunks":"#FFFFFF","colorMotorways":"#FFFFFF",
        "colorBuildings":"#E4E7EC",
    """ else ""
    return """
        {"version":8,"projection":{"name":"mercator"},
         "glyphs":"mapbox://fonts/mapbox/{fontstack}/{range}.pbf",
         "imports":[{"id":"basemap","url":"${Style.STANDARD}","config":{
           $colors "theme":"faded","lightPreset":"${if (light) "day" else "night"}",
           "show3dBuildings":true,"show3dTrees":false,"showPointOfInterestLabels":false
         }}],"sources":{},"layers":[]}
    """.trimIndent()
}

private fun Style.installOverlays(accent: String, muted: String, ring: String, outline: String, standard: Boolean) {
    addSource(geoJsonSource(COVERAGE_SOURCE))
    addLayer(FillLayer(COVERAGE_LAYER, COVERAGE_SOURCE).apply {
        if (standard) slot("bottom")
        fillColor(accent)
        fillOpacity(0.07)
        fillOutlineColor(muted)
        fillEmissiveStrength(1.0)
    })
    addSource(geoJsonSource(SOURCE_ID))
    addLayer(LineLayer(CONNECTOR_LAYER, SOURCE_ID)
        .filter(kindIs("connector")).lineColor(muted).lineWidth(1.5).lineEmissiveStrength(1.0))
    addLayer(CircleLayer(HALO_LAYER, SOURCE_ID)
        .filter(Expression.any(kindIs("winner"), kindIs("start")))
        .circleRadius(22.0).circleColor(accent).circleOpacity(0.25).circleEmissiveStrength(1.0))
    addLayer(pointLayer(PIN_LAYER, "alternative", muted, outline, 7.0))
    addLayer(pointLayer(CENTER_LAYER, "winner", accent, outline, 10.0))
    addLayer(pointLayer(START_LAYER, "start", accent, outline, 8.0))
    addLayer(CircleLayer(FRIENDS_LAYER, SOURCE_ID).filter(kindIs("friend"))
        .circleRadius(8.0).circleColor(friendColor()).circleStrokeColor(outline).circleStrokeWidth(2.0)
        .circleEmissiveStrength(1.0))
    addLayer(SymbolLayer(FRIEND_NAMES_LAYER, SOURCE_ID).filter(kindIs("friend"))
        .textField(Expression.get("name")).textFont(listOf("Open Sans Bold")).textSize(12.0)
        .textAnchor(TextAnchor.BOTTOM).textOffset(listOf(0.0, -1.1))
        .textColor(ring).textHaloColor(outline).textHaloWidth(1.5)
        .textAllowOverlap(true).textIgnorePlacement(true).textEmissiveStrength(1.0))
    addLayer(CircleLayer(SELECTED_LAYER, SOURCE_ID)
        .filter(Expression.eq(Expression.get("selected"), Expression.literal("true")))
        .circleRadius(14.0).circleColor("rgba(0,0,0,0)").circleStrokeColor(ring).circleStrokeWidth(3.0)
        .circleEmissiveStrength(1.0))
}

private fun kindIs(kind: String) = Expression.eq(Expression.get("kind"), Expression.literal(kind))

private fun pointLayer(id: String, kind: String, color: String, stroke: String, radius: Double) =
    CircleLayer(id, SOURCE_ID).filter(kindIs(kind))
        .circleRadius(radius).circleColor(color).circleStrokeColor(stroke).circleStrokeWidth(2.0).circleEmissiveStrength(1.0)

private fun friendColor() = Expression.match(
    Expression.mod(Expression.get("friend"), Expression.literal(replayColors.size.toLong())),
    *replayColors.flatMapIndexed { index, color ->
        listOf(Expression.literal(index.toLong()), Expression.color(color.toArgb()))
    }.toTypedArray(),
    Expression.color(replayColors.first().toArgb()),
)

private fun Color.hex(): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and toArgb())

private fun routeLayer(id: String, source: String, width: Double) =
    LineLayer(id, source).lineColor(friendColor()).lineWidth(width).lineCap(LineCap.ROUND).lineJoin(LineJoin.ROUND)
        .lineEmissiveStrength(1.0)

private suspend fun installReplay(ready: Style, map: MapboxMap, geoJson: String): Boolean =
    withContext(Dispatchers.Main.immediate) {
        if (!ready.isValid()) return@withContext false
        val dataId = replayDataIds.incrementAndGet().toString()
        val sourceReady = CompletableDeferred<Unit>()
        val loaded = map.subscribeSourceDataLoaded {
            if (it.sourceId == REPLAY_SOURCE && it.dataId == dataId) sourceReady.complete(Unit)
        }
        val source = geoJsonSource(REPLAY_SOURCE) { tolerance(0.05) }
        val layers = (0 until REPLAY_BUCKETS).map { bucket ->
            routeLayer("$REPLAY_LAYER-$bucket", REPLAY_SOURCE, 3.0)
                .filter(Expression.eq(Expression.get("t"), Expression.literal(bucket.toLong())))
                .lineOpacity(0.0)
        }
        try {
            ready.addSource(source)
            layers.forEach { ready.addLayerBelow(it, HALO_LAYER) }
            source.data(geoJson, dataId)
            if (withTimeoutOrNull(REPLAY_SOURCE_TIMEOUT_MS) { sourceReady.await() } == null || !ready.isValid()) {
                return@withContext false
            }
            for (layer in layers) {
                layer.lineOpacity(1.0)
                delay(100)
            }
            val halo = ready.getLayerAs<CircleLayer>(HALO_LAYER)
            for (radius in listOf(26.0, 30.0, 26.0, 22.0)) {
                halo?.circleRadius(radius)
                delay(100)
            }
            true
        } finally {
            loaded.cancel()
            if (ready.isValid()) {
                ready.getLayerAs<CircleLayer>(HALO_LAYER)?.circleRadius(22.0)
                layers.forEach { ready.removeStyleLayer(it.layerId) }
                ready.removeStyleSource(REPLAY_SOURCE)
            }
        }
    }

private fun City.corners() = listOf(
    Point.fromLngLat(west / 1e6, south / 1e6),
    Point.fromLngLat(east / 1e6, south / 1e6),
    Point.fromLngLat(east / 1e6, north / 1e6),
    Point.fromLngLat(west / 1e6, north / 1e6),
)

// Mapbox returns (-1, -1) for a projected point outside the viewport.
private fun ScreenCoordinate.visiblePinPosition(): MapPinPosition? =
    if (x == -1.0 && y == -1.0) null else MapPinPosition(x.toFloat(), y.toFloat())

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

private fun MapScene.features(map: MapboxMap, gap: Float, bounds: MapPinBounds): FeatureCollection {
    val points = (venues.map { it.point } + friends.map { it.start.point }).map { it.geoPoint() }
    val visible = points.mapIndexedNotNull { index, point ->
        map.pixelForCoordinate(point).visiblePinPosition()?.let { index to it }
    }
    val spread = spreadMapPins(visible.map { it.second }, gap, bounds)
    val displayPoints = points.toMutableList()
    val connectors = visible.mapIndexedNotNull { position, (index, original) ->
        val moved = spread[position]
        if (moved == original) return@mapIndexedNotNull null
        val display = map.coordinateForPixel(ScreenCoordinate(moved.x.toDouble(), moved.y.toDouble()))
        displayPoints[index] = display
        Feature.fromGeometry(LineString.fromLngLats(listOf(points[index], display))).apply {
            addStringProperty("kind", "connector")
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
    } + connectors + listOfNotNull(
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

private fun City.center() = Point.fromLngLat((west + east) / 2e6, (south + north) / 2e6)

private fun City.zoom() = when (this) {
    City.BANDUNG -> 11.0
    City.JABODETABEK -> 9.5
}
