package com.cairn.core.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CrashSource
import com.cairn.domain.model.MemorySnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CairnCrashLogRepositoryTest {

    private lateinit var context: Context
    private lateinit var repo: FileCrashLogRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repo = FileCrashLogRepository(context, UnconfinedTestDispatcher())
    }

    @Test
    fun `records crash while redacting HF tokens, bearer headers, emails, and user dirs`() = runTest {
        val raw = "IllegalStateException: Auth Bearer secretToken123 failed for hf_AbCdEfGhIj123456 " +
            "user=alex@example.com path=/data/user/0/com.aistudio.cairn.kqvxzm/files/token"
        val res = repo.recordCrash(
            source = CrashSource.INFERENCE_PROCESS,
            summary = "Failure with hf_SecretToken999 and alex@example.com",
            rawTrace = raw,
        )
        assertTrue(res is AppResult.Success)
        val report = (res as AppResult.Success).data
        assertFalse(report.summary.contains("hf_SecretToken999"))
        assertFalse(report.summary.contains("alex@example.com"))
        assertFalse(report.sanitizedTrace.contains("hf_AbCdEfGhIj123456"))
        assertFalse(report.sanitizedTrace.contains("secretToken123"))
        assertFalse(report.sanitizedTrace.contains("alex@example.com"))
        assertTrue(report.sanitizedTrace.contains("<redacted_hf_token>"))
        assertTrue(report.sanitizedTrace.contains("<redacted_email>"))

        val bundle = repo.buildRedactedBundle(
            device = null,
            memory = MemorySnapshot(appJvmUsedBytes = 42_000_000L),
            battery = BatteryTelemetry(levelPercent = 65),
            benchmarks = listOf(
                BenchmarkSummary(
                    "b1",
                    "m1",
                    "Pixel",
                    tokensPerSec = 14.2,
                    ttftMs = 950L,
                    contextLen = 2048,
                    createdAtMillis = 1L,
                ),
            ),
        )
        assertTrue(bundle.contains("Cairn Local Diagnostics Bundle (Redacted)"))
        assertFalse(bundle.contains("hf_AbCdEfGhIj123456"))
        assertFalse(bundle.contains("secretToken123"))

        repo.acknowledgeAll()
        val observed = repo.observeCrashReports().first()
        assertTrue(observed.all { it.acknowledged })

        repo.clearAll()
        assertEquals(0, repo.observeCrashReports().first().size)
    }

    @Test
    fun `caps stored crash reports at 5 files`() = runTest {
        repo.clearAll()
        repeat(7) { idx ->
            repo.recordCrash(CrashSource.UNCAUGHT_EXCEPTION, "Crash #$idx", "Trace #$idx")
        }
        val stored = repo.observeCrashReports().first()
        assertEquals(5, stored.size)
    }
}
