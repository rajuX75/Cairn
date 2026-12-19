package com.cairn.inference.service

import com.cairn.domain.model.KvCacheType
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Enforces AGENTS.md Section 1 & 3 non-negotiable invariant:
 * inference:* modules never import or invoke any network/socket API and
 * InferenceProcessService runs in the isolated :inference process.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InferenceNetworkIsolationTest {

    @Test
    fun `no inference module source imports network or socket APIs`() {
        val forbiddenTokens = listOf(
            "import okhttp",
            "import retrofit",
            "import java.net.",
            "import javax.net.",
            "import android.net.",
            "HttpURLConnection",
            "java.net.Socket",
            "ServerSocket",
            "DatagramSocket",
        )

        val repoRoot = locateRepoRoot()
        val inferenceDirs = listOf("api", "llamacpp", "service").map { File(repoRoot, "inference/$it/src/main") }
        val checkedFiles = inferenceDirs.flatMap { dir ->
            dir.walkTopDown()
                .filter { file ->
                    val path = file.invariantSeparatorsPath
                    val isUpstreamExample = path.contains("/third_party/llama.cpp/examples/") ||
                        path.contains("/third_party/llama.cpp/tests/")
                    file.isFile &&
                        !isUpstreamExample &&
                        (file.extension == "kt" || file.extension == "cpp" || file.extension == "h")
                }
                .toList()
        }
        assertTrue("Expected inference main source files to exist", checkedFiles.isNotEmpty())

        checkedFiles.forEach { file ->
            val content = file.readText()
            forbiddenTokens.forEach { token ->
                assertFalse(
                    "Forbidden network symbol '$token' found in ${file.path}",
                    content.contains(token),
                )
            }
        }
    }

    @Test
    fun `inference service manifest isolates service into inference process without network`() {
        val repoRoot = locateRepoRoot()
        val manifest = File(repoRoot, "inference/service/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:process=\":inference\""))
        assertTrue(manifest.contains("android:foregroundServiceType=\"specialUse\""))
        assertFalse(manifest.contains("android.permission.INTERNET"))
    }

    @Test
    fun `runtime load generate stop unload completes with zero JVM socket or network lookups`() = runTest {
        val socketSelectCalls = AtomicInteger(0)
        val previousProxySelector = ProxySelector.getDefault()
        ProxySelector.setDefault(
            object : ProxySelector() {
                override fun select(uri: URI?): MutableList<Proxy> {
                    socketSelectCalls.incrementAndGet()
                    throw SecurityException("Network access prohibited in :inference: $uri")
                }

                override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
            },
        )
        try {
            val transport = InMemoryIsolatedInferenceTransport()
            val gateway = ServiceInferenceGateway(transport)

            val loadEvents = gateway.load(
                modelPath = "/private/models/tiny.gguf",
                params = LoadParams(
                    contextLength = 2048,
                    threadCount = 4,
                    useMmap = true,
                    gpuLayers = 0,
                    kvCacheType = KvCacheType.F16,
                ),
            ).toList()

            assertTrue(loadEvents.last() is LoadState.Ready)
            assertEquals(InferenceState.READY, gateway.statusState.value.state)

            val tokenEvents = gateway.generate(
                GenerationRequest(
                    prompt = "<|user|>Hello offline<|end|>",
                    maxTokens = 8,
                    temperature = 0.2f,
                    topP = 0.9f,
                    topK = 40,
                    repeatPenalty = 1.1f,
                ),
            ).toList()

            assertTrue(tokenEvents.any { it is TokenEvent.Token })
            assertTrue(tokenEvents.last() is TokenEvent.Done)

            gateway.stop()
            gateway.unload()
            assertEquals(InferenceState.IDLE, gateway.statusState.value.state)
            assertEquals(0, socketSelectCalls.get())
        } finally {
            ProxySelector.setDefault(previousProxySelector)
        }
    }

    private class InMemoryIsolatedInferenceTransport : InferenceBinderTransport {
        private var callback: IInferenceCallback? = null

        private val stubService = object : IInferenceService.Stub() {
            override fun registerCallback(callback: IInferenceCallback?) {
                this@InMemoryIsolatedInferenceTransport.callback = callback
            }

            override fun unregisterCallback(callback: IInferenceCallback?) {
                if (this@InMemoryIsolatedInferenceTransport.callback === callback) {
                    this@InMemoryIsolatedInferenceTransport.callback = null
                }
            }

            override fun loadModel(
                modelPath: String,
                shardPaths: Array<out String>?,
                contextLength: Int,
                threads: Int,
                useMmap: Boolean,
                gpuLayers: Int,
                kvCacheOrdinal: Int,
            ) {
                callback?.onLoadProgress(0.5f, "Mapping GGUF weights")
                callback?.onLoadReady(
                    3,
                    12L,
                    18L,
                    512_000_000L,
                    "llama",
                    contextLength,
                    "",
                    "CPU offline",
                )
            }

            override fun generate(
                prompt: String,
                maxTokens: Int,
                temperature: Float,
                topP: Float,
                topK: Int,
                repeatPenalty: Float,
                stopSequences: Array<out String>?,
                reuseKvPrefix: Boolean,
            ) {
                callback?.onToken("Local ", 10)
                callback?.onToken("only.", 11)
                callback?.onGenerationDone(2, 24.0, 45L, 12, 0)
            }

            override fun stopGeneration() {
                callback?.onStatusChanged(InferenceState.READY.name, null, null)
            }

            override fun unloadModel() {
                callback?.onStatusChanged(InferenceState.IDLE.name, null, "UNLOADED_USER_REQUEST")
            }

            override fun setIdleTimeoutMinutes(minutes: Int) = Unit

            override fun getBackendInfo(): String = "CPU offline"
        }

        override suspend fun connect(callback: IInferenceCallback, onRemoteDied: () -> Unit): IInferenceService {
            this.callback = callback
            return stubService
        }

        override fun disconnect(callback: IInferenceCallback) {
            if (this.callback === callback) {
                this.callback = null
            }
        }
    }

    private fun locateRepoRoot(): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) {
            dir = dir.parentFile
        }
        return requireNotNull(dir) { "Could not locate repository root from working directory" }
    }
}
