package com.cairn.domain.catalog

import com.cairn.domain.model.GgufHeaderInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject

/**
 * Defensive, bounds-checked GGUF v2/v3 header parser designed for untrusted partial byte prefixes
 * (typically a 64 KB HTTP Range request) or local GGUF files.
 *
 * Extracts key architectural fields needed for compatibility estimation without ever allocating
 * large arrays or throwing uncaught exceptions on truncated/malformed input.
 */
class GgufHeaderMetadataParser @Inject constructor() {

    fun parse(bytes: ByteArray): GgufHeaderInfo? {
        if (!hasGgufMagic(bytes)) return null

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(4)

        val version = buffer.int
        if (version !in 2..3) return null

        val tensorCount = buffer.long
        val metadataKvCount = buffer.long
        if (tensorCount < 0L || metadataKvCount < 0L) return null

        val maxEntriesToInspect = metadataKvCount.coerceAtMost(MAX_KV_INSPECT.toLong()).toInt()
        val parsedFields = readKeyValues(buffer, maxEntriesToInspect)

        return GgufHeaderInfo(
            formatVersion = version,
            architecture = parsedFields.architecture,
            contextLength = parsedFields.contextLength,
            blockCount = parsedFields.blockCount,
            headCount = parsedFields.headCount,
            headCountKv = parsedFields.headCountKv,
            embeddingLength = parsedFields.embeddingLength,
            fileType = parsedFields.fileType,
            chatTemplate = parsedFields.chatTemplate,
        )
    }

    private fun readKeyValues(buffer: ByteBuffer, maxEntries: Int): ParsedFields {
        val fields = ParsedFields()
        var index = 0
        var canContinue = true
        while (index < maxEntries && canContinue && buffer.remaining() >= 12) {
            val key = readString(buffer, maxBytes = MAX_KEY_BYTES)
            val valueType = if (key != null && buffer.remaining() >= 4) buffer.int else null
            canContinue = if (key != null && valueType != null) {
                consumeValue(buffer, key, valueType, fields)
            } else {
                false
            }
            index++
        }
        return fields
    }

    private fun hasGgufMagic(bytes: ByteArray): Boolean =
        bytes.size >= MIN_HEADER_BYTES && String(bytes, 0, 4, Charsets.US_ASCII) == "GGUF"

    private fun consumeValue(buffer: ByteBuffer, key: String, valueType: Int, fields: ParsedFields): Boolean =
        when (valueType) {
            TYPE_UINT8, TYPE_INT8, TYPE_BOOL -> consumeNumeric(readByteAsInt(buffer), key, fields)
            TYPE_UINT16, TYPE_INT16 -> consumeNumeric(readShortAsInt(buffer), key, fields)
            TYPE_UINT32, TYPE_INT32 -> consumeNumeric(readInt(buffer), key, fields)
            TYPE_UINT64, TYPE_INT64 -> consumeNumeric(readLongAsInt(buffer), key, fields)
            TYPE_FLOAT32 -> skipBytes(buffer, 4L)
            TYPE_FLOAT64 -> skipBytes(buffer, 8L)
            TYPE_STRING -> consumeString(buffer, key, fields)
            TYPE_ARRAY -> skipArray(buffer)
            else -> false
        }

    private fun consumeNumeric(value: Int?, key: String, fields: ParsedFields): Boolean {
        if (value == null) return false
        applyNumericField(key, value, fields)
        return true
    }

    private fun consumeString(buffer: ByteBuffer, key: String, fields: ParsedFields): Boolean {
        val strVal = readString(buffer, maxBytes = MAX_STRING_VALUE_BYTES) ?: return false
        when (key) {
            "general.architecture" -> fields.architecture = strVal.trim().lowercase()
            "tokenizer.chat_template" -> fields.chatTemplate = sanitizeTemplate(strVal)
        }
        return true
    }

    private fun sanitizeTemplate(raw: String): String? {
        val cleaned = buildString(raw.length.coerceAtMost(MAX_CHAT_TEMPLATE_CHARS)) {
            for (ch in raw) {
                if (length >= MAX_CHAT_TEMPLATE_CHARS) break
                val isAllowedControl = ch == '\n' || ch == '\r' || ch == '\t'
                if (ch.code >= 0x20 || isAllowedControl) {
                    append(ch)
                }
            }
        }.trim()
        return cleaned.ifEmpty { null }
    }

