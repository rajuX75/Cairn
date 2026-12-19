package com.cairn.domain.catalog

import com.cairn.domain.model.LicenseCategory
import com.cairn.domain.model.LicenseNotice
import java.util.Locale
import javax.inject.Inject

/**
 * Maps Hugging Face license identifiers (and tags such as `license:apache-2.0`) to clear,
 * plain-language license notices displayed prominently on Model Details.
 */
class LicenseClassifier @Inject constructor() {

    fun classify(rawLicense: String?, tags: List<String> = emptyList()): LicenseNotice {
        val candidate = rawLicense?.trim()?.takeIf { it.isNotEmpty() }
            ?: tags.firstOrNull { it.startsWith("license:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        if (candidate == null) {
            return LicenseNotice(
                identifier = null,
                displayName = "Unspecified license",
                category = LicenseCategory.UNKNOWN,
                summary = "No license metadata was declared on Hugging Face. Review the model card before use.",
            )
        }

        val normalized = candidate.lowercase(Locale.US)
        return when {
            normalized in PERMISSIVE_LICENSES -> LicenseNotice(
                identifier = candidate,
                displayName = formatDisplayName(candidate),
                category = LicenseCategory.PERMISSIVE,
                summary = "Permissive open-source license. Commercial and personal offline use is generally allowed.",
            )
            normalized.contains("llama") || normalized.contains("gemma") || normalized.contains("qwen") ->
                LicenseNotice(
                    identifier = candidate,
                    displayName = formatDisplayName(candidate),
                    category = LicenseCategory.RESTRICTED_COMMUNITY,
                    summary = "Community model license with specific acceptable-use or attribution terms. " +
                        "Review before redistribution.",
                )
            normalized.contains("cc-by-nc") || normalized.contains("noncommercial") || normalized.contains("nc-") ->
                LicenseNotice(
                    identifier = candidate,
                    displayName = formatDisplayName(candidate),
                    category = LicenseCategory.NON_COMMERCIAL,
                    summary = "Non-commercial license. Personal research use only; " +
                        "commercial deployment is restricted.",
                )
            else -> LicenseNotice(
                identifier = candidate,
                displayName = formatDisplayName(candidate),
                category = LicenseCategory.UNKNOWN,
                summary = "Custom or unrecognized license ($candidate). Verify permissions on Hugging Face.",
            )
        }
    }

    private fun formatDisplayName(identifier: String): String = when (identifier.lowercase(Locale.US)) {
        "apache-2.0" -> "Apache 2.0"
        "mit" -> "MIT License"
        "bsd-3-clause" -> "BSD 3-Clause"
        "bsd-2-clause" -> "BSD 2-Clause"
        "cc0-1.0" -> "CC0 1.0 Public Domain"
        "gemma" -> "Gemma Terms of Use"
        else -> identifier.replace('-', ' ').replaceFirstChar { it.titlecase(Locale.US) }
    }

    companion object {
        private val PERMISSIVE_LICENSES = setOf(
            "apache-2.0",
            "mit",
            "bsd-2-clause",
            "bsd-3-clause",
            "isc",
            "cc0-1.0",
            "unlicense",
            "mpl-2.0",
        )
    }
}
