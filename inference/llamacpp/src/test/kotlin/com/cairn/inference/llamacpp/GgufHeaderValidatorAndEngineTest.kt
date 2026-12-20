package com.cairn.inference.llamacpp

import com.cairn.domain.error.AppError
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class GgufHeaderValidatorAndEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `reassembles split 4-byte utf8 emoji and strips stop sequence with holdback`() {
        val emojiBytes = "Hi 🚀!<|im_end|>ignored".toByteArray(Charsets.UTF_8)
        val buffer = StreamingUtf8StopBuffer(listOf("<|im_end|>", "<|eot_id|>"))
        val out = StringBuilder()
        // Feed 1 byte at a time to force every multi-byte character and stop sequence across boundaries.
        for (b in emojiBytes) {
            out.append(buffer.pushBytes(byteArrayOf(b)))
        }
        out.append(buffer.flush())

        assertTrue(buffer.hitStopSequence)
        assertEquals("Hi 🚀!", out.toString())
    }

    @Test
    fun `rejects unsafe paths and invalid magic headers`() = runTest {
        val bridge = FakeNativeLlamaBridge()
        val engine = LlamaCppEngine(bridge, UnconfinedTestDispatcher())

        assertFalse(GgufHeaderValidator.isSafePath("../secret.gguf"))
        val badPathEvents = engine.load("../secret.gguf", LoadParams()).toList()
        assertTrue(badPathEvents.last() is LoadState.Failed)

        val badFile = tempFolder.newFile("bad.gguf").apply { writeBytes(ByteArray(32)) }
        val badFileEvents = engine.load(badFile.absolutePath, LoadParams()).toList()
        assertTrue(badFileEvents.last() is LoadState.Failed)
    }

    @Test
    fun `loads valid gguf, merges native metadata, streams tokens, stops before unload`() = runTest {
        val gguf = createMinimalGguf(tempFolder.newFile("tiny.gguf"))
        val bridge = FakeNativeLlamaBridge().apply {
            loadedMeta = NativeLoadedMetadata(
                architecture = "qwen2",
                contextLength = 8192,
                chatTemplate = "{% for m in messages %}{{ m.content }}{% endfor %}",
                description = "Qwen2 Test",
            )
            generatedChunks = listOf("Hello ", "world<|im_end|>extra")
        }
        val engine = LlamaCppEngine(bridge, UnconfinedTestDispatcher())

        val loadEvents = engine.load(gguf.absolutePath, LoadParams(contextLength = 2048)).toList()
        val ready = loadEvents.last() as LoadState.Ready
        assertEquals("qwen2", ready.header.architecture)
        assertEquals(8192, ready.header.contextLength)
        assertNotNull(ready.header.chatTemplate)
        assertEquals(InferenceState.READY, engine.stats().state)

        val genEvents = engine.generate(
            GenerationRequest(
                prompt = "Say hi",
                stopSequences = listOf("<|im_end|>"),
            ),
        ).toList()
        val streamedText = genEvents.filterIsInstance<TokenEvent.Token>().joinToString("") { it.text }
        assertEquals("Hello world", streamedText)
        assertTrue(genEvents.last() is TokenEvent.Done)

        engine.unload()
        assertEquals(listOf("stop", "unload"), bridge.lifecycleCalls.takeLast(2))
        assertEquals(InferenceState.IDLE, engine.stats().state)
    }

    @Test
    fun `maps native decode error codes to AppError`() = runTest {
        val gguf = createMinimalGguf(tempFolder.newFile("err.gguf"))
        val bridge = FakeNativeLlamaBridge().apply {
            generateReturnOverride = LlamaCppNativeBridge.ERR_TOKENIZE_FAILED
        }
        val engine = LlamaCppEngine(bridge, UnconfinedTestDispatcher())
        assertTrue(engine.load(gguf.absolutePath, LoadParams()).toList().last() is LoadState.Ready)

        val events = engine.generate(GenerationRequest(prompt = "fail")).toList()
        val errorEvent = events.last() as TokenEvent.Error
        assertTrue(errorEvent.error is AppError.InvalidModelFile)
    }

    private fun createMinimalGguf(file: File): File {
        val buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("GGUF".toByteArray(Charsets.US_ASCII))
        buf.putInt(3)
        buf.putLong(4L)
        buf.putLong(2L)
        file.writeBytes(buf.array())
        return file
    }

    private class FakeNativeLlamaBridge : NativeLlamaBridge {
        override val isNativeLibraryLoaded: Boolean = true
        override val isLlamaCppCompiled: Boolean = true
        override val backendInfo: String = "fake-llama-b5120"

        var loadedMeta: NativeLoadedMetadata? = null
        var generatedChunks: List<String> = emptyList()
        var generateReturnOverride: Int? = null
        val lifecycleCalls = mutableListOf<String>()

        override fun inspectGgufHeader(modelPath: String): NativeGgufHeader = NativeGgufHeader(
            version = 3,
            tensorCount = 4L,
            metadataKvCount = 2L,
            fileSizeBytes = File(modelPath).length(),
        )

        override fun getLoadedMetadata(handle: Long): NativeLoadedMetadata? = loadedMeta

        override fun getLastLoadError(): String? = null

        override fun loadModel(
            modelPath: String,
            contextLength: Int,
            threadCount: Int,
            useMmap: Boolean,
            gpuLayers: Int,
            kvCacheOrdinal: Int,
            reusePrefix: Boolean,
        ): Long = 42L

        override fun generate(
            handle: Long,
            prompt: String,
            maxTokens: Int,
            temperature: Float,
            topP: Float,
            topK: Int,
            repeatPenalty: Float,
            callback: NativeTokenCallback,
        ): Int {
            generateReturnOverride?.let { return it }
            var count = 0
            for (chunk in generatedChunks) {
                count++
                if (!callback.onTokenBytes(chunk.toByteArray(Charsets.UTF_8), count)) {
                    break
                }
            }
            return count
        }

        override fun stop(handle: Long) {
            lifecycleCalls += "stop"
        }

        override fun unload(handle: Long) {
            lifecycleCalls += "unload"
        }
    }
}
