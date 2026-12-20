package com.cairn.inference.llamacpp

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Reassembles split multi-byte UTF-8 sequences (such as 4-byte emoji) emitted across token
 * boundaries and holds back potential stop-sequence prefixes so stop markers never leak to UI.
 */
class StreamingUtf8StopBuffer(rawStopSequences: List<String>) {
    private val stopSequences: List<String> = rawStopSequences
        .filter { it.isNotEmpty() }
        .distinct()
        .sortedByDescending { it.length }

    private val maxStopLength: Int = stopSequences.maxOfOrNull { it.length } ?: 0
    private var pendingBytes: ByteArray = ByteArray(0)
    private val holdback = StringBuilder()

    var hitStopSequence: Boolean = false
        private set

    fun pushBytes(bytes: ByteArray): String {
        if (hitStopSequence || bytes.isEmpty()) return ""
        val combined = if (pendingBytes.isEmpty()) bytes else pendingBytes + bytes
        val decoded = decodeCompleteUtf8Prefix(combined)
        if (decoded.isEmpty()) return ""
        return pushText(decoded)
    }

    fun flush(): String {
        val remaining = buildString {
            if (pendingBytes.isNotEmpty()) {
                append(String(pendingBytes, Charsets.UTF_8))
                pendingBytes = ByteArray(0)
            }
            if (!hitStopSequence && holdback.isNotEmpty()) {
                append(holdback)
            }
            holdback.clear()
        }
        return if (hitStopSequence) "" else stripStopAtTail(remaining)
    }

    private fun pushText(text: String): String {
        holdback.append(text)
        if (stopSequences.isEmpty()) {
            val out = holdback.toString()
            holdback.clear()
            return out
        }

        val current = holdback.toString()
        val matchedIndex = findEarliestStopIndex(current)
        if (matchedIndex >= 0) {
            hitStopSequence = true
            holdback.clear()
            return current.substring(0, matchedIndex)
        }

        val safeKeep = computePotentialSuffixLength(current)
        val emitEnd = (current.length - safeKeep).coerceAtLeast(0)
        if (emitEnd == 0) return ""

        val emit = current.substring(0, emitEnd)
        holdback.delete(0, emitEnd)
        return emit
    }

    private fun stripStopAtTail(text: String): String {
        if (stopSequences.isEmpty() || text.isEmpty()) return text
        val idx = findEarliestStopIndex(text)
        return if (idx >= 0) {
            hitStopSequence = true
            text.substring(0, idx)
        } else {
            text
        }
    }

    private fun findEarliestStopIndex(text: String): Int {
        var best = -1
        for (stop in stopSequences) {
            val idx = text.indexOf(stop)
            if (idx >= 0 && (best < 0 || idx < best)) {
                best = idx
            }
        }
        return best
    }

    private fun computePotentialSuffixLength(text: String): Int {
        if (maxStopLength <= 1) return 0
        val maxCheck = (maxStopLength - 1).coerceAtMost(text.length)
        for (len in maxCheck downTo 1) {
            val suffix = text.substring(text.length - len)
            if (stopSequences.any { it.startsWith(suffix) }) {
                return len
            }
        }
        return 0
    }

    private fun decodeCompleteUtf8Prefix(input: ByteArray): String {
        val completeLength = findCompleteUtf8Length(input)
        pendingBytes = if (completeLength < input.size) {
            input.copyOfRange(completeLength, input.size)
        } else {
            ByteArray(0)
        }
        if (completeLength == 0) return ""

        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return try {
            decoder.decode(ByteBuffer.wrap(input, 0, completeLength)).toString()
        } catch (_: CharacterCodingException) {
            String(input, 0, completeLength, Charsets.UTF_8)
        }
    }

    private fun findCompleteUtf8Length(bytes: ByteArray): Int {
        var index = bytes.size
        var continuationCount = 0
        while (index > 0 && continuationCount < 3) {
            val b = bytes[index - 1].toInt() and 0xFF
            if ((b and 0xC0) == 0x80) {
                continuationCount++
                index--
            } else {
                val expectedLen = utf8LeadByteLength(b)
                val availableLen = bytes.size - (index - 1)
                return if (expectedLen > availableLen) {
                    index - 1
                } else {
                    bytes.size
                }
            }
        }
        // Only trailing continuation bytes without a lead byte yet
        return bytes.size
    }

    private fun utf8LeadByteLength(unsignedByte: Int): Int = when {
        (unsignedByte and 0x80) == 0 -> 1
        (unsignedByte and 0xE0) == 0xC0 -> 2
        (unsignedByte and 0xF0) == 0xE0 -> 3
        (unsignedByte and 0xF8) == 0xF0 -> 4
        else -> 1
    }
}
