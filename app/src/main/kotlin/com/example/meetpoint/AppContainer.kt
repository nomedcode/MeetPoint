package com.example.meetpoint

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.CityFiles
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.RoadGraph
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.FairSearch
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.Routes
import com.example.meetpoint.engine.search.SearchReplay
import com.example.meetpoint.engine.search.PlaceSearch
import com.example.meetpoint.engine.search.TravelMode
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class AppContainer(private val context: Context) : MeetupDataSource {
    private val cityLock = Mutex()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var active: ActiveCity? = null

    override suspend fun lookup(city: City, query: String): PlaceLookup {
        if (query.isBlank()) return PlaceLookup(emptyList())
        val local = withCity(city) { loaded ->
            loaded.search.find(query).take(10).map { StartPoint(it.name, it.point) }
        }
        return lookupPlaces(local) { geocode(city, query) }
    }

    override suspend fun snap(city: City, point: PointE6, mode: TravelMode): Origin? {
        if (!city.contains(point) || mode == TravelMode.TRANSIT) return null
        return withCity(city) { loaded ->
            val index = loaded.starts.getOrPut(mode) { RoadStartIndex(loaded.data.roads, mode) }
            index.nearest(point)?.let { Origin(it, mode) }
        }
    }

    override suspend fun rank(city: City, friends: List<Origin>, categories: Set<VenueCategory>) =
        withCity(city) { FairSearch.rank(it.data, friends, categories = categories) }

    override suspend fun venueStreet(venue: Venue): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context)
        val latitude = venue.point.latitude / 1e6
        val longitude = venue.point.longitude / 1e6
        return withTimeoutOrNull(8_000) {
            val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                awaitAddresses { geocoder.getFromLocation(latitude, longitude, 1, it) }
            } else {
                @Suppress("DEPRECATION")
                val lookup = background.async { geocoder.getFromLocation(latitude, longitude, 1) }
                try {
                    lookup.await()
                } finally {
                    lookup.cancel()
                }
            }
            addresses?.firstOrNull()?.thoroughfare
        }
    }

    override suspend fun replay(city: City, friends: List<Origin>, categories: Set<VenueCategory>): ReplayDisplay =
        replayAtCheckpoint(city, friends, categories) {}

    override suspend fun routes(city: City, friends: List<Origin>, venue: Venue): RouteDisplay {
        val requestContext = currentCoroutineContext()
        return withCity(city) { loaded ->
            val paths = Routes.fastest(loaded.data, friends, venue.node) { requestContext.ensureActive() }
            RouteDisplay(paths, friends, loaded.data.roads)
        }
    }

    internal suspend fun replayAtCheckpoint(
        city: City,
        friends: List<Origin>,
        categories: Set<VenueCategory>,
        onCheckpoint: () -> Unit,
    ): ReplayDisplay {
        val requestContext = currentCoroutineContext()
        return withCity(city) { loaded ->
            val replay = SearchReplay.record(loaded.data, friends, categories) {
                onCheckpoint()
                requestContext.ensureActive()
            }
            ReplayDisplay(replay, loaded.data.roads)
        }
    }

    private suspend fun <T> withCity(city: City, action: (ActiveCity) -> T): T =
        withContext(Dispatchers.Default) {
            cityLock.withLock {
                if (active?.data?.city != city) {
                    active = null
                    val data = withContext(Dispatchers.IO) {
                        CityFiles.read(city) { part -> context.assets.open("cities/${city.id}/$part") }
                    }
                    active = ActiveCity(data)
                }
                action(checkNotNull(active))
            }
        }

    private suspend fun geocode(city: City, query: String): PlaceLookup {
        if (!Geocoder.isPresent()) return PlaceLookup(emptyList(), MeetupNotice.GEOCODER_UNAVAILABLE)
        val geocoder = Geocoder(context)
        val addresses = try {
            withTimeoutOrNull(8_000) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    geocodeAsync(geocoder, city, query)
                } else {
                    // The blocking call ignores cancellation, so run it outside the request and stop waiting at the timeout.
                    background.async { geocodeBlocking(geocoder, city, query) }.await()
                }
            }
        } catch (_: IOException) {
            null
        } ?: return PlaceLookup(emptyList(), MeetupNotice.GEOCODER_UNAVAILABLE)
        val options = addresses.mapNotNull { address ->
            if (!address.hasLatitude() || !address.hasLongitude()) return@mapNotNull null
            val point = pointFromDegrees(address.latitude, address.longitude) ?: return@mapNotNull null
            if (!city.contains(point)) return@mapNotNull null
            val label = address.getAddressLine(0) ?: address.featureName
            StartPoint(label, point)
        }.distinctBy(StartPoint::point)
        return PlaceLookup(options, MeetupNotice.PLACE_NOT_FOUND.takeIf { options.isEmpty() })
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun geocodeAsync(geocoder: Geocoder, city: City, query: String): List<Address>? =
        awaitAddresses { listener ->
            geocoder.getFromLocationName(
                query, 5, city.south / 1e6, city.west / 1e6, city.north / 1e6, city.east / 1e6, listener,
            )
        }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun awaitAddresses(start: (Geocoder.GeocodeListener) -> Unit): List<Address>? =
        suspendCancellableCoroutine { result ->
            start(
                object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) = result.resume(addresses)
                    override fun onError(errorMessage: String?) = result.resume(null)
                },
            )
        }

    @Suppress("DEPRECATION")
    private fun geocodeBlocking(geocoder: Geocoder, city: City, query: String): List<Address> =
        geocoder.getFromLocationName(
            query, 5, city.south / 1e6, city.west / 1e6, city.north / 1e6, city.east / 1e6,
        ).orEmpty()

    override suspend fun currentLocation(): PointE6? {
        val fine = context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!fine && !coarse) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = buildList {
            // The fused provider combines GPS and network, so it answers fastest indoors.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            if (fine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        return withTimeoutOrNull(10_000) {
            for (provider in providers) {
                if (!manager.isProviderEnabled(provider)) continue
                val location = withTimeoutOrNull(5_000) { currentLocation(manager, provider) } ?: continue
                val point = pointFromDegrees(location.latitude, location.longitude)
                if (point != null) return@withTimeoutOrNull point
            }
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { result ->
            val cancellation = CancellationSignal()
            result.invokeOnCancellation { cancellation.cancel() }
            try {
                LocationManagerCompat.getCurrentLocation(
                    manager, provider, cancellation, ContextCompat.getMainExecutor(context),
                ) { result.resume(it) }
            } catch (_: SecurityException) {
                result.resume(null)
            } catch (_: IllegalArgumentException) {
                result.resume(null)
            }
        }

    private class ActiveCity(val data: CityData) {
        val search = PlaceSearch(data.places)
        val starts = mutableMapOf<TravelMode, RoadStartIndex>()
    }
}

