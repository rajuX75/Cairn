package com.cairn.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "model",
    indices = [
        Index(value = ["repo_id"], unique = true),
        Index(value = ["last_synced"]),
    ],
)
data class ModelEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "repo_id") val repoId: String,
    val author: String,
    val name: String,
    val license: String?,
    val gated: Boolean,
    @ColumnInfo(name = "pipeline_tag") val pipelineTag: String?,
    val architecture: String?,
    @ColumnInfo(name = "param_count") val paramCount: Long?,
    @ColumnInfo(name = "context_length") val contextLength: Int?,
    @ColumnInfo(name = "last_synced") val lastSynced: Long,
    val downloads: Long = 0L,
    val likes: Long = 0L,
    @ColumnInfo(name = "tags_json") val tagsJson: String = "[]",
    @ColumnInfo(name = "readme_markdown") val readmeMarkdown: String? = null,
    @ColumnInfo(name = "default_revision") val defaultRevision: String? = null,
    val etag: String? = null,
    @ColumnInfo(name = "last_modified") val lastModified: String? = null,
)

@Entity(
    tableName = "model_file",
    foreignKeys = [
        ForeignKey(
            entity = ModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["model_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["model_id"]),
        Index(value = ["model_id", "revision", "path"], unique = true),
    ],
)
data class ModelFileEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "model_id") val modelId: String,
    val revision: String,
    val path: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    val sha256: String?,
    val quantization: String?,
    @ColumnInfo(name = "shard_index") val shardIndex: Int,
    @ColumnInfo(name = "shard_count") val shardCount: Int,
    val format: String,
    @ColumnInfo(name = "compat_label") val compatLabel: String?,
    @ColumnInfo(name = "file_group_id") val fileGroupId: String? = null,
    @ColumnInfo(name = "compat_reason") val compatReason: String? = null,
)

@Entity(
    tableName = "installed_model",
    foreignKeys = [
        ForeignKey(
            entity = ModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["model_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["model_id"]),
        Index(value = ["is_default"]),
    ],
)
data class InstalledModelEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "model_id") val modelId: String,
    @ColumnInfo(name = "file_group_id") val fileGroupId: String,
    @ColumnInfo(name = "local_path") val localPath: String,
    @ColumnInfo(name = "installed_at") val installedAt: Long,
    @ColumnInfo(name = "verified_at") val verifiedAt: Long?,
    val status: String,
    @ColumnInfo(name = "is_default") val isDefault: Boolean,
    @ColumnInfo(name = "repo_id", defaultValue = "") val repoId: String = "",
    @ColumnInfo(name = "display_name", defaultValue = "") val displayName: String = "",
    val quantization: String? = null,
    val revision: String? = null,
    @ColumnInfo(name = "shard_count", defaultValue = "1") val shardCount: Int = 1,
    @ColumnInfo(name = "shard_paths_json", defaultValue = "'[]'") val shardPathsJson: String = "[]",
    @ColumnInfo(name = "total_size_bytes", defaultValue = "0") val totalSizeBytes: Long = 0L,
    @ColumnInfo(name = "sha256_verified", defaultValue = "0") val sha256Verified: Boolean = false,
    @ColumnInfo(name = "is_local_import", defaultValue = "0") val isLocalImport: Boolean = false,
    val license: String? = null,
    @ColumnInfo(name = "inference_config_json") val inferenceConfigJson: String? = null,
)

@Entity(
    tableName = "download",
    foreignKeys = [
        ForeignKey(
            entity = ModelFileEntity::class,
            parentColumns = ["id"],
            childColumns = ["model_file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["model_file_id"]),
        Index(value = ["state"]),
        Index(value = ["file_group_id"]),
    ],
)
data class DownloadEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "model_file_id") val modelFileId: String,
    val state: String,
    @ColumnInfo(name = "bytes_downloaded") val bytesDownloaded: Long,
    @ColumnInfo(name = "bytes_total") val bytesTotal: Long,
    val etag: String?,
    @ColumnInfo(name = "temp_path") val tempPath: String?,
    @ColumnInfo(name = "error_code") val errorCode: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "repo_id", defaultValue = "") val repoId: String = "",
    @ColumnInfo(name = "file_group_id", defaultValue = "") val fileGroupId: String = "",
    @ColumnInfo(name = "display_name", defaultValue = "") val displayName: String = "",
    @ColumnInfo(name = "file_path", defaultValue = "") val filePath: String = "",
    @ColumnInfo(defaultValue = "'main'") val revision: String = "main",
    @ColumnInfo(name = "sha256_expected") val sha256Expected: String? = null,
    val quantization: String? = null,
    @ColumnInfo(name = "shard_index", defaultValue = "1") val shardIndex: Int = 1,
    @ColumnInfo(name = "shard_count", defaultValue = "1") val shardCount: Int = 1,
    @ColumnInfo(name = "speed_bps", defaultValue = "0") val speedBps: Long = 0L,
    @ColumnInfo(name = "range_supported", defaultValue = "1") val rangeSupported: Boolean = true,
    @ColumnInfo(name = "requires_wifi", defaultValue = "1") val requiresWifi: Boolean = true,
    @ColumnInfo(name = "retry_count", defaultValue = "0") val retryCount: Int = 0,
    @ColumnInfo(name = "error_detail") val errorDetail: String? = null,
    @ColumnInfo(name = "work_id") val workId: String? = null,
)

@Entity(
    tableName = "conversation",
    indices = [Index(value = ["updated_at"])],
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "system_prompt") val systemPrompt: String?,
    @ColumnInfo(name = "settings_json") val settingsJson: String?,
    @ColumnInfo(name = "active_leaf_id") val activeLeafId: String?,
)

@Entity(
    tableName = "message",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["conversation_id"]),
        Index(value = ["parent_id"]),
        Index(value = ["created_at"]),
    ],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "parent_id") val parentId: String?,
    val role: String,
    val content: String,
    @ColumnInfo(name = "model_id") val modelId: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "token_count") val tokenCount: Int?,
    @ColumnInfo(name = "gen_stats_json") val genStatsJson: String?,
)

@Entity(tableName = "prompt_preset")
data class PromptPresetEntity(@PrimaryKey val id: String, val name: String, val text: String)

@Entity(
    tableName = "benchmark_result",
    foreignKeys = [
        ForeignKey(
            entity = InstalledModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["installed_model_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["installed_model_id"])],
)
data class BenchmarkResultEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "installed_model_id") val installedModelId: String,
    @ColumnInfo(name = "device_fingerprint") val deviceFingerprint: String,
    @ColumnInfo(name = "tokens_per_sec") val tokensPerSec: Double,
    @ColumnInfo(name = "ttft_ms") val ttftMs: Long,
    @ColumnInfo(name = "context_len") val contextLen: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "device_profile")
data class DeviceProfileEntity(
    @PrimaryKey val id: String,
    val json: String,
    @ColumnInfo(name = "captured_at") val capturedAt: Long,
)

@Fts4(contentEntity = ConversationEntity::class)
@Entity(tableName = "conversation_fts")
data class ConversationFtsEntity(val title: String)

@Fts4(contentEntity = MessageEntity::class)
@Entity(tableName = "message_fts")
data class MessageFtsEntity(val content: String)
