package com.example.meetpoint

import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val SOURCE_ID = "meetup-points"
private const val PIN_LAYER = "meetup-alternatives"
private const val CENTER_LAYER = "meetup-center"
private const val SELECTED_LAYER = "meetup-selected"
private const val START_LAYER = "meetup-start"
private const val PIN_TOUCH_DP = 24f

/** Hosts MapLibre for a meetup. Style, tile or network failures show a notice; the caller's cards stay usable. */
@Composable
internal fun MeetupMap(
    scene: MapScene,
    tapMap: (PointE6) -> Unit,
    selectVenue: (Long) -> Unit,
    styleUrl: String = STYLE_URL,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onTap by rememberUpdatedState(tapMap)
    val onSelect by rememberUpdatedState(selectVenue)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var failed by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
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
            loaded.addOnMapClickListener { latLng ->
                val screen = loaded.projection.toScreenLocation(latLng)
                val reach = PIN_TOUCH_DP * view.resources.displayMetrics.density
                val area = RectF(screen.x - reach, screen.y - reach, screen.x + reach, screen.y + reach)
                val hit = loaded.queryRenderedFeatures(area, CENTER_LAYER, PIN_LAYER, SELECTED_LAYER)
                    .firstNotNullOfOrNull { it.getStringProperty("id")?.toLongOrNull() }
                if (hit != null) {
                    onSelect(hit)
                } else {
                    pointFromDegrees(latLng.latitude, latLng.longitude)?.let(onTap)
                }
                true
            }
            loaded.setStyle(styleUrl) { ready ->
                ready.addSource(GeoJsonSource(SOURCE_ID, FeatureCollection.fromFeatures(emptyList())))
                ready.addLayer(pointLayer(PIN_LAYER, "alternative", "#1E88E5", 7f))
                ready.addLayer(pointLayer(CENTER_LAYER, "winner", "#D81B60", 10f))
                ready.addLayer(pointLayer(START_LAYER, "start", "#43A047", 8f))
                ready.addLayer(
                    CircleLayer(SELECTED_LAYER, SOURCE_ID)
                        .withFilter(Expression.eq(Expression.get("selected"), Expression.literal("true")))
                        .withProperties(
                            circleRadius(14f),
                            circleColor("rgba(0,0,0,0)"),
                            circleStrokeColor("#212121"),
                            circleStrokeWidth(3f),
                        ),
                )
                style = ready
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
    LaunchedEffect(loadedMap, scene.city) {
        loadedMap?.moveCamera(CameraUpdateFactory.newLatLngZoom(scene.city.center(), scene.city.zoom()))
    }
    val winner = scene.venues.firstOrNull()?.point
    LaunchedEffect(loadedMap, winner) {
        if (winner != null) loadedMap?.moveCamera(CameraUpdateFactory.newLatLngZoom(winner.latLng(), 14.0))
    }
    LaunchedEffect(style, scene) {
        style?.getSourceAs<GeoJsonSource>(SOURCE_ID)?.setGeoJson(scene.features())
    }

    Box(Modifier.fillMaxSize().testTag("meetup-map").semantics { contentDescription = description }) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        if (failed || offline) {
            // A top banner keeps any cached map content visible beneath it.
            Text(
                stringResource(R.string.map_unavailable),
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(8.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(12.dp),
            )
        } else if (style == null) {
            Text(
                stringResource(R.string.map_loading),
                modifier = Modifier.align(Alignment.Center)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(12.dp),
            )
        }
        Text(
            stringResource(R.string.map_attribution),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.BottomEnd)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

private fun pointLayer(id: String, kind: String, color: String, radius: Float) =
    CircleLayer(id, SOURCE_ID)
        .withFilter(Expression.eq(Expression.get("kind"), Expression.literal(kind)))
        .withProperties(circleRadius(radius), circleColor(color), circleStrokeColor("#FFFFFF"), circleStrokeWidth(2f))

private fun MapScene.features(): FeatureCollection {
    val features = venues.mapIndexed { index, venue ->
        Feature.fromGeometry(venue.point.geoPoint()).apply {
            addStringProperty("id", venue.id.toString())
            addStringProperty("kind", if (index == 0) "winner" else "alternative")
            addStringProperty("selected", (venue.id == selectedId).toString())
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
