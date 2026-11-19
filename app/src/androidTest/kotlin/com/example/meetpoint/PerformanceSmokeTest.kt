package com.example.meetpoint

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityFiles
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
    fun loadsCityAndRanksFourFriendsWithinDemoBudgets() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val assetDirectory = "cities/jabodetabek"
        val assetBytes = ZipFile(context.applicationInfo.sourceDir).use { apk ->
            listOf("roads.bin", "venues.bin", "places.bin").sumOf { name ->
                checkNotNull(apk.getEntry("assets/$assetDirectory/$name")).size
            }
        }
        val friends = listOf(
            Origin(786_967, TravelMode.CAR), Origin(543_091, TravelMode.MOTORBIKE),
            Origin(551_647, TravelMode.CAR), Origin(324_823, TravelMode.MOTORBIKE),
        )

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
            val loadStart = SystemClock.elapsedRealtimeNanos()
            val city = CityFiles.read(City.JABODETABEK) { name ->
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
                }
            }
            val loadMs = (SystemClock.elapsedRealtimeNanos() - loadStart) / NANOS_PER_MILLISECOND
            peakManaged.accumulateAndGet(managedBytes(), ::maxOf)
            val loadedNative = Debug.getNativeHeapAllocatedSize()

            val searchStart = SystemClock.elapsedRealtimeNanos()
            val result = FairSearch.rank(city, friends)
            val searchMs = (SystemClock.elapsedRealtimeNanos() - searchStart) / NANOS_PER_MILLISECOND
            peakManaged.accumulateAndGet(managedBytes(), ::maxOf)
            val nativeDelta = (maxOf(loadedNative, Debug.getNativeHeapAllocatedSize()) - initialNative)
                .coerceAtLeast(0)
            val engineBytes = peakManaged.get() - initialManaged + nativeDelta
            val evidence = "assetsBytes=$assetBytes cityLoadMs=$loadMs fourFriendSearchMs=$searchMs " +
                "assetReadMs=${assetReadNanos / NANOS_PER_MILLISECOND} incrementalEngineBytes=$engineBytes " +
                "checkedEdges=${result.checkedEdges} venues=${result.venues.size}"
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$evidence\n") })
            assertTrue(evidence, result.venues.size == 5)
            assertTrue(evidence, loadMs <= 2_000)
            assertTrue(evidence, searchMs <= 1_000)
            assertTrue(evidence, engineBytes <= 150_000_000)
        } finally {
            sampling.set(false)
            sampler.join()
        }
    }

    private fun managedBytes(): Long = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }

    private companion object {
        const val NANOS_PER_MILLISECOND = 1_000_000.0
    }
}
