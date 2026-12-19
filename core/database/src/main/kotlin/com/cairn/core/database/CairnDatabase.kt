package com.cairn.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.cairn.core.database.dao.BenchmarkResultDao
import com.cairn.core.database.dao.ConversationDao
import com.cairn.core.database.dao.DeviceProfileDao
import com.cairn.core.database.dao.DownloadDao
import com.cairn.core.database.dao.InstalledModelDao
import com.cairn.core.database.dao.MessageDao
import com.cairn.core.database.dao.ModelDao
import com.cairn.core.database.dao.PromptPresetDao
import com.cairn.core.database.entity.BenchmarkResultEntity
import com.cairn.core.database.entity.ConversationEntity
import com.cairn.core.database.entity.ConversationFtsEntity
import com.cairn.core.database.entity.DeviceProfileEntity
import com.cairn.core.database.entity.DownloadEntity
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.core.database.entity.MessageEntity
import com.cairn.core.database.entity.MessageFtsEntity
import com.cairn.core.database.entity.ModelEntity
import com.cairn.core.database.entity.ModelFileEntity
import com.cairn.core.database.entity.PromptPresetEntity

@Database(
    entities = [
        ModelEntity::class,
        ModelFileEntity::class,
        InstalledModelEntity::class,
        DownloadEntity::class,
        ConversationEntity::class,
        ConversationFtsEntity::class,
        MessageEntity::class,
        MessageFtsEntity::class,
        PromptPresetEntity::class,
        BenchmarkResultEntity::class,
        DeviceProfileEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class CairnDatabase : RoomDatabase() {
    abstract fun deviceProfileDao(): DeviceProfileDao
    abstract fun modelDao(): ModelDao
    abstract fun installedModelDao(): InstalledModelDao
    abstract fun downloadDao(): DownloadDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun promptPresetDao(): PromptPresetDao
    abstract fun benchmarkResultDao(): BenchmarkResultDao

    companion object {
        const val DATABASE_NAME = "cairn.db"
    }
}

object CairnFtsQueryFormatter {
    fun formatPrefixQuery(rawInput: String): String {
        val tokens = rawInput
            .trim()
            .split(Regex("\\s+"))
            .map { it.replace(Regex("[^\\p{L}\\p{Nd}_-]"), "") }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" ") { "$it*" }
    }
}
