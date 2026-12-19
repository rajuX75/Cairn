package com.cairn.core.device

import android.content.Context
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidDeviceDiagnosticsRepositoryTest {

    @Test
    fun `captures memory and battery snapshots and clears transient cache safely`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val repo = AndroidDeviceDiagnosticsRepository(
            context = context,
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        val tempCacheFile = File(context.cacheDir, "stale_http_cache.tmp").apply { writeText("cached") }
        val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
        val modelWeightFile = File(modelsDir, "keep_model.gguf").apply { writeText("weights") }

        val battery = repo.captureBatteryTelemetry()
        assertTrue(battery.levelPercent in 0..100)

        repo.recordMemoryTrimLevel(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        val afterTrim = repo.trimCaches()
        assertNotNull(afterTrim.lastTrimLevel)
        assertTrue(afterTrim.capturedAtMillis > 0L)
        assertFalse("Transient cache dir entries should be cleared", tempCacheFile.exists())
        assertTrue("Installed models inside filesDir must never be deleted on trimCaches", modelWeightFile.exists())
        assertTrue(BatteryManager.BATTERY_PROPERTY_CAPACITY >= 0)
    }
}
