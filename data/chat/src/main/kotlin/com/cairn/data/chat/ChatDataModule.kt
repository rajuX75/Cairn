package com.cairn.data.chat

import com.cairn.domain.repository.BenchmarkRepository
import com.cairn.domain.repository.ChatRepository
import com.cairn.domain.repository.InferenceRepository
import com.cairn.domain.repository.PromptPresetRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ChatDataModule {
    @Binds
    @Singleton
    abstract fun bindInferenceRepository(impl: InferenceRepositoryImpl): InferenceRepository

    @Binds
    @Singleton
    abstract fun bindBenchmarkRepository(impl: BenchmarkRepositoryImpl): BenchmarkRepository

    @Binds
    @Singleton
    abstract fun bindChatRepository(impl: ChatRepositoryImpl): ChatRepository

    @Binds
    @Singleton
    abstract fun bindPromptPresetRepository(impl: PromptPresetRepositoryImpl): PromptPresetRepository
}
