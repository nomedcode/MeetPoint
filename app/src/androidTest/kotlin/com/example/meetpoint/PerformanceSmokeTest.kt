package com.example.meetpoint

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityFiles
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.FairSearch
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.TravelMode
import java.io.FilterInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipFile
import kotlin.concurrent.thread
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
