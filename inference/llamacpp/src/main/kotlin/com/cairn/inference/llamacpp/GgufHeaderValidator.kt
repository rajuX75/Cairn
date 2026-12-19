package com.cairn.inference.llamacpp

import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.inference.api.GgufHeaderSummary
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Bounds-checked GGUF v2/v3 header and metadata parser used for JVM tests,
 * multi-shard verification, and pre-flight validation before passing paths across JNI.
 */
object GgufHeaderValidator {
    private const val GGUF_MAGIC_LE = 0x46554747 // "GGUF"
    private const val HEADER_BYTES = 24
    private const val METADATA_PEEK_BYTES = 64 * 1024
    private const val MIN_VERSION = 2
    private const val MAX_VERSION = 3
    private const val MAX_TENSOR_COUNT = 1_000_000L
    private const val MAX_METADATA_KV_COUNT = 1_000_000L

    private val metadataParser = GgufHeaderMetadataParser()

    fun validatePath(path: String): AppError? = when {
        path.isBlank() -> AppError.InvalidModelFile("Model path is empty")
        path.contains("..") || path.any { it.code < 0x20 } ->
            AppError.InvalidModelFile("Rejected unsafe file path")
        !path.endsWith(".gguf", ignoreCase = true) ->
            AppError.InvalidModelFile("Only .gguf model files are supported")
        else -> null
    }

    fun inspectFile(file: File): AppResult<GgufHeaderSummary> {
        validatePath(file.path)?.let { return AppResult.Failure(it) }
        if (!file.exists() || !file.isFile) {
            return AppResult.Failure(AppError.InvalidModelFile("Model file does not exist: ${file.name}"))
        }
        val length = file.length()
        if (length < HEADER_BYTES) {
            return AppResult.Failure(AppError.InvalidModelFile("File is smaller than 24-byte GGUF header"))
        }

        val peekLength = length.coerceAtMost(METADATA_PEEK_BYTES.toLong()).toInt()
        val headerBytes = ByteArray(peekLength)
        val readError = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                raf.readFully(headerBytes)
            }
        }.exceptionOrNull()
        if (readError != null) {
            return AppResult.Failure(
                AppError.InvalidModelFile("Failed to read GGUF header", technicalDetail = readError.message),
            )
        }

        return inspectBytes(headerBytes, totalFileSize = length)
    }

    fun validateShardGroup(primaryPath: String, shardPaths: List<String>): AppResult<GgufHeaderSummary> {
        val allPaths = if (shardPaths.isEmpty()) listOf(primaryPath) else shardPaths
        val primarySummary = when (val first = inspectFile(File(allPaths.first()))) {
            is AppResult.Success -> first.data
            is AppResult.Failure -> return first
        }
        var totalSize = primarySummary.fileSizeBytes
        for (i in 1 until allPaths.size) {
            when (val next = inspectFile(File(allPaths[i]))) {
                is AppResult.Success -> totalSize += next.data.fileSizeBytes
                is AppResult.Failure -> return next
            }
        }
        return AppResult.Success(primarySummary.copy(fileSizeBytes = totalSize))
    }

    fun inspectBytes(bytes: ByteArray, totalFileSize: Long = bytes.size.toLong()): AppResult<GgufHeaderSummary> {
        if (bytes.size < HEADER_BYTES) {
            return AppResult.Failure(AppError.InvalidModelFile("Buffer smaller than 24-byte GGUF header"))
        }

        val buf = ByteBuffer.wrap(bytes, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.int
        val version = buf.int
        val tensorCount = buf.long
        val metadataKvCount = buf.long

        val failure: AppError? = when {
            magic != GGUF_MAGIC_LE -> AppError.InvalidModelFile("Invalid GGUF magic bytes")
            version !in MIN_VERSION..MAX_VERSION -> AppError.UnsupportedArchitecture(
                architecture = "GGUF v$version",
                technicalDetail = "Supported GGUF versions are v2 and v3.",
            )
            tensorCount < 0L || tensorCount > MAX_TENSOR_COUNT ->
                AppError.InvalidModelFile("GGUF tensor count out of bounds: $tensorCount")
            metadataKvCount < 0L || metadataKvCount > MAX_METADATA_KV_COUNT ->
                AppError.InvalidModelFile("GGUF metadata KV count out of bounds: $metadataKvCount")
            else -> null
        }
        if (failure != null) return AppResult.Failure(failure)

        val kvInfo = metadataParser.parse(bytes)
        return AppResult.Success(
            GgufHeaderSummary(
                version = version,
                tensorCount = tensorCount,
                metadataKvCount = metadataKvCount,
                fileSizeBytes = totalFileSize,
                architecture = kvInfo?.architecture,
                contextLength = kvInfo?.contextLength,
                chatTemplate = kvInfo?.chatTemplate,
            ),
        )
    }
}
