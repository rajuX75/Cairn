package com.cairn.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.cairn.core.database.entity.BenchmarkResultEntity
import com.cairn.core.database.entity.ConversationEntity
import com.cairn.core.database.entity.DeviceProfileEntity
import com.cairn.core.database.entity.DownloadEntity
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.core.database.entity.MessageEntity
import com.cairn.core.database.entity.ModelEntity
import com.cairn.core.database.entity.ModelFileEntity
import com.cairn.core.database.entity.PromptPresetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceProfileDao {
    @Query("SELECT * FROM device_profile ORDER BY captured_at DESC LIMIT 1")
    fun observeLatest(): Flow<DeviceProfileEntity?>

    @Query("SELECT * FROM device_profile ORDER BY captured_at DESC LIMIT 1")
    suspend fun getLatest(): DeviceProfileEntity?

    @Upsert
    suspend fun upsert(profile: DeviceProfileEntity)
}

@Dao
@Suppress("TooManyFunctions")
interface ModelDao {
    @Query("SELECT * FROM model ORDER BY last_synced DESC")
    fun observeAll(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM model WHERE repo_id = :repoId LIMIT 1")
    suspend fun getByRepoId(repoId: String): ModelEntity?

    @Query("SELECT * FROM model WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ModelEntity?

    @Query("SELECT * FROM model WHERE repo_id = :repoId LIMIT 1")
    fun observeByRepoId(repoId: String): Flow<ModelEntity?>

    @Query(
        """
        SELECT * FROM model
        WHERE (:query = '' OR repo_id LIKE '%' || :query || '%'
            OR name LIKE '%' || :query || '%'
            OR author LIKE '%' || :query || '%'
            OR tags_json LIKE '%' || :query || '%')
        ORDER BY downloads DESC, last_synced DESC
        LIMIT :limit
        """,
    )
    suspend fun searchCached(query: String, limit: Int): List<ModelEntity>

    @Upsert
    suspend fun upsert(model: ModelEntity)

    @Upsert
    suspend fun upsertAll(models: List<ModelEntity>)

    @Upsert
    suspend fun upsertFiles(files: List<ModelFileEntity>)

    @Query("SELECT * FROM model_file WHERE id = :id LIMIT 1")
    suspend fun getFileById(id: String): ModelFileEntity?

    @Query("SELECT * FROM model_file WHERE model_id = :modelId ORDER BY shard_index ASC, path ASC")
    suspend fun getFilesForModel(modelId: String): List<ModelFileEntity>

    @Query("SELECT * FROM model_file WHERE model_id = :modelId ORDER BY shard_index ASC, path ASC")
    fun observeFilesForModel(modelId: String): Flow<List<ModelFileEntity>>

    @Query(
        """
        DELETE FROM model_file
        WHERE model_id = :modelId
          AND id NOT IN (:keepIds)
          AND id NOT IN (SELECT model_file_id FROM download)
        """,
    )
    suspend fun deleteStaleUnusedFiles(modelId: String, keepIds: List<String>)

    @Query("SELECT COUNT(*) FROM model")
    suspend fun countCached(): Int

    @Query(
        """
        DELETE FROM model_file
        WHERE id NOT IN (SELECT model_file_id FROM download)
          AND model_id NOT IN (SELECT model_id FROM installed_model)
        """,
    )
    suspend fun deleteUnreferencedModelFiles()

    @Query(
        """
        DELETE FROM model
        WHERE id NOT IN (SELECT model_id FROM installed_model)
          AND id NOT IN (
              SELECT DISTINCT mf.model_id FROM model_file mf
              INNER JOIN download d ON d.model_file_id = mf.id
          )
        """,
    )
    suspend fun deleteUninstalledUnreferencedModels()

    @Transaction
    suspend fun clearUnreferencedCatalog() {
        deleteUnreferencedModelFiles()
        deleteUninstalledUnreferencedModels()
    }
}

@Dao
interface InstalledModelDao {
    @Query("SELECT * FROM installed_model ORDER BY is_default DESC, installed_at DESC")
    fun observeInstalled(): Flow<List<InstalledModelEntity>>

    @Query("SELECT * FROM installed_model ORDER BY is_default DESC, installed_at DESC")
    suspend fun getAllInstalled(): List<InstalledModelEntity>

    @Query("SELECT * FROM installed_model WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): InstalledModelEntity?

    @Query("SELECT * FROM installed_model WHERE file_group_id = :groupId LIMIT 1")
    suspend fun getByGroupId(groupId: String): InstalledModelEntity?

    @Upsert
    suspend fun upsert(model: InstalledModelEntity)

    @Query("UPDATE installed_model SET is_default = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setDefaultModel(id: String)

    @Query(
        "UPDATE installed_model SET status = :status, verified_at = :verifiedAt, " +
            "sha256_verified = :sha256Verified WHERE id = :id",
    )
    suspend fun updateVerification(id: String, status: String, verifiedAt: Long?, sha256Verified: Boolean)

    @Query("UPDATE installed_model SET inference_config_json = :configJson WHERE id = :id")
    suspend fun updateInferenceConfig(id: String, configJson: String?)

    @Query("DELETE FROM installed_model WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM download ORDER BY created_at ASC")
    suspend fun getAll(): List<DownloadEntity>

    @Query("SELECT * FROM download WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadEntity?

    @Query("SELECT * FROM download WHERE file_group_id = :groupId ORDER BY shard_index ASC")
    suspend fun getByGroupId(groupId: String): List<DownloadEntity>

    @Upsert
    suspend fun upsert(download: DownloadEntity)

    @Upsert
    suspend fun upsertAll(downloads: List<DownloadEntity>)

    @Transaction
    suspend fun replaceCompletedGroupState(groupId: String, state: String, updatedAt: Long) {
        updateGroupState(groupId, state, updatedAt)
    }

    @Query("UPDATE download SET state = :state, updated_at = :updatedAt WHERE file_group_id = :groupId")
    suspend fun updateGroupState(groupId: String, state: String, updatedAt: Long)

    @Query(
        """
        UPDATE download
        SET state = :state,
            bytes_downloaded = :bytesDownloaded,
            bytes_total = :bytesTotal,
            etag = :etag,
            temp_path = :tempPath,
            speed_bps = :speedBps,
            range_supported = :rangeSupported,
            error_code = :errorCode,
            error_detail = :errorDetail,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun updateProgress(
        id: String,
        state: String,
        bytesDownloaded: Long,
        bytesTotal: Long,
        etag: String?,
        tempPath: String?,
        speedBps: Long,
        rangeSupported: Boolean,
        errorCode: String?,
        errorDetail: String?,
        updatedAt: Long,
    )

    @Query("DELETE FROM download WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download WHERE file_group_id = :groupId")
    suspend fun deleteByGroupId(groupId: String)

    @Query("DELETE FROM download WHERE state IN ('COMPLETED', 'CANCELLED', 'FAILED')")
    suspend fun deleteTerminal()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversation ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversation ORDER BY updated_at DESC")
    suspend fun getAll(): List<ConversationEntity>

    @Query("SELECT * FROM conversation WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversation WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    @Query("UPDATE conversation SET title = :title, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateTitle(id: String, title: String, updatedAt: Long)

    @Query(
        "UPDATE conversation SET system_prompt = :systemPrompt, " +
            "settings_json = :settingsJson, updated_at = :updatedAt WHERE id = :id",
    )
    suspend fun updateSettings(id: String, systemPrompt: String?, settingsJson: String?, updatedAt: Long)

    @Query("UPDATE conversation SET active_leaf_id = :activeLeafId, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateActiveLeaf(id: String, activeLeafId: String?, updatedAt: Long)

    @Query("DELETE FROM conversation WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        """
        SELECT c.* FROM conversation c
        INNER JOIN conversation_fts fts ON c.rowid = fts.rowid
        WHERE conversation_fts MATCH :ftsQuery
        ORDER BY c.updated_at DESC
        """,
    )
    suspend fun searchByTitleFts(ftsQuery: String): List<ConversationEntity>

    @Query("DELETE FROM conversation")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM message WHERE conversation_id = :conversationId ORDER BY created_at ASC")
    fun observeForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM message WHERE conversation_id = :conversationId ORDER BY created_at ASC")
    suspend fun getForConversation(conversationId: String): List<MessageEntity>

    @Query("SELECT * FROM message WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity)

    @Query("UPDATE message SET content = :content WHERE id = :id")
    suspend fun updateContent(id: String, content: String)

    @Query(
        "UPDATE message SET content = :content, token_count = :tokenCount, " +
            "gen_stats_json = :genStatsJson, model_id = :modelId WHERE id = :id",
    )
    suspend fun updateCompletion(
        id: String,
        content: String,
        tokenCount: Int?,
        genStatsJson: String?,
        modelId: String?,
    )

    @Query("UPDATE message SET parent_id = :parentId WHERE id = :id")
    suspend fun updateParentId(id: String, parentId: String?)

    @Query("DELETE FROM message WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM message WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query(
        """
        SELECT m.* FROM message m
        INNER JOIN message_fts fts ON m.rowid = fts.rowid
        WHERE message_fts MATCH :ftsQuery
        ORDER BY m.created_at DESC
        """,
    )
    suspend fun searchContentFts(ftsQuery: String): List<MessageEntity>
}

@Dao
interface PromptPresetDao {
    @Query("SELECT * FROM prompt_preset ORDER BY name ASC")
    fun observeAll(): Flow<List<PromptPresetEntity>>

    @Query("SELECT * FROM prompt_preset ORDER BY name ASC")
    suspend fun getAll(): List<PromptPresetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: PromptPresetEntity)

    @Query("DELETE FROM prompt_preset WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BenchmarkResultDao {
    @Query("SELECT * FROM benchmark_result WHERE installed_model_id = :installedModelId ORDER BY created_at DESC")
    fun observeForInstalledModel(installedModelId: String): Flow<List<BenchmarkResultEntity>>

    @Query("SELECT * FROM benchmark_result ORDER BY created_at DESC")
    fun observeAll(): Flow<List<BenchmarkResultEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(result: BenchmarkResultEntity)

    @Query("DELETE FROM benchmark_result")
    suspend fun deleteAll()
}
