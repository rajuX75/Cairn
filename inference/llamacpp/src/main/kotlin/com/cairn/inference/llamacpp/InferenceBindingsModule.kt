package com.cairn.inference.llamacpp

import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.ModelFormat
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultInferenceEngineRegistry @Inject constructor(private val llamaCppEngine: LlamaCppEngine) :
    InferenceEngineRegistry {

    private val engines: List<InferenceEngine> = listOf(llamaCppEngine)

    override fun engineFor(format: ModelFormat): InferenceEngine? =
        engines.firstOrNull { format in it.supportedFormats }

    override fun registeredEngines(): List<InferenceEngine> = engines
}

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceBindingsModule {
    @Binds
    @Singleton
    abstract fun bindNativeBridge(impl: LlamaCppNativeBridge): NativeLlamaBridge

    @Binds
    @Singleton
    abstract fun bindInferenceEngine(impl: LlamaCppEngine): InferenceEngine

    @Binds
    @Singleton
    abstract fun bindEngineRegistry(impl: DefaultInferenceEngineRegistry): InferenceEngineRegistry
}