internal fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Offline place names come first; the online geocoder is only asked when they find nothing. */
internal suspend fun lookupPlaces(local: List<StartPoint>, geocode: suspend () -> PlaceLookup): PlaceLookup =
    if (local.isNotEmpty()) PlaceLookup(local) else geocode()

internal fun pointFromDegrees(latitude: Double, longitude: Double): PointE6? =
    if (latitude in -90.0..90.0 && longitude in -180.0..180.0) {
        PointE6((latitude * 1e6).roundToInt(), (longitude * 1e6).roundToInt())
    } else {
        null
    }

/** A start is eligible when the selected mode can drive from it into the largest road component. */
internal class RoadStartIndex(private val roads: RoadGraph, mode: TravelMode) {
    private val eligible = findEligibleNodes(
        when (mode) {
            TravelMode.CAR -> roads.carSeconds
            TravelMode.MOTORBIKE -> roads.motorbikeSeconds
            TravelMode.TRANSIT -> error("Only road modes have a road start index")
        },
    )

    fun nearest(point: PointE6): Int? {
        var closest: Int? = null
        var closestMetres = Double.POSITIVE_INFINITY
        for (node in eligible.indices) {
            if (!eligible[node]) continue
            // Latitude separation alone is a lower bound on distance, at over 0.11 m per E6.
            if (abs(roads.latitudes[node] - point.latitude) * 0.11 > closestMetres) continue
            val distance = point.metresTo(roads.point(node))
            if (distance < closestMetres) {
                closest = node
                closestMetres = distance
            }
        }
        return closest
    }

