package com.cairn.core.database

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class CairnSchemaExportTest {

    @Test
    fun `exported Room schemas exist and define all nine PRD tables and Phase 4 columns`() {
        val schemaFiles = listOf(1, 2, 4).map { version ->
            File("schemas/com.cairn.core.database.CairnDatabase/$version.json").also { file ->
                assertTrue("Expected exported Room schema at ${file.absolutePath}", file.exists())
            }
        }

        val expectedTables = listOf(
            "\"tableName\": \"model\"",
            "\"tableName\": \"model_file\"",
            "\"tableName\": \"installed_model\"",
            "\"tableName\": \"download\"",
            "\"tableName\": \"conversation\"",
            "\"tableName\": \"message\"",
            "\"tableName\": \"prompt_preset\"",
            "\"tableName\": \"benchmark_result\"",
            "\"tableName\": \"device_profile\"",
        )
        schemaFiles.forEach { schemaFile ->
            val rawJson = schemaFile.readText()
            expectedTables.forEach { tableToken ->
                assertTrue("Missing table $tableToken in ${schemaFile.name}", rawJson.contains(tableToken))
            }
            assertTrue(
                "Message tree parent_id column missing in ${schemaFile.name}",
                rawJson.contains("\"columnName\": \"parent_id\""),
            )
        }

        val v2Json = schemaFiles[1].readText()
        listOf(
            "\"columnName\": \"downloads\"",
            "\"columnName\": \"likes\"",
            "\"columnName\": \"tags_json\"",
            "\"columnName\": \"readme_markdown\"",
            "\"columnName\": \"default_revision\"",
            "\"columnName\": \"etag\"",
            "\"columnName\": \"last_modified\"",
            "\"columnName\": \"file_group_id\"",
            "\"columnName\": \"compat_reason\"",
        ).forEach { columnToken ->
            assertTrue("Missing v2 column $columnToken in 2.json", v2Json.contains(columnToken))
        }

        val v4Json = schemaFiles[2].readText()
        listOf(
            "\"columnName\": \"shard_paths_json\"",
            "\"columnName\": \"sha256_verified\"",
            "\"columnName\": \"inference_config_json\"",
        ).forEach { columnToken ->
            assertTrue("Missing v4 column $columnToken in 4.json", v4Json.contains(columnToken))
        }
    }
}
