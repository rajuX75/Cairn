package com.cairn.core.database.di

import android.content.Context
import androidx.room.Room
import com.cairn.core.database.CairnDatabase
import com.cairn.core.database.CairnDatabaseMigrations
import com.cairn.core.database.dao.BenchmarkResultDao
import com.cairn.core.database.dao.ConversationDao
import com.cairn.core.database.dao.DeviceProfileDao
import com.cairn.core.database.dao.DownloadDao
import com.cairn.core.database.dao.InstalledModelDao
import com.cairn.core.database.dao.MessageDao
import com.cairn.core.database.dao.ModelDao
import com.cairn.core.database.dao.PromptPresetDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideCairnDatabase(@ApplicationContext context: Context): CairnDatabase = Room.databaseBuilder(
        context,
        CairnDatabase::class.java,
        CairnDatabase.DATABASE_NAME,
    )
        .addMigrations(*CairnDatabaseMigrations.ALL)
        .build()

    @Provides
    fun provideDeviceProfileDao(db: CairnDatabase): DeviceProfileDao = db.deviceProfileDao()

    @Provides
    fun provideModelDao(db: CairnDatabase): ModelDao = db.modelDao()

    @Provides
    fun provideInstalledModelDao(db: CairnDatabase): InstalledModelDao = db.installedModelDao()

    @Provides
    fun provideDownloadDao(db: CairnDatabase): DownloadDao = db.downloadDao()

    @Provides
    fun provideConversationDao(db: CairnDatabase): ConversationDao = db.conversationDao()

    @Provides
    fun provideMessageDao(db: CairnDatabase): MessageDao = db.messageDao()

    @Provides
    fun providePromptPresetDao(db: CairnDatabase): PromptPresetDao = db.promptPresetDao()

    @Provides
    fun provideBenchmarkResultDao(db: CairnDatabase): BenchmarkResultDao = db.benchmarkResultDao()
}
