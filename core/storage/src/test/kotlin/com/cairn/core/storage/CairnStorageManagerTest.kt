package com.cairn.core.storage

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.cairn.domain.catalog.GgufFileGrouper
import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CairnStorageManagerTest {

    private lateinit var context: Context
    private lateinit var storageManager: CairnStorageManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storageManager = CairnStorageManager(
            context = context,
            headerParser = GgufHeaderMetadataParser(),
            fileGrouper = GgufFileGrouper(),
        )
        storageManager.modelsRootDir.deleteRecursively()
        storageManager.downloadsRootDir.deleteRecursively()
    }

    @After
    fun tearDown() {
        storageManager.modelsRootDir.deleteRecursively()
        storageManager.downloadsRootDir.deleteRecursively()
    }

    @Test
    fun `finalFileForModel blocks path traversal and resolves inside models root`() {
        assertNull(storageManager.finalFileForModel("Qwen/Test", "main", "../secret.gguf"))
        assertNull(storageManager.finalFileForModel("Qwen/Test", "main", "/etc/passwd.gguf"))
        val safe = storageManager.finalFileForModel("Qwen/Test", "rev1", "nested/model-q4_k_m.gguf")
        assertNotNull(safe)
        assertTrue(safe!!.canonicalPath.startsWith(storageManager.modelsRootDir.canonicalPath))
    }

    @Test
    fun `computeSha256 and movePartToFinal verify content and atomically finalize`() {
        val part = storageManager.partFileForDownload("dl-1")
        part.parentFile?.mkdirs()
        part.writeBytes(buildMinimalGgufBytes())
        val expectedHash = storageManager.computeSha256(part)

        val finalFile = storageManager.finalFileForModel("Qwen/Test", "rev1", "tiny-q4_k_m.gguf")!!
        assertTrue(storageManager.movePartToFinal(part, finalFile))
        assertFalse(part.exists())
        assertTrue(finalFile.exists())
        assertEquals(expectedHash, storageManager.computeSha256(finalFile))
        assertNotNull(storageManager.verifyGgufHeader(finalFile))
    }

    @Test
    fun `importLocalGguf validates GGUF header and rejects malformed non-GGUF files`() {
        val badFile = File(context.cacheDir, "fake_model.gguf")
        badFile.writeText("NOT A GGUF FILE")
        val badResult = storageManager.importLocalGguf(Uri.fromFile(badFile).toString(), "fake_model.gguf")
        assertTrue(badResult is AppResult.Failure)
        assertTrue((badResult as AppResult.Failure).error is AppError.InvalidModelFile)

        val goodFile = File(context.cacheDir, "qwen-test-q4_k_m.gguf")
        goodFile.writeBytes(buildMinimalGgufBytes())
        val goodResult = storageManager.importLocalGguf(Uri.fromFile(goodFile).toString(), "qwen-test-q4_k_m.gguf")
        assertTrue(goodResult is AppResult.Success)
        val imported = (goodResult as AppResult.Success).data
        assertEquals("qwen-test-q4_k_m.gguf", imported.displayName)
        assertEquals("Q4_K_M", imported.quantization)
        assertTrue(File(imported.localPath).exists())
        assertEquals("llama", imported.headerInfo.architecture)
    }

    @Test
    fun `scanOrphanedPartFiles excludes known active temp files and deletes only orphans`() {
        val active = storageManager.partFileForDownload("active-1").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(128))
        }
        val orphan = storageManager.partFileForDownload("orphan-1").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(256))
        }

        val orphans = storageManager.scanOrphanedPartFiles(setOf(active.absolutePath))
        assertEquals(1, orphans.size)
        assertEquals(orphan.canonicalPath, orphans.first().canonicalPath)

        val reclaimed = storageManager.deleteManagedFiles(orphans.map { it.absolutePath })
        assertEquals(256L, reclaimed)
        assertTrue(active.exists())
        assertFalse(orphan.exists())
    }

    private fun buildMinimalGgufBytes(): ByteArray {
        val keyBytes = "general.architecture".toByteArray(Charsets.UTF_8)
        val valBytes = "llama".toByteArray(Charsets.UTF_8)
        val buf = ByteBuffer.allocate(24 + 8 + keyBytes.size + 4 + 8 + valBytes.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.put("GGUF".toByteArray(Charsets.US_ASCII))
        buf.putInt(3)
        buf.putLong(0L)
        buf.putLong(1L)
        buf.putLong(keyBytes.size.toLong())
        buf.put(keyBytes)
        buf.putInt(8) // GGUF_TYPE_STRING
        buf.putLong(valBytes.size.toLong())
        buf.put(valBytes)
        return buf.array()
    }
}
