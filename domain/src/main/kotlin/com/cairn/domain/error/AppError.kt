package com.cairn.domain.error

sealed interface AppError {
    val code: String
    val technicalDetail: String?

    data class NetworkError(override val technicalDetail: String? = null) : AppError {
        override val code: String = "NETWORK_ERROR"
    }

    data class RateLimited(val retryAfterSeconds: Long? = null, override val technicalDetail: String? = null) :
        AppError {
        override val code: String = "RATE_LIMITED"
    }

    data class Gated(val repoId: String, override val technicalDetail: String? = null) : AppError {
        override val code: String = "GATED"
    }

    data class InsufficientStorage(
        val requiredBytes: Long,
        val availableBytes: Long,
        override val technicalDetail: String? = null,
    ) : AppError {
        override val code: String = "INSUFFICIENT_STORAGE"
    }

    data class Corrupt(
        val expectedHash: String? = null,
        val actualHash: String? = null,
        override val technicalDetail: String? = null,
    ) : AppError {
        override val code: String = "CORRUPT"
    }

    data class OutOfMemory(
        val estimatedBytes: Long,
        val availableBytes: Long,
        override val technicalDetail: String? = null,
    ) : AppError {
        override val code: String = "OUT_OF_MEMORY"
    }

    data class UnsupportedArchitecture(val architecture: String, override val technicalDetail: String? = null) :
        AppError {
        override val code: String = "UNSUPPORTED_ARCHITECTURE"
    }

    data class EngineCrash(val exitCode: Int? = null, override val technicalDetail: String? = null) : AppError {
        override val code: String = "ENGINE_CRASH"
    }

    data class InvalidModelFile(val reason: String, override val technicalDetail: String? = null) : AppError {
        override val code: String = "INVALID_MODEL_FILE"
    }

    data class DuplicateDownload(val displayName: String, override val technicalDetail: String? = null) : AppError {
        override val code: String = "DUPLICATE_DOWNLOAD"
    }

    data class WifiRequired(override val technicalDetail: String? = null) : AppError {
        override val code: String = "WIFI_REQUIRED"
    }

    data class Unknown(override val technicalDetail: String? = null) : AppError {
        override val code: String = "UNKNOWN"
    }
}

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}