    private fun findEligibleNodes(costs: IntArray): BooleanArray {
        val (reverseOffsets, reverseEdges) = reversedRoads(costs)
        val eligible = BooleanArray(roads.nodeCount)
        if (reverseEdges.isEmpty()) return eligible
        val order = finishingOrder(costs)
        val component = IntArray(roads.nodeCount) { -1 }
        val stack = IntArray(roads.nodeCount)
        var largest = -1
        var largestSize = 0

        // Assign strongly connected components by traversing reversed edges in DFS finishing order.
        for (index in order.lastIndex downTo 0) {
            val root = order[index]
            if (component[root] != -1) continue
            component[root] = root
            stack[0] = root
            var tail = 1
            var head = 0
            while (head < tail) {
                val node = stack[head++]
                for (edge in reverseOffsets[node] until reverseOffsets[node + 1]) {
                    val previous = reverseEdges[edge]
                    if (component[previous] != -1) continue
                    component[previous] = root
                    stack[tail++] = previous
                }
            }
            if (tail > largestSize) {
                largest = root
                largestSize = tail
            }
        }

        // Also keep one-way approaches that feed the main component.
        var head = 0
        var tail = 0
        for (node in component.indices) {
            if (component[node] != largest) continue
            eligible[node] = true
            stack[tail++] = node
        }
        while (head < tail) {
            val node = stack[head++]
            for (edge in reverseOffsets[node] until reverseOffsets[node + 1]) {
                val previous = reverseEdges[edge]
                if (eligible[previous]) continue
                eligible[previous] = true
                stack[tail++] = previous
            }
        }
        return eligible
    }

    private fun finishingOrder(costs: IntArray): IntArray {
        val visited = BooleanArray(roads.nodeCount)
        val order = IntArray(roads.nodeCount)
        val nodes = IntArray(roads.nodeCount)
        val nextEdge = IntArray(roads.nodeCount)
        var finished = 0
        for (root in visited.indices) {
            if (visited[root]) continue
            var depth = 0
            visited[root] = true
            nodes[0] = root
            nextEdge[0] = roads.offsets[root]
            while (depth >= 0) {
                val node = nodes[depth]
                val edge = nextEdge[depth]
                if (edge == roads.offsets[node + 1]) {
                    order[finished++] = node
                    depth--
                    continue
                }
                nextEdge[depth]++
                val target = roads.targets[edge]
                if (costs[edge] == RoadGraph.BLOCKED || visited[target]) continue
                visited[target] = true
                nodes[++depth] = target
                nextEdge[depth] = roads.offsets[target]
            }
        }
        return order
    }

    private fun reversedRoads(costs: IntArray): Pair<IntArray, IntArray> {
        val offsets = IntArray(roads.nodeCount + 1)
        for (edge in costs.indices) {
            if (costs[edge] != RoadGraph.BLOCKED) offsets[roads.targets[edge] + 1]++
        }
        for (node in 1 until offsets.size) offsets[node] += offsets[node - 1]
        val sources = IntArray(offsets.last())
        val cursor = offsets.copyOf()
        for (node in 0 until roads.nodeCount) {
            for (edge in roads.edgesFrom(node)) {
                if (costs[edge] == RoadGraph.BLOCKED) continue
                sources[cursor[roads.targets[edge]]++] = node
            }
        }
        return offsets to sources
    }
}
