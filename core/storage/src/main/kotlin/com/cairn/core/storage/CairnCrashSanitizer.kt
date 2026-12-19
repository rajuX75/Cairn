package com.cairn.core.storage

/**
 * Scrubs sensitive tokens, credentials, email addresses, and user-specific directory segments
 * from local crash traces and diagnostic bundles so private secrets never touch disk or clipboard.
 */
object CairnCrashSanitizer {
    private val hfTokenRegex = Regex("""hf_[A-Za-z0-9_-]{6,}""")
    private val bearerRegex = Regex("""(?i)(bearer\s+|authorization[:=]\s*)\S+""")
    private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val userDirRegex = Regex("""/data/user/\d+/[^\s/:]+""")

    private const val MAX_TRACE_CHARS = 8_192
    private const val MAX_SUMMARY_CHARS = 240

    fun sanitizeTrace(raw: String): String {
        val redacted = raw
            .replace(hfTokenRegex, "<redacted_hf_token>")
            .replace(bearerRegex, "$1<redacted_auth>")
            .replace(emailRegex, "<redacted_email>")
            .replace(userDirRegex, "/data/user/<app>")
            .replace("\r\n", "\n")
        return if (redacted.length > MAX_TRACE_CHARS) {
            redacted.take(MAX_TRACE_CHARS) + "\n… [truncated]"
        } else {
            redacted
        }
    }

    fun sanitizeSummary(raw: String): String {
        val cleaned = sanitizeTrace(raw)
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .trim()
        return cleaned.ifEmpty { "Unexpected local runtime interruption" }.take(MAX_SUMMARY_CHARS)
    }
}
