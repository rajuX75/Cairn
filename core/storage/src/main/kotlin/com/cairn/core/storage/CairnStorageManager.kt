package com.cairn.core.storage

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.cairn.domain.catalog.GgufFileGrouper
import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.GgufHeaderInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil

data class LocalImportResult(
    val localPath: String,
    val displayName: String,
    val quantization: String?,
    val sizeBytes: Long,
    val sha256: String,
    val headerInfo: GgufHeaderInfo,
)

@Singleton
class CairnStorageManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val headerParser: GgufHeaderMetadataParser,
    private val fileGrouper: GgufFileGrouper,
) {
    val modelsRootDir: File
        get() = File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }

    val downloadsRootDir: File
        get() = File(context.filesDir, DOWNLOADS_DIR_NAME).apply { mkdirs() }

    fun getFreeStorageBytes(): Long = runCatching {
        val dir = context.filesDir.apply { mkdirs() }
        StatFs(dir.absolutePath).availableBytes.coerceAtLeast(0L)
    }.getOrDefault(0L)

    fun getTotalStorageBytes(): Long = runCatching {
        val dir = context.filesDir.apply { mkdirs() }
        StatFs(dir.absolutePath).totalBytes.coerceAtLeast(0L)
    }.getOrDefault(0L)

    fun requiredBytesWithSafetyMargin(totalBytes: Long, alreadyDownloadedBytes: Long = 0L): Long {
        val remaining = (totalBytes - alreadyDownloadedBytes).coerceAtLeast(0L)
        if (remaining == 0L) return 0L
        return ceil(remaining.toDouble() * STORAGE_SAFETY_MARGIN).toLong()
    }

    fun hasEnoughSpaceForDownload(totalBytes: Long, alreadyDownloadedBytes: Long = 0L): Boolean {
        val needed = requiredBytesWithSafetyMargin(totalBytes, alreadyDownloadedBytes)
        return getFreeStorageBytes() >= needed
    }

    fun partFileForDownload(downloadId: String): File {
        val downloadsCanonical = downloadsRootDir.canonicalFile
        val key = sha256Hex(downloadId.toByteArray(Charsets.UTF_8)).take(32)
        val candidate = File(downloadsCanonical, "$key.part").canonicalFile
        check(candidate.path.startsWith(downloadsCanonical.path + File.separator)) {
            "Unsafe part file path resolution."
        }
        return candidate
    }

    fun finalFileForModel(repoId: String, revision: String, relativePath: String): File? {
        if (!fileGrouper.isSafeRepoPath(relativePath)) return null
        val modelsCanonical = modelsRootDir.canonicalFile
        val repoKey = sha256Hex(repoId.trim().lowercase(Locale.US).toByteArray(Charsets.UTF_8)).take(16)
        val revSafe = sanitizeSegment(revision.ifBlank { "main" }, fallback = "main")
        val segments = relativePath.trim().split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return null
        var current = File(File(modelsCanonical, repoKey), revSafe)
        for (segment in segments) {
            current = File(current, sanitizeSegment(segment, fallback = "model.gguf"))
        }
        val resolved = current.canonicalFile
        if (!resolved.path.startsWith(modelsCanonical.path + File.separator)) return null
        return resolved
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(IO_BUFFER_SIZE)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyGgufHeader(file: File): GgufHeaderInfo? {
        if (!file.exists() || !file.isFile || file.length() < MIN_GGUF_BYTES) return null
        val prefix = ByteArray(GGUF_HEADER_READ_BYTES)
        val readCount = FileInputStream(file).use { input ->
            var offset = 0
            while (offset < prefix.size) {
                val read = input.read(prefix, offset, prefix.size - offset)
                if (read <= 0) break
                offset += read
            }
            offset
        }
        if (readCount < MIN_GGUF_BYTES) return null
        return headerParser.parse(prefix.copyOf(readCount))
    }

    fun hasGgufMagic(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < MIN_GGUF_BYTES) return false
        val magic = ByteArray(4)
        val read = FileInputStream(file).use { it.read(magic) }
        return read == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
    }

    fun movePartToFinal(partFile: File, finalFile: File): Boolean {
        val parent = finalFile.parentFile
        val canPrepare = partFile.exists() && partFile.isFile && parent != null && (parent.exists() || parent.mkdirs())
        val cleared = canPrepare && (!finalFile.exists() || finalFile.delete())
        return cleared && ((partFile.renameTo(finalFile) && finalFile.exists()) || copyAndSyncFile(partFile, finalFile))
    }

    fun importLocalGguf(
        uriString: String,
        displayNameOverride: String? = null,
        reportedSizeBytes: Long? = null,
    ): AppResult<LocalImportResult> {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            ?: return AppResult.Failure(AppError.InvalidModelFile("Invalid document URI."))

        val resolvedMeta = queryOpenableMetadata(uri)
        val fallbackUriName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        val resolvedName = sanitizeSegment(
            raw = (displayNameOverride ?: resolvedMeta.displayName ?: fallbackUriName ?: "imported_model.gguf").trim(),
            fallback = "imported_model.gguf",
        )
        val effectiveSizeHint = (reportedSizeBytes ?: resolvedMeta.sizeBytes)?.coerceAtLeast(0L) ?: 0L
        if (effectiveSizeHint > 0L && !hasEnoughSpaceForDownload(effectiveSizeHint)) {
            return AppResult.Failure(
                AppError.InsufficientStorage(
                    requiredBytes = requiredBytesWithSafetyMargin(effectiveSizeHint),
                    availableBytes = getFreeStorageBytes(),
                    technicalDetail = "Need free space to copy $resolvedName into Cairn storage.",
                ),
            )
        }

        val uniqueId = UUID.randomUUID().toString()
        val tempPart = File(downloadsRootDir, "import_$uniqueId.part")
        val finalName = if (resolvedName.lowercase(Locale.US).endsWith(".gguf")) resolvedName else "$resolvedName.gguf"
        val finalFile = File(File(File(modelsRootDir, "local"), uniqueId), finalName)

        return streamAndFinalizeLocalImport(
            uri = uri,
            tempPart = tempPart,
            finalFile = finalFile,
            finalName = finalName,
        )
    }

    private fun streamAndFinalizeLocalImport(
        uri: Uri,
        tempPart: File,
        finalFile: File,
        finalName: String,
    ): AppResult<LocalImportResult> = try {
        val stream = context.contentResolver.openInputStream(uri)
            ?: return AppResult.Failure(AppError.InvalidModelFile("Could not open selected document."))

        stream.use { input ->
            val prefix = readGgufHeaderPrefix(input)
            val parsedHeader = headerParser.parse(prefix)
                ?: return AppResult.Failure(AppError.InvalidModelFile("Selected file is not a valid GGUF v2/v3 model."))

            val streamed = copyImportWithDigest(input, prefix, tempPart)
            if (!movePartToFinal(tempPart, finalFile)) {
                tempPart.delete()
                return AppResult.Failure(AppError.Unknown("Failed to finalize imported model in app storage."))
            }

            AppResult.Success(
                LocalImportResult(
                    localPath = finalFile.absolutePath,
                    displayName = finalName,
                    quantization = fileGrouper.extractQuantization(finalName),
                    sizeBytes = streamed.totalBytes,
                    sha256 = streamed.sha256,
                    headerInfo = parsedHeader,
                ),
            )
        }
    } catch (se: SecurityException) {
        tempPart.delete()
        finalFile.delete()
        AppResult.Failure(AppError.InvalidModelFile("Access denied for selected file: ${se.message}"))
    } catch (ioe: IOException) {
        tempPart.delete()
        finalFile.delete()
        AppResult.Failure(AppError.InvalidModelFile("Failed reading local GGUF file: ${ioe.message}"))
    }

    private fun copyImportWithDigest(input: java.io.InputStream, prefix: ByteArray, tempPart: File): StreamedImport {
        downloadsRootDir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L
        FileOutputStream(tempPart, false).use { output ->
            output.write(prefix)
            digest.update(prefix)
            totalBytes += prefix.size

            val buffer = ByteArray(IO_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                digest.update(buffer, 0, read)
                totalBytes += read
            }
            output.fd.sync()
        }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        return StreamedImport(totalBytes = totalBytes, sha256 = sha256)
    }

    fun scanAllDownloadPartFiles(): List<File> =
        downloadsRootDir.listFiles()?.filter { it.isFile && it.name.endsWith(".part") }.orEmpty()

    fun scanOrphanedPartFiles(knownDownloadTempPaths: Set<String>): List<File> {
        val knownCanonical = knownDownloadTempPaths.mapNotNull { path ->
            runCatching { File(path).canonicalPath }.getOrNull()
        }.toSet()
        return scanAllDownloadPartFiles().filter { file ->
            file.canonicalPath !in knownCanonical
        }
    }

    fun deleteManagedFiles(paths: Iterable<String>): Long {
        val modelsCanonical = modelsRootDir.canonicalFile
        val downloadsCanonical = downloadsRootDir.canonicalFile
        var reclaimed = 0L
        paths.forEach { rawPath ->
            if (rawPath.isBlank()) return@forEach
            val file = runCatching { File(rawPath).canonicalFile }.getOrNull() ?: return@forEach
            val insideManagedRoot = file.path.startsWith(modelsCanonical.path + File.separator) ||
                file.path.startsWith(downloadsCanonical.path + File.separator)
            if (insideManagedRoot && file.exists() && file.isFile) {
                val len = file.length().coerceAtLeast(0L)
                if (file.delete()) {
                    reclaimed += len
                    pruneEmptyParents(file.parentFile, modelsCanonical, downloadsCanonical)
                }
            }
        }
        return reclaimed
    }

    fun fileSizeBytes(path: String): Long {
        val file = runCatching { File(path) }.getOrNull() ?: return 0L
        return if (file.exists() && file.isFile) file.length().coerceAtLeast(0L) else 0L
    }

    private fun queryOpenableMetadata(uri: Uri): OpenableMeta = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else null
                OpenableMeta(displayName = name, sizeBytes = size)
            } else {
                OpenableMeta(null, null)
            }
        } ?: OpenableMeta(null, null)
    }.getOrDefault(OpenableMeta(null, null))

    private data class OpenableMeta(val displayName: String?, val sizeBytes: Long?)
    private data class StreamedImport(val totalBytes: Long, val sha256: String)

    companion object {
        private const val MODELS_DIR_NAME = "models"
        private const val DOWNLOADS_DIR_NAME = "downloads"
        private const val IO_BUFFER_SIZE = 64 * 1024
        private const val GGUF_HEADER_READ_BYTES = 64 * 1024
        private const val MIN_GGUF_BYTES = 24L
        private const val STORAGE_SAFETY_MARGIN = 1.10
    }
}

