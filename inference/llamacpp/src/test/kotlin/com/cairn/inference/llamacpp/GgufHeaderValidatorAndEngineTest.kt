package com.cairn.inference.llamacpp

import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.KvCacheType
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GgufHeaderValidatorAndEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `valid GGUF v3 header bytes parse accurately`() {
        val header = buildGgufHeaderBytes(version = 3, tensorCount = 128L, kvCount = 24L)
        val result = GgufHeaderValidator.inspectBytes(header, totalFileSize = 1024L)
        assertTrue(result is AppResult.Success)
        val summary = (result as AppResult.Success).data
        assertEquals(3, summary.version)
        assertEquals(128L, summary.tensorCount)
        assertEquals(24L, summary.metadataKvCount)
        assertEquals(1024L, summary.fileSizeBytes)
    }

    @Test
    fun `extracts architecture context length and chat template from GGUF KV block`() {
        val bytes = buildGgufWithKv(
            "general.architecture" to "llama",
            "tokenizer.chat_template" to "{% for m in messages %}<|start_header_id|>{{ m.role }}{% endfor %}",
        )
        val result = GgufHeaderValidator.inspectBytes(bytes, totalFileSize = bytes.size.toLong())
        assertTrue(result is AppResult.Success)
        val summary = (result as AppResult.Success).data
        assertEquals("llama", summary.architecture)
        assertTrue(summary.chatTemplate?.contains("<|start_header_id|>") == true)
    }

    @Test
    fun `validateShardGroup rejects missing shard and sums valid shard sizes`() {
        val s1 = tempFolder.newFile("model-00001-of-00002.gguf").apply {
            writeBytes(buildGgufHeaderBytes(version = 3, tensorCount = 4L, kvCount = 1L))
        }
        val missing = GgufHeaderValidator.validateShardGroup(
            primaryPath = s1.absolutePath,
            shardPaths = listOf(s1.absolutePath, "${s1.parent}/model-00002-of-00002.gguf"),
        )
        assertTrue(missing is AppResult.Failure)

        val s2 = tempFolder.newFile("model-00002-of-00002.gguf").apply {
            writeBytes(buildGgufHeaderBytes(version = 3, tensorCount = 4L, kvCount = 1L))
        }
        val valid = GgufHeaderValidator.validateShardGroup(
            primaryPath = s1.absolutePath,
            shardPaths = listOf(s1.absolutePath, s2.absolutePath),
        )
        assertTrue(valid is AppResult.Success)
        assertEquals(48L, (valid as AppResult.Success).data.fileSizeBytes)
    }

    @Test
    fun `rejects path traversal and non-gguf extensions`() {
        val traversal = GgufHeaderValidator.validatePath("/data/../etc/passwd.gguf")
        assertTrue(traversal is AppError.InvalidModelFile)

        val wrongExt = GgufHeaderValidator.validatePath("/models/weights.safetensors")
        assertTrue(wrongExt is AppError.InvalidModelFile)
    }

    @Test
    fun `rejects invalid magic bytes and unsupported GGUF version`() {
        val badMagic = ByteArray(24) { 0x41 }
        assertTrue(GgufHeaderValidator.inspectBytes(badMagic) is AppResult.Failure)

        val v1Header = buildGgufHeaderBytes(version = 1, tensorCount = 10L, kvCount = 5L)
        val v1Result = GgufHeaderValidator.inspectBytes(v1Header)
        assertTrue(v1Result is AppResult.Failure)
        assertTrue((v1Result as AppResult.Failure).error is AppError.UnsupportedArchitecture)
    }

    @Test
    fun `engine propagates kvCacheType, merges native metadata, streams tokens, stops cooperatively, and unloads`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val ggufFile = tempFolder.newFile("tiny-test.gguf").apply {
                writeBytes(buildGgufHeaderBytes(version = 3, tensorCount = 12L, kvCount = 4L))
            }
            val fakeBridge = FakeNativeBridge(
                compiledIn = true,
                metadata = LoadedModelMetadata(
                    architecture = "qwen2",
                    trainContextLength = 32768,
                    chatTemplate = "<|im_start|>user\n",
                ),
            )
            val engine = LlamaCppEngine(fakeBridge, dispatcher)

            val loadEvents = engine.load(
                ggufFile.absolutePath,
                LoadParams(kvCacheType = KvCacheType.Q8_0, threadCount = 4),
            ).toList()
            val ready = loadEvents.last() as LoadState.Ready
            assertEquals(KvCacheType.Q8_0.ordinal, fakeBridge.lastKvOrdinal)
            assertEquals("qwen2", ready.header.architecture)
            assertEquals(32768, ready.header.contextLength)
            assertEquals("<|im_start|>user\n", ready.header.chatTemplate)

            val tokenEvents = engine.generate(GenerationRequest(prompt = "Hello Cairn")).toList()
            val tokens = tokenEvents.filterIsInstance<TokenEvent.Token>().joinToString("") { it.text }
            assertEquals("Hello offline world", tokens)
            assertTrue(tokenEvents.last() is TokenEvent.Done)

            engine.stop()
            assertTrue(fakeBridge.stopped.get())

            engine.unload()
            assertTrue(fakeBridge.unloaded)
        }

    @Test
    fun `streaming UTF-8 decoder reassembles split 4-byte emoji without replacement chars`() {
        val decoder = StreamingUtf8Decoder()
        val emojiBytes = "Hi 🚀!".toByteArray(Charsets.UTF_8)
        val firstHalf = emojiBytes.copyOfRange(0, 5) // "Hi " + first 2 bytes of rocket emoji
        val secondHalf = emojiBytes.copyOfRange(5, emojiBytes.size) // remaining 2 bytes + "!"
        val assembled = decoder.decodeChunk(firstHalf) + decoder.decodeChunk(secondHalf) + decoder.flush()
        assertEquals("Hi 🚀!", assembled)
    }

    @Test
    fun `stop sequence filter holds back partial prefixes and strips matched stop tokens`() {
        val filter = StopSequenceFilter(listOf("<|im_end|>", "<|eot_id|>"))
        val emitted = StringBuilder()
        emitted.append(filter.push("Answer: 42"))
        emitted.append(filter.push("<|im_"))
        assertTrue(!filter.matchedStop)
        assertEquals("Answer: 42", emitted.toString())

        emitted.append(filter.push("end|>trailing"))
        assertTrue(filter.matchedStop)
        assertEquals("Answer: 42", emitted.toString())
        assertEquals("", filter.flush())
    }

    @Test
    fun `engine suppresses stop sequence tokens across byte chunks`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ggufFile = tempFolder.newFile("stop-test.gguf").apply {
            writeBytes(buildGgufHeaderBytes(version = 3, tensorCount = 12L, kvCount = 4L))
        }
        val fakeBridge = FakeNativeBridge(
            compiledIn = true,
            emittedChunks = listOf("Sure!", "<|im_", "end|>", "ignored"),
        )
        val engine = LlamaCppEngine(fakeBridge, dispatcher)
        engine.load(ggufFile.absolutePath, LoadParams()).toList()

        val events = engine.generate(
            GenerationRequest(prompt = "Test", stopSequences = listOf("<|im_end|>")),
        ).toList()
        val text = events.filterIsInstance<TokenEvent.Token>().joinToString("") { it.text }
        assertEquals("Sure!", text)
        assertTrue(fakeBridge.stopped.get())
    }

    @Test
    fun `unload invokes stop before native unload`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ggufFile = tempFolder.newFile("unload-order.gguf").apply {
            writeBytes(buildGgufHeaderBytes(version = 3, tensorCount = 12L, kvCount = 4L))
        }
        val fakeBridge = FakeNativeBridge(compiledIn = true)
        val engine = LlamaCppEngine(fakeBridge, dispatcher)
        engine.load(ggufFile.absolutePath, LoadParams()).toList()

        engine.unload()
        assertEquals(listOf("stop", "unload"), fakeBridge.lifecycleCalls)
    }

    @Test
    fun `load failure surfaces native detail and speech model guidance`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ggufFile = tempFolder.newFile("Qwen3-ASR-1.7B-Q4_K_M.gguf").apply {
            writeBytes(buildGgufHeaderBytes(version = 3, tensorCount = 12L, kvCount = 4L))
        }
        val fakeBridge = FakeNativeBridge(
            compiledIn = true,
            loadReturnHandle = 0L,
            lastErrorMessage = "llama_init_from_model failed for architecture 'qwen3asr' at n_ctx=4096.",
        )
        val engine = LlamaCppEngine(fakeBridge, dispatcher)
        val events = engine.load(ggufFile.absolutePath, LoadParams(contextLength = 4096)).toList()
        val failed = events.last() as LoadState.Failed
        val detail = failed.error.technicalDetail.orEmpty()
        assertTrue(detail.contains("qwen3asr"))
        assertTrue(detail.contains("speech recognition (ASR)", ignoreCase = true))
        assertTrue(fakeBridge.observedContexts.contains(512))
    }

    private fun buildGgufHeaderBytes(version: Int, tensorCount: Long, kvCount: Long): ByteArray {
        val buffer = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(0x46554747) // "GGUF"
        buffer.putInt(version)
        buffer.putLong(tensorCount)
        buffer.putLong(kvCount)
        return buffer.array()
    }

    private fun buildGgufWithKv(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeLeInt(v: Int) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }
        fun writeLeLong(v: Long) {
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        }
        fun writeString(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            writeLeLong(bytes.size.toLong())
            out.write(bytes)
        }
        writeLeInt(0x46554747)
        writeLeInt(3)
        writeLeLong(16L)
        writeLeLong(entries.size.toLong())
        entries.forEach { (key, value) ->
            writeString(key)
            writeLeInt(8) // GGUF_TYPE_STRING
            writeString(value)
        }
        return out.toByteArray()
    }

    private class FakeNativeBridge(
        private val compiledIn: Boolean,
        private val metadata: LoadedModelMetadata? = null,
        private val emittedChunks: List<String> = listOf("Hello ", "offline ", "world"),
        private val loadReturnHandle: Long = 42L,
        private val lastErrorMessage: String? = null,
    ) : NativeLlamaBridge {
        override val isLibraryLoaded: Boolean = true
        override val loadFailureReason: String? = null
        var unloaded: Boolean = false
        var lastKvOrdinal: Int = -1
        val observedContexts = mutableListOf<Int>()
        val stopped = AtomicBoolean(false)
        val lifecycleCalls = mutableListOf<String>()

        override fun isLlamaCppCompiled(): Boolean = compiledIn
        override fun getBackendInfo(): String = "fake-test-bridge"
        override fun getLastLoadError(): String? = lastErrorMessage
        override fun inspectGgufHeader(path: String): LongArray = longArrayOf(3L, 12L, 4L, 24L)
        override fun getLoadedMetadata(handle: Long): LoadedModelMetadata? = metadata
        override fun loadModel(
            path: String,
            contextLength: Int,
            threads: Int,
            useMmap: Boolean,
            gpuLayers: Int,
            kvCacheOrdinal: Int,
            reusePrefix: Boolean,
        ): Long {
            lastKvOrdinal = kvCacheOrdinal
            observedContexts += contextLength
            return loadReturnHandle
        }

        override fun generate(
            handle: Long,
            prompt: String,
            maxTokens: Int,
            temperature: Float,
            topP: Float,
            topK: Int,
            repeatPenalty: Float,
            callback: TokenStreamCallback,
        ): Int {
            var count = 0
            for ((index, chunk) in emittedChunks.withIndex()) {
                val keepGoing = callback.onTokenBytes(chunk.toByteArray(Charsets.UTF_8), index + 1)
                count++
                if (!keepGoing) break
            }
            return count
        }

        override fun stop(handle: Long) {
            stopped.set(true)
            lifecycleCalls += "stop"
        }

        override fun unload(handle: Long) {
            unloaded = true
            lifecycleCalls += "unload"
        }
    }
}
