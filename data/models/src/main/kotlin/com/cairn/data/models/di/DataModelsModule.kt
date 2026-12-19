package com.cairn.data.models.di

import com.cairn.data.models.HuggingFaceAuthRepositoryImpl
import com.cairn.data.models.ModelCatalogRepositoryImpl
import com.cairn.domain.repository.HuggingFaceAuthRepository
import com.cairn.domain.repository.ModelCatalogRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModelsModule {

    @Binds
    @Singleton
    abstract fun bindModelCatalogRepository(impl: ModelCatalogRepositoryImpl): ModelCatalogRepository

    @Binds
    @Singleton
    abstract fun bindHuggingFaceAuthRepository(impl: HuggingFaceAuthRepositoryImpl): HuggingFaceAuthRepository
}
