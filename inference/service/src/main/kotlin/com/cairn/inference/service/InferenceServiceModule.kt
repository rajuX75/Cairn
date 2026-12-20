package com.cairn.inference.service

import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.llamacpp.LlamaCppInferenceEngine
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceServiceBindingsModule {
    @Binds
    @Singleton
    abstract fun bindInferenceGateway(impl: InProcessInferenceGateway): InferenceGateway
}

@Module
@InstallIn(SingletonComponent::class)
object InferenceServiceModule {
    @Provides
    @Singleton
    fun provideInferenceEngineRegistry(llamaCppEngine: LlamaCppInferenceEngine): InferenceEngineRegistry =
        object : InferenceEngineRegistry {
            private val engines: List<InferenceEngine> = listOf(llamaCppEngine)

            override fun engineFor(format: ModelFormat): InferenceEngine? =
                engines.firstOrNull { format in it.supportedFormats }

            override fun registeredEngines(): List<InferenceEngine> = engines
        }
}
