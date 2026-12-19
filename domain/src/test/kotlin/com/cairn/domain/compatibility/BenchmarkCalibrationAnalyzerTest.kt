package com.cairn.domain.compatibility

import com.cairn.domain.model.BenchmarkSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkCalibrationAnalyzerTest {

    private val analyzer = BenchmarkCalibrationAnalyzer(CompatibilityEvaluator())

    @Test
    fun `reference device matrix meets 90 percent calibrated label agreement`() {
        val rows = analyzer.evaluateReferenceMatrix()
        assertEquals(11, rows.size)
        val matched = rows.count { it.matched }
        val mismatches = rows.filterNot { it.matched }
            .joinToString("; ") {
                "${it.deviceName}/${it.modelName}: expected=${it.expectedLabel}, actual=${it.actualLabel}"
            }
        assertTrue(
            "Expected >= 90% matrix agreement (matched $matched/${rows.size}). Mismatches: $mismatches",
            matched * 10 >= rows.size * 9,
        )
    }

    @Test
    fun `summarizes benchmark throughput and TTFT against Section 27 5000ms target`() {
        val rows = analyzer.evaluateReferenceMatrix()
        val fastRun = analyzer.summarize(
            benchmarks = listOf(
                BenchmarkSummary(
                    "1",
                    "m1",
                    "Pixel",
                    tokensPerSec = 14.2,
                    ttftMs = 920L,
                    contextLen = 2048,
                    createdAtMillis = 10L,
                ),
                BenchmarkSummary(
                    "2",
                    "m1",
                    "Pixel",
                    tokensPerSec = 11.8,
                    ttftMs = 1480L,
                    contextLen = 2048,
                    createdAtMillis = 20L,
                ),
                BenchmarkSummary(
                    "3",
                    "m1",
                    "Pixel",
                    tokensPerSec = 13.0,
                    ttftMs = 1100L,
                    contextLen = 2048,
                    createdAtMillis = 30L,
                ),
            ),
            matrixRows = rows,
        )
        assertEquals(3, fastRun.totalRuns)
        assertEquals(13.0, fastRun.averageTokensPerSec, 0.01)
        assertEquals(1100L, fastRun.medianTtftMs)
        assertTrue(fastRun.meetsTtftTarget)
        assertTrue(fastRun.agreementPercent >= 90)

        val slowRun = analyzer.summarize(
            benchmarks = listOf(
                BenchmarkSummary(
                    "4",
                    "m2",
                    "Entry",
                    tokensPerSec = 2.1,
                    ttftMs = 6400L,
                    contextLen = 1024,
                    createdAtMillis = 40L,
                ),
            ),
            matrixRows = rows,
        )
        assertEquals(6400L, slowRun.medianTtftMs)
        assertFalse(slowRun.meetsTtftTarget)
    }
}
