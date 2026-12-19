package com.cairn.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object CairnDatabaseMigrations {
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `model` ADD COLUMN `downloads` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `model` ADD COLUMN `likes` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `model` ADD COLUMN `tags_json` TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE `model` ADD COLUMN `readme_markdown` TEXT")
            db.execSQL("ALTER TABLE `model` ADD COLUMN `default_revision` TEXT")
            db.execSQL("ALTER TABLE `model` ADD COLUMN `etag` TEXT")
            db.execSQL("ALTER TABLE `model` ADD COLUMN `last_modified` TEXT")

            db.execSQL("ALTER TABLE `model_file` ADD COLUMN `file_group_id` TEXT")
            db.execSQL("ALTER TABLE `model_file` ADD COLUMN `compat_reason` TEXT")
        }
    }

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `repo_id` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `display_name` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `quantization` TEXT")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `revision` TEXT")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `shard_count` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `shard_paths_json` TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `total_size_bytes` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `sha256_verified` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `is_local_import` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `license` TEXT")

            db.execSQL("ALTER TABLE `download` ADD COLUMN `repo_id` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `file_group_id` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `display_name` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `file_path` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `revision` TEXT NOT NULL DEFAULT 'main'")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `sha256_expected` TEXT")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `quantization` TEXT")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `shard_index` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `shard_count` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `speed_bps` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `range_supported` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `requires_wifi` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `retry_count` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `error_detail` TEXT")
            db.execSQL("ALTER TABLE `download` ADD COLUMN `work_id` TEXT")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_file_group_id` ON `download` (`file_group_id`)")
        }
    }

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `installed_model` ADD COLUMN `inference_config_json` TEXT")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}
