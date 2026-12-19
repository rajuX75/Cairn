package com.cairn.data.downloads.di

import android.content.Context
import androidx.work.WorkManager
import com.cairn.data.downloads.DownloadRepositoryImpl
import com.cairn.data.downloads.DownloadWorkScheduler
import com.cairn.data.downloads.LibraryRepositoryImpl
import com.cairn.data.downloads.StorageRepositoryImpl
import com.cairn.data.downloads.WorkManagerDownloadWorkScheduler
import com.cairn.domain.repository.DownloadRepository
import com.cairn.domain.repository.LibraryRepository
import com.cairn.domain.repository.StorageRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataDownloadsBindingsModule {
    @Binds
    @Singleton
    abstract fun bindDownloadRepository(impl: DownloadRepositoryImpl): DownloadRepository

    @Binds
    @Singleton
    abstract fun bindLibraryRepository(impl: LibraryRepositoryImpl): LibraryRepository

    @Binds
    @Singleton
    abstract fun bindStorageRepository(impl: StorageRepositoryImpl): StorageRepository

    @Binds
    @Singleton
    abstract fun bindDownloadWorkScheduler(impl: WorkManagerDownloadWorkScheduler): DownloadWorkScheduler
}

@Module
@InstallIn(SingletonComponent::class)
object DataDownloadsModule {
    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)
}