    private fun applyNumericField(key: String, value: Int, fields: ParsedFields) {
        when {
            key == "general.file_type" -> fields.fileType = value
            key.endsWith(".context_length") -> fields.contextLength = value
            key.endsWith(".block_count") -> fields.blockCount = value
            key.endsWith(".attention.head_count") -> fields.headCount = value
            key.endsWith(".attention.head_count_kv") -> fields.headCountKv = value
            key.endsWith(".embedding_length") -> fields.embeddingLength = value
        }
    }

    private fun skipArray(buffer: ByteBuffer): Boolean {
        if (buffer.remaining() < 12) return false
        val elementType = buffer.int
        val count = buffer.long
        if (count < 0L || count > MAX_ARRAY_ELEMENTS) return false
        return if (elementType == TYPE_STRING) {
            skipStringArray(buffer, count.toInt())
        } else {
            skipFixedArray(buffer, elementType, count)
        }
    }

    private fun skipFixedArray(buffer: ByteBuffer, elementType: Int, count: Long): Boolean {
        val elemSize = fixedTypeSize(elementType) ?: return false
        val totalBytes = count * elemSize
        return totalBytes >= 0L && skipBytes(buffer, totalBytes)
    }

    private fun skipStringArray(buffer: ByteBuffer, count: Int): Boolean {
        for (i in 0 until count) {
            if (!skipString(buffer)) return false
        }
        return true
    }

    private fun fixedTypeSize(type: Int): Long? = when (type) {
        TYPE_UINT8, TYPE_INT8, TYPE_BOOL -> 1L
        TYPE_UINT16, TYPE_INT16 -> 2L
        TYPE_UINT32, TYPE_INT32, TYPE_FLOAT32 -> 4L
        TYPE_UINT64, TYPE_INT64, TYPE_FLOAT64 -> 8L
        else -> null
    }

    private fun readString(buffer: ByteBuffer, maxBytes: Int): String? {
        if (buffer.remaining() < 8) return null
        val lenLong = buffer.long
        if (lenLong < 0L || lenLong > maxBytes.toLong() || lenLong > buffer.remaining().toLong()) return null
        val len = lenLong.toInt()
        val data = ByteArray(len)
        buffer.get(data)
        return String(data, Charsets.UTF_8)
    }

    private fun skipString(buffer: ByteBuffer): Boolean {
        if (buffer.remaining() < 8) return false
        val lenLong = buffer.long
        if (lenLong < 0L || lenLong > buffer.remaining().toLong()) return false
        return skipBytes(buffer, lenLong)
    }

    private fun readByteAsInt(buffer: ByteBuffer): Int? =
        if (buffer.remaining() < 1) null else buffer.get().toInt() and 0xFF

    private fun readShortAsInt(buffer: ByteBuffer): Int? =
        if (buffer.remaining() < 2) null else buffer.short.toInt() and 0xFFFF

    private fun readInt(buffer: ByteBuffer): Int? = if (buffer.remaining() < 4) null else buffer.int

    private fun readLongAsInt(buffer: ByteBuffer): Int? =
        if (buffer.remaining() < 8) null else buffer.long.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    private fun skipBytes(buffer: ByteBuffer, count: Long): Boolean {
        if (count < 0L || count > buffer.remaining().toLong()) return false
        buffer.position(buffer.position() + count.toInt())
        return true
    }

    private data class ParsedFields(
        var architecture: String? = null,
        var contextLength: Int? = null,
        var blockCount: Int? = null,
        var headCount: Int? = null,
        var headCountKv: Int? = null,
        var embeddingLength: Int? = null,
        var fileType: Int? = null,
        var chatTemplate: String? = null,
    )

    companion object {
        private const val MIN_HEADER_BYTES = 24
        private const val MAX_KV_INSPECT = 256
        private const val MAX_KEY_BYTES = 256
        private const val MAX_STRING_VALUE_BYTES = 16_384
        private const val MAX_CHAT_TEMPLATE_CHARS = 8_192
        private const val MAX_ARRAY_ELEMENTS = 4096L

        private const val TYPE_UINT8 = 0
        private const val TYPE_INT8 = 1
        private const val TYPE_UINT16 = 2
        private const val TYPE_INT16 = 3
        private const val TYPE_UINT32 = 4
        private const val TYPE_INT32 = 5
        private const val TYPE_FLOAT32 = 6
        private const val TYPE_BOOL = 7
        private const val TYPE_STRING = 8
        private const val TYPE_ARRAY = 9
        private const val TYPE_UINT64 = 10
        private const val TYPE_INT64 = 11
        private const val TYPE_FLOAT64 = 12
    }
}
