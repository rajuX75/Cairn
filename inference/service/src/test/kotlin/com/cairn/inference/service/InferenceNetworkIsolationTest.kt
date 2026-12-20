package com.cairn.inference.service

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the zero-network isolation invariant across all Cairn `:inference:*` Kotlin sources.
 */
class InferenceNetworkIsolationTest {

    @Test
    fun `inference modules contain zero network or socket imports`() {
        val forbidden = listOf(
            "import java.net.",
            "import javax.net.",
            "import okhttp3.",
            "import retrofit2.",
            "android.permission.INTERNET",
        )
        val root = findInferenceRoot()
        val violations = mutableListOf<String>()

        root.walkTopDown()
            .filter { file ->
                file.isFile &&
                    !file.path.contains("/build/") &&
                    !file.path.contains("/third_party/") &&
                    !file.path.contains("/src/test/") &&
                    (file.extension == "kt" || file.name == "AndroidManifest.xml")
            }
            .forEach { file ->
                val text = file.readText()
                for (token in forbidden) {
                    if (text.contains(token)) {
                        violations += "${file.path} contains forbidden token '$token'"
                    }
                }
            }

        assertTrue("Network isolation violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    private fun findInferenceRoot(): File {
        var current = File(System.getProperty("user.dir") ?: ".")
        repeat(4) {
            val candidate = if (current.name == "inference") current else File(current, "inference")
            if (candidate.isDirectory) return candidate
            current = current.parentFile ?: return candidate
        }
        return File("inference")
    }
}
