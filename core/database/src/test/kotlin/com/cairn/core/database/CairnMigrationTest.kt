package com.cairn.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CairnMigrationTest {

    private lateinit var context: Context
    private val dbName = "cairn_migration_test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun `migration 1 to 2 preserves conversations, messages, device profiles, and upgrades model tables`() = runTest {
        seedVersion1Database()

        val migrated = Room.databaseBuilder(context, CairnDatabase::class.java, dbName)
            .addMigrations(*CairnDatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()

        try {
            val conversations = migrated.conversationDao().observeAll().first()
            assertEquals(1, conversations.size)
            assertEquals("Offline Notes", conversations.first().title)

            val ftsConvos = migrated.conversationDao().searchByTitleFts("Offline*")
            assertEquals(1, ftsConvos.size)

            val messages = migrated.messageDao().observeForConversation("conv-1").first()
            assertEquals(1, messages.size)
            assertEquals("Preserve every user message across upgrades.", messages.first().content)

            val ftsMessages = migrated.messageDao().searchContentFts("Preserve*")
            assertEquals(1, ftsMessages.size)

            val model = migrated.modelDao().getByRepoId("Qwen/Qwen2.5-3B-Instruct-GGUF")
            assertNotNull(model)
            assertEquals(0L, model?.downloads)
            assertEquals("[]", model?.tagsJson)

            val files = migrated.modelDao().getFilesForModel("Qwen/Qwen2.5-3B-Instruct-GGUF")
            assertEquals(1, files.size)
            assertEquals("qwen2.5-3b-q4_k_m.gguf", files.first().path)

            val profile = migrated.deviceProfileDao().getLatest()
            assertNotNull(profile)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `migration 2 to 3 preserves installed models, downloads, conversations, and messages`() = runTest {
        seedVersion2Database()

        val migrated = Room.databaseBuilder(context, CairnDatabase::class.java, dbName)
            .addMigrations(*CairnDatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()

        try {
            val conversations = migrated.conversationDao().observeAll().first()
            assertEquals(1, conversations.size)
            assertEquals("Phase 2 Chat", conversations.first().title)

            val messages = migrated.messageDao().observeForConversation("conv-2").first()
            assertEquals(1, messages.size)
            assertEquals("Existing messages survive v3 upgrade.", messages.first().content)

            val installed = migrated.installedModelDao().getById("inst-1")
            assertNotNull(installed)
            assertEquals("Ready", installed?.status)
            assertEquals("", installed?.repoId)
            assertEquals(1, installed?.shardCount)
            assertEquals(false, installed?.isLocalImport)

            val downloads = migrated.downloadDao().getAll()
            assertEquals(1, downloads.size)
            assertEquals("PAUSED", downloads.first().state)
            assertEquals(512L, downloads.first().bytesDownloaded)
            assertEquals(true, downloads.first().rangeSupported)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `migration 3 to 4 preserves installed models conversations and adds inference_config_json`() = runTest {
        seedVersion3Database()

        val migrated = Room.databaseBuilder(context, CairnDatabase::class.java, dbName)
            .addMigrations(*CairnDatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()

        try {
            val installed = migrated.installedModelDao().getById("inst-v3")
            assertNotNull(installed)
            assertEquals(null, installed?.inferenceConfigJson)
            migrated.installedModelDao().updateInferenceConfig("inst-v3", "{\"threadCount\":4}")
            assertEquals("{\"threadCount\":4}", migrated.installedModelDao().getById("inst-v3")?.inferenceConfigJson)

            val conversations = migrated.conversationDao().observeAll().first()
            assertEquals(1, conversations.size)
            assertEquals("Phase 3 Chat", conversations.first().title)

            val messages = migrated.messageDao().observeForConversation("conv-3").first()
            assertEquals(1, messages.size)
            assertEquals("Messages survive v4 upgrade.", messages.first().content)
        } finally {
            migrated.close()
        }
    }

    private fun seedVersion1Database() {
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `model` (`id` TEXT NOT NULL, `repo_id` TEXT NOT NULL, " +
                    "`author` TEXT NOT NULL, `name` TEXT NOT NULL, `license` TEXT, `gated` INTEGER NOT NULL, " +
                    "`pipeline_tag` TEXT, `architecture` TEXT, `param_count` INTEGER, `context_length` INTEGER, " +
                    "`last_synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_model_repo_id` ON `model` (`repo_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_model_last_synced` ON `model` (`last_synced`)")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `model_file` (`id` TEXT NOT NULL, `model_id` TEXT NOT NULL, " +
                    "`revision` TEXT NOT NULL, `path` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `sha256` TEXT, " +
                    "`quantization` TEXT, `shard_index` INTEGER NOT NULL, `shard_count` INTEGER NOT NULL, " +
                    "`format` TEXT NOT NULL, `compat_label` TEXT, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`model_id`) REFERENCES `model`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_model_file_model_id` ON `model_file` (`model_id`)")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_model_file_model_id_revision_path` " +
                    "ON `model_file` (`model_id`, `revision`, `path`)",
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `installed_model` (`id` TEXT NOT NULL, `model_id` TEXT NOT NULL, " +
                    "`file_group_id` TEXT NOT NULL, `local_path` TEXT NOT NULL, `installed_at` INTEGER NOT NULL, " +
                    "`verified_at` INTEGER, `status` TEXT NOT NULL, `is_default` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`model_id`) REFERENCES `model`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_installed_model_model_id` ON `installed_model` (`model_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_installed_model_is_default` ON `installed_model` (`is_default`)",
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `download` (`id` TEXT NOT NULL, `model_file_id` TEXT NOT NULL, " +
                    "`state` TEXT NOT NULL, `bytes_downloaded` INTEGER NOT NULL, `bytes_total` INTEGER NOT NULL, " +
                    "`etag` TEXT, `temp_path` TEXT, `error_code` TEXT, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`model_file_id`) REFERENCES `model_file`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_download_model_file_id` ON `download` (`model_file_id`)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_state` ON `download` (`state`)")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `conversation` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `system_prompt` TEXT, " +
                    "`settings_json` TEXT, `active_leaf_id` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_conversation_updated_at` ON `conversation` (`updated_at`)",
            )

            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `conversation_fts` " +
                    "USING FTS4(`title` TEXT NOT NULL, content=`conversation`)",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_conversation_fts_BEFORE_UPDATE " +
                    "BEFORE UPDATE ON `conversation` BEGIN DELETE FROM `conversation_fts` " +
                    "WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_conversation_fts_BEFORE_DELETE " +
                    "BEFORE DELETE ON `conversation` BEGIN DELETE FROM `conversation_fts` " +
                    "WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_conversation_fts_AFTER_UPDATE " +
                    "AFTER UPDATE ON `conversation` BEGIN INSERT INTO `conversation_fts`(`docid`, `title`) " +
                    "VALUES (NEW.`rowid`, NEW.`title`); END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_conversation_fts_AFTER_INSERT " +
                    "AFTER INSERT ON `conversation` BEGIN INSERT INTO `conversation_fts`(`docid`, `title`) " +
                    "VALUES (NEW.`rowid`, NEW.`title`); END",
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `message` (`id` TEXT NOT NULL, `conversation_id` TEXT NOT NULL, " +
                    "`parent_id` TEXT, `role` TEXT NOT NULL, `content` TEXT NOT NULL, `model_id` TEXT, " +
                    "`created_at` INTEGER NOT NULL, `token_count` INTEGER, `gen_stats_json` TEXT, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`conversation_id`) REFERENCES `conversation`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_conversation_id` ON `message` (`conversation_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_parent_id` ON `message` (`parent_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_created_at` ON `message` (`created_at`)")

            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `message_fts` " +
                    "USING FTS4(`content` TEXT NOT NULL, content=`message`)",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_message_fts_BEFORE_UPDATE " +
                    "BEFORE UPDATE ON `message` BEGIN DELETE FROM `message_fts` WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_message_fts_BEFORE_DELETE " +
                    "BEFORE DELETE ON `message` BEGIN DELETE FROM `message_fts` WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_message_fts_AFTER_UPDATE " +
                    "AFTER UPDATE ON `message` BEGIN INSERT INTO `message_fts`(`docid`, `content`) " +
                    "VALUES (NEW.`rowid`, NEW.`content`); END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_message_fts_AFTER_INSERT " +
                    "AFTER INSERT ON `message` BEGIN INSERT INTO `message_fts`(`docid`, `content`) " +
                    "VALUES (NEW.`rowid`, NEW.`content`); END",
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `prompt_preset` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`text` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `benchmark_result` (`id` TEXT NOT NULL, " +
                    "`installed_model_id` TEXT NOT NULL, `device_fingerprint` TEXT NOT NULL, " +
                    "`tokens_per_sec` REAL NOT NULL, `ttft_ms` INTEGER NOT NULL, `context_len` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`installed_model_id`) REFERENCES `installed_model`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_benchmark_result_installed_model_id` " +
                    "ON `benchmark_result` (`installed_model_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `device_profile` (`id` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                    "`captured_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )

            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, 'e898accbf4c9c472dc67b0769506f35c')",
            )

            db.execSQL(
                "INSERT INTO `model` VALUES ('Qwen/Qwen2.5-3B-Instruct-GGUF', 'Qwen/Qwen2.5-3B-Instruct-GGUF', " +
                    "'Qwen', 'Qwen2.5-3B-Instruct-GGUF', 'apache-2.0', 0, 'text-generation', 'qwen2', " +
                    "3000000000, 32768, 1700000000000)",
            )
            db.execSQL(
                "INSERT INTO `model_file` VALUES ('file-1', 'Qwen/Qwen2.5-3B-Instruct-GGUF', 'abc123', " +
                    "'qwen2.5-3b-q4_k_m.gguf', 2000000000, 'deadbeef', 'Q4_K_M', 1, 1, 'gguf', 'GOOD')",
            )
            db.execSQL(
                "INSERT INTO `conversation` VALUES ('conv-1', 'Offline Notes', 1000, 2000, NULL, NULL, 'msg-1')",
            )
            db.execSQL(
                "INSERT INTO `message` VALUES ('msg-1', 'conv-1', NULL, 'user', " +
                    "'Preserve every user message across upgrades.', NULL, 1500, 8, NULL)",
            )
            db.execSQL(
                "INSERT INTO `device_profile` VALUES ('current', '{}', 1700000000000)",
            )
            db.version = 1
        }
    }

    private fun seedVersion2Database() {
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `model` (`id` TEXT NOT NULL, `repo_id` TEXT NOT NULL, " +
                    "`author` TEXT NOT NULL, `name` TEXT NOT NULL, `license` TEXT, `gated` INTEGER NOT NULL, " +
                    "`pipeline_tag` TEXT, `architecture` TEXT, `param_count` INTEGER, `context_length` INTEGER, " +
                    "`last_synced` INTEGER NOT NULL, `downloads` INTEGER NOT NULL, `likes` INTEGER NOT NULL, " +
                    "`tags_json` TEXT NOT NULL, `readme_markdown` TEXT, `default_revision` TEXT, " +
                    "`etag` TEXT, `last_modified` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_model_repo_id` ON `model` (`repo_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_model_last_synced` ON `model` (`last_synced`)")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `model_file` (`id` TEXT NOT NULL, `model_id` TEXT NOT NULL, " +
                    "`revision` TEXT NOT NULL, `path` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `sha256` TEXT, " +
                    "`quantization` TEXT, `shard_index` INTEGER NOT NULL, `shard_count` INTEGER NOT NULL, " +
                    "`format` TEXT NOT NULL, `compat_label` TEXT, `file_group_id` TEXT, `compat_reason` TEXT, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`model_id`) REFERENCES `model`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_model_file_model_id` ON `model_file` (`model_id`)")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_model_file_model_id_revision_path` " +
                    "ON `model_file` (`model_id`, `revision`, `path`)",
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `installed_model` (`id` TEXT NOT NULL, `model_id` TEXT NOT NULL, " +
                    "`file_group_id` TEXT NOT NULL, `local_path` TEXT NOT NULL, `installed_at` INTEGER NOT NULL, " +
                    "`verified_at` INTEGER, `status` TEXT NOT NULL, `is_default` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`model_id`) REFERENCES `model`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_installed_model_model_id` ON `installed_model` (`model_id`)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_installed_model_is_default` " +
                    "ON `installed_model` (`is_default`)",
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `download` (`id` TEXT NOT NULL, `model_file_id` TEXT NOT NULL, " +
                    "`state` TEXT NOT NULL, `bytes_downloaded` INTEGER NOT NULL, `bytes_total` INTEGER NOT NULL, " +
                    "`etag` TEXT, `temp_path` TEXT, `error_code` TEXT, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`model_file_id`) REFERENCES `model_file`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_model_file_id` ON `download` (`model_file_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_state` ON `download` (`state`)")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `conversation` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `system_prompt` TEXT, " +
                    "`settings_json` TEXT, `active_leaf_id` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversation_updated_at` ON `conversation` (`updated_at`)")
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `conversation_fts` " +
                    "USING FTS4(`title` TEXT NOT NULL, content=`conversation`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `message` (`id` TEXT NOT NULL, `conversation_id` TEXT NOT NULL, " +
                    "`parent_id` TEXT, `role` TEXT NOT NULL, `content` TEXT NOT NULL, `model_id` TEXT, " +
                    "`created_at` INTEGER NOT NULL, `token_count` INTEGER, `gen_stats_json` TEXT, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`conversation_id`) REFERENCES `conversation`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_conversation_id` ON `message` (`conversation_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_parent_id` ON `message` (`parent_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_created_at` ON `message` (`created_at`)")
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `message_fts` " +
                    "USING FTS4(`content` TEXT NOT NULL, content=`message`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `prompt_preset` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`text` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `benchmark_result` (`id` TEXT NOT NULL, " +
                    "`installed_model_id` TEXT NOT NULL, `device_fingerprint` TEXT NOT NULL, " +
                    "`tokens_per_sec` REAL NOT NULL, `ttft_ms` INTEGER NOT NULL, `context_len` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`installed_model_id`) REFERENCES `installed_model`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_benchmark_result_installed_model_id` " +
                    "ON `benchmark_result` (`installed_model_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `device_profile` (`id` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                    "`captured_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )

            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, 'd13c376e032de0eea1bede823277f49a')",
            )

            db.execSQL(
                "INSERT INTO `model` VALUES ('Qwen/Qwen2.5-3B-Instruct-GGUF', 'Qwen/Qwen2.5-3B-Instruct-GGUF', " +
                    "'Qwen', 'Qwen2.5-3B-Instruct-GGUF', 'apache-2.0', 0, 'text-generation', 'qwen2', " +
                    "3000000000, 32768, 1700000000000, 100, 10, '[]', NULL, 'abc', '\"e1\"', NULL)",
            )
            db.execSQL(
                "INSERT INTO `model_file` VALUES ('file-1', 'Qwen/Qwen2.5-3B-Instruct-GGUF', 'abc', " +
                    "'qwen2.5-3b-q4_k_m.gguf', 1024, 'deadbeef', 'Q4_K_M', 1, 1, 'gguf', 'GOOD', 'grp-1', 'ok')",
            )
            db.execSQL(
                "INSERT INTO `installed_model` VALUES ('inst-1', 'Qwen/Qwen2.5-3B-Instruct-GGUF', 'grp-1', " +
                    "'/data/files/models/qwen.gguf', 1700000000000, 1700000000100, 'Ready', 1)",
            )
            db.execSQL(
                "INSERT INTO `download` VALUES ('dl-1', 'file-1', 'PAUSED', 512, 1024, '\"e\"', " +
                    "'/data/files/downloads/file-1.part', NULL, 1700000000000, 1700000000200)",
            )
            db.execSQL(
                "INSERT INTO `conversation` VALUES ('conv-2', 'Phase 2 Chat', 1000, 2000, NULL, NULL, 'msg-2')",
            )
            db.execSQL(
                "INSERT INTO `message` VALUES ('msg-2', 'conv-2', NULL, 'user', " +
                    "'Existing messages survive v3 upgrade.', NULL, 1500, 6, NULL)",
            )
            db.version = 2
        }
    }

    private fun seedVersion3Database() {
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `model` (`id` TEXT NOT NULL, `repo_id` TEXT NOT NULL, " +
                    "`author` TEXT NOT NULL, `name` TEXT NOT NULL, `license` TEXT, `gated` INTEGER NOT NULL, " +
                    "`pipeline_tag` TEXT, `architecture` TEXT, `param_count` INTEGER, `context_length` INTEGER, " +
                    "`last_synced` INTEGER NOT NULL, `downloads` INTEGER NOT NULL, `likes` INTEGER NOT NULL, " +
                    "`tags_json` TEXT NOT NULL, `readme_markdown` TEXT, `default_revision` TEXT, " +
                    "`etag` TEXT, `last_modified` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_model_repo_id` ON `model` (`repo_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_model_last_synced` ON `model` (`last_synced`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `model_file` (`id` TEXT NOT NULL, `model_id` TEXT NOT NULL, " +
                    "`revision` TEXT NOT NULL, `path` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `sha256` TEXT, " +
                    "`quantization` TEXT, `shard_index` INTEGER NOT NULL, `shard_count` INTEGER NOT NULL, " +
                    "`format` TEXT NOT NULL, `compat_label` TEXT, `file_group_id` TEXT, `compat_reason` TEXT, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`model_id`) REFERENCES `model`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_model_file_model_id` ON `model_file` (`model_id`)")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_model_file_model_id_revision_path` " +
                    "ON `model_file` (`model_id`, `revision`, `path`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `installed_model` (`id` TEXT NOT NULL, `model_id` TEXT NOT NULL, " +
                    "`file_group_id` TEXT NOT NULL, `local_path` TEXT NOT NULL, `installed_at` INTEGER NOT NULL, " +
                    "`verified_at` INTEGER, `status` TEXT NOT NULL, `is_default` INTEGER NOT NULL, " +
                    "`repo_id` TEXT NOT NULL DEFAULT '', `display_name` TEXT NOT NULL DEFAULT '', " +
                    "`quantization` TEXT, `revision` TEXT, `shard_count` INTEGER NOT NULL DEFAULT 1, " +
                    "`shard_paths_json` TEXT NOT NULL DEFAULT '[]', " +
                    "`total_size_bytes` INTEGER NOT NULL DEFAULT 0, `sha256_verified` INTEGER NOT NULL DEFAULT 0, " +
                    "`is_local_import` INTEGER NOT NULL DEFAULT 0, `license` TEXT, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`model_id`) REFERENCES `model`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_installed_model_model_id` ON `installed_model` (`model_id`)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_installed_model_is_default` " +
                    "ON `installed_model` (`is_default`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `download` (`id` TEXT NOT NULL, `model_file_id` TEXT NOT NULL, " +
                    "`state` TEXT NOT NULL, `bytes_downloaded` INTEGER NOT NULL, `bytes_total` INTEGER NOT NULL, " +
                    "`etag` TEXT, `temp_path` TEXT, `error_code` TEXT, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, `repo_id` TEXT NOT NULL DEFAULT '', " +
                    "`file_group_id` TEXT NOT NULL DEFAULT '', `display_name` TEXT NOT NULL DEFAULT '', " +
                    "`file_path` TEXT NOT NULL DEFAULT '', `revision` TEXT NOT NULL DEFAULT 'main', " +
                    "`sha256_expected` TEXT, `quantization` TEXT, `shard_index` INTEGER NOT NULL DEFAULT 1, " +
                    "`shard_count` INTEGER NOT NULL DEFAULT 1, `speed_bps` INTEGER NOT NULL DEFAULT 0, " +
                    "`range_supported` INTEGER NOT NULL DEFAULT 1, `requires_wifi` INTEGER NOT NULL DEFAULT 1, " +
                    "`retry_count` INTEGER NOT NULL DEFAULT 0, `error_detail` TEXT, `work_id` TEXT, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`model_file_id`) REFERENCES `model_file`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_model_file_id` ON `download` (`model_file_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_state` ON `download` (`state`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_file_group_id` ON `download` (`file_group_id`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `conversation` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `system_prompt` TEXT, " +
                    "`settings_json` TEXT, `active_leaf_id` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversation_updated_at` ON `conversation` (`updated_at`)")
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `conversation_fts` " +
                    "USING FTS4(`title` TEXT NOT NULL, content=`conversation`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `message` (`id` TEXT NOT NULL, `conversation_id` TEXT NOT NULL, " +
                    "`parent_id` TEXT, `role` TEXT NOT NULL, `content` TEXT NOT NULL, `model_id` TEXT, " +
                    "`created_at` INTEGER NOT NULL, `token_count` INTEGER, `gen_stats_json` TEXT, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`conversation_id`) REFERENCES `conversation`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_conversation_id` ON `message` (`conversation_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_parent_id` ON `message` (`parent_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_created_at` ON `message` (`created_at`)")
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `message_fts` " +
                    "USING FTS4(`content` TEXT NOT NULL, content=`message`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `prompt_preset` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`text` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `benchmark_result` (`id` TEXT NOT NULL, " +
                    "`installed_model_id` TEXT NOT NULL, `device_fingerprint` TEXT NOT NULL, " +
                    "`tokens_per_sec` REAL NOT NULL, `ttft_ms` INTEGER NOT NULL, `context_len` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`installed_model_id`) REFERENCES `installed_model`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_benchmark_result_installed_model_id` " +
                    "ON `benchmark_result` (`installed_model_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `device_profile` (`id` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                    "`captured_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '75dc9f1b71d60fbf562b26f45be21b16')",
            )
            db.execSQL(
                "INSERT INTO `model` VALUES ('Qwen/Qwen2.5-3B-Instruct-GGUF', 'Qwen/Qwen2.5-3B-Instruct-GGUF', " +
                    "'Qwen', 'Qwen2.5-3B-Instruct-GGUF', 'apache-2.0', 0, 'text-generation', 'qwen2', " +
                    "3000000000, 32768, 1700000000000, 100, 10, '[]', NULL, 'abc', '\"e1\"', NULL)",
            )
            db.execSQL(
                "INSERT INTO `installed_model` VALUES ('inst-v3', 'Qwen/Qwen2.5-3B-Instruct-GGUF', 'grp-3', " +
                    "'/data/files/models/qwen.gguf', 1700000000000, 1700000000100, 'READY', 1, " +
                    "'Qwen/Qwen2.5-3B-Instruct-GGUF', 'qwen.gguf', 'Q4_K_M', 'abc', 1, '[]', 2000, 1, 0, 'apache-2.0')",
            )
            db.execSQL(
                "INSERT INTO `conversation` VALUES ('conv-3', 'Phase 3 Chat', 1000, 2000, NULL, NULL, 'msg-3')",
            )
            db.execSQL(
                "INSERT INTO `message` VALUES ('msg-3', 'conv-3', NULL, 'user', " +
                    "'Messages survive v4 upgrade.', NULL, 1500, 5, NULL)",
            )
            db.version = 3
        }
    }
}
