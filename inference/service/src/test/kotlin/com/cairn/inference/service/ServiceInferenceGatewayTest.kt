package com.cairn.inference.service

import com.cairn.domain.error.AppError
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServiceInferenceGatewayTest {

    @Test
    fun `gateway delegates load, generate, stop, and unload across Binder interface`() = runTest {
        val fakeService = FakeBinderService()
        val transport = object : InferenceBinderTransport {
            override suspend fun connect(callback: IInferenceCallback, onRemoteDied: () -> Unit): IInferenceService {
                fakeService.registeredCallback = callback
                return fakeService
            }

            override fun disconnect(callback: IInferenceCallback) = Unit
        }
        val gateway = ServiceInferenceGateway(transport)

        val loadEvents = gateway.load("/data/models/qwen.gguf", LoadParams(contextLength = 2048)).toList()
        assertTrue(loadEvents.last() is LoadState.Ready)
        assertEquals(InferenceState.READY, gateway.statusState.value.state)

        val tokenEvents = gateway.generate(GenerationRequest(prompt = "Hi")).toList()
        assertEquals(
            "Local reply",
            tokenEvents.filterIsInstance<TokenEvent.Token>().joinToString("") { it.text },
        )
        assertTrue(tokenEvents.last() is TokenEvent.Done)

        gateway.stop()
        assertTrue(fakeService.stopCalled)

        gateway.unload()
        assertTrue(fakeService.unloadCalled)
        assertEquals(InferenceState.IDLE, gateway.statusState.value.state)
        assertNull(gateway.statusState.value.lastHeader)
    }

    @Test
    fun `remote inference process death surfaces EngineCrash error without crashing gateway`() = runTest {
        lateinit var triggerDeath: () -> Unit
        val fakeService = FakeBinderService()
        val transport = object : InferenceBinderTransport {
            override suspend fun connect(callback: IInferenceCallback, onRemoteDied: () -> Unit): IInferenceService {
                fakeService.registeredCallback = callback
                triggerDeath = onRemoteDied
                return fakeService
            }

            override fun disconnect(callback: IInferenceCallback) = Unit
        }
        val gateway = ServiceInferenceGateway(transport)
        gateway.load("/data/models/qwen.gguf", LoadParams()).toList()

        triggerDeath.invoke()

        assertEquals(InferenceState.ERROR, gateway.statusState.value.state)
        assertTrue(gateway.statusState.value.lastError is AppError.EngineCrash)
    }

    private class FakeBinderService : IInferenceService.Stub() {
        var registeredCallback: IInferenceCallback? = null
        var stopCalled: Boolean = false
        var unloadCalled: Boolean = false

        override fun registerCallback(callback: IInferenceCallback?) {
            registeredCallback = callback
        }

        override fun unregisterCallback(callback: IInferenceCallback?) = Unit

        override fun loadModel(
            modelPath: String?,
            shardPaths: Array<out String>?,
            contextLength: Int,
            threadCount: Int,
            useMmap: Boolean,
            gpuLayers: Int,
            kvCacheOrdinal: Int,
        ) {
            registeredCallback?.onLoadProgress(0.5f, "Mapping weights")
            registeredCallback?.onLoadReady(3, 64L, 12L, 1024L, "llama", 4096, null, "cpu-neon")
        }

        override fun generate(
            prompt: String?,
            maxTokens: Int,
            temperature: Float,
            topP: Float,
            topK: Int,
            repeatPenalty: Float,
            stopSequences: Array<out String>?,
            reuseKvPrefix: Boolean,
        ) {
            registeredCallback?.onToken("Local ", 1)
            registeredCallback?.onToken("reply", 2)
            registeredCallback?.onGenerationDone(2, 18.5, 42L, 12, 4)
        }

        override fun stopGeneration() {
            stopCalled = true
        }

        override fun unloadModel() {
            unloadCalled = true
        }

        override fun setIdleTimeoutMinutes(minutes: Int) = Unit

        override fun getBackendInfo(): String = "cpu-neon"
    }
}
