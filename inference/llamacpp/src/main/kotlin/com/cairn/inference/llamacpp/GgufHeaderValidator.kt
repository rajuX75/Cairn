package com.cairn.inference.llamacpp

import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.inference.api.GgufHeaderSummary
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin, bounds-checked GGUF v2/v3 header validator used for preflight validation and
 * metadata extraction alongside the native JNI header inspector.
 */
object GgufHeaderValidator {
    private const val GGUF_MAGIC_LE = 0x46554747 // "GGUF"
    private const val MIN_HEADER_BYTES = 24
    private const val MIN_VERSION = 2
    private const val MAX_VERSION = 3
    private const val MAX_SANE_TENSORS = 1_000_000L
    private const val MAX_SANE_KV = 1_000_000L
    private const val HEADER_PREFIX_BYTES = 64 * 1024

    private val metadataParser = GgufHeaderMetadataParser()

    fun isSafePath(path: String): Boolean {
        if (path.isBlank() || path.contains("..")) return false
        return path.none { it.code < 0x20 }
    }

    fun inspectFile(path: String): Pair<GgufHeaderSummary, GgufHeaderInfo?>? {
        val file = if (isSafePath(path)) File(path) else return null
        val isReadableFile = file.exists() && file.isFile && file.length() >= MIN_HEADER_BYTES
        val prefix = if (isReadableFile) readPrefix(file) else return null
        val parsed = parseHeader(prefix, file.length())
        return parsed
    }

    private fun parseHeader(prefix: ByteArray, fileSize: Long): Pair<GgufHeaderSummary, GgufHeaderInfo?>? {
        if (prefix.size < MIN_HEADER_BYTES) return null
        val buffer = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buffer.int
        val version = buffer.int
        val tensorCount = buffer.long
        val kvCount = buffer.long
        val isValid = magic == GGUF_MAGIC_LE &&
            version in MIN_VERSION..MAX_VERSION &&
            tensorCount in 0L..MAX_SANE_TENSORS &&
            kvCount in 0L..MAX_SANE_KV
        if (!isValid) return null

        val metadata = metadataParser.parse(prefix)
        val summary = GgufHeaderSummary(
            version = version,
            tensorCount = tensorCount,
            metadataKvCount = kvCount,
            fileSizeBytes = fileSize,
            architecture = metadata?.architecture,
            contextLength = metadata?.contextLength,
            chatTemplate = metadata?.chatTemplate,
        )
        return summary to metadata
    }

    fun mergeMetadata(
        base: GgufHeaderSummary,
        nativeMeta: NativeLoadedMetadata?,
        parsedMeta: GgufHeaderInfo?,
    ): GgufHeaderSummary = base.copy(
        architecture = nativeMeta?.architecture ?: parsedMeta?.architecture ?: base.architecture,
        contextLength = nativeMeta?.contextLength ?: parsedMeta?.contextLength ?: base.contextLength,
        chatTemplate = nativeMeta?.chatTemplate ?: parsedMeta?.chatTemplate ?: base.chatTemplate,
    )

    private fun readPrefix(file: File): ByteArray {
        val target = file.length().coerceAtMost(HEADER_PREFIX_BYTES.toLong()).toInt()
        val buffer = ByteArray(target)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < target) {
                val read = input.read(buffer, offset, target - offset)
                if (read <= 0) break
                offset += read
            }
            return if (offset == target) buffer else buffer.copyOf(offset)
        }
    }
}