private const val COPY_BUFFER_SIZE = 64 * 1024
private const val HEADER_PREFIX_LIMIT = 64 * 1024

private fun copyAndSyncFile(partFile: File, finalFile: File): Boolean = try {
    FileInputStream(partFile).use { input ->
        FileOutputStream(finalFile, false).use { output ->
            input.copyTo(output, bufferSize = COPY_BUFFER_SIZE)
            output.fd.sync()
        }
    }
    partFile.delete()
    finalFile.exists()
} catch (_: IOException) {
    finalFile.delete()
    false
}

private fun readGgufHeaderPrefix(input: java.io.InputStream): ByteArray {
    val headerBuffer = ByteArray(HEADER_PREFIX_LIMIT)
    var headerFilled = 0
    while (headerFilled < headerBuffer.size) {
        val read = input.read(headerBuffer, headerFilled, headerBuffer.size - headerFilled)
        if (read <= 0) break
        headerFilled += read
    }
    return headerBuffer.copyOf(headerFilled)
}

private fun pruneEmptyParents(startDir: File?, vararg stopRoots: File) {
    var current = startDir
    while (current != null && stopRoots.none { it.path == current.path }) {
        val children = current.listFiles()
        if (children != null && children.isEmpty()) {
            current.delete()
            current = current.parentFile
        } else {
            break
        }
    }
}

private fun sanitizeSegment(raw: String, fallback: String): String {
    val cleaned = raw
        .replace("..", "_")
        .replace('/', '_')
        .replace('\\', '_')
        .filter { ch -> ch.code >= 0x20 && ch.code != 0x7F }
        .trim()
    return cleaned.ifEmpty { fallback }.take(180)
}

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
