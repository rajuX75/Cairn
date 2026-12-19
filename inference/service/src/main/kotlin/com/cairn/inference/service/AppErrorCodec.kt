package com.cairn.inference.service

import com.cairn.domain.error.AppError

internal object AppErrorCodec {
    fun toError(errorCode: String?, detail: String?): AppError = when (errorCode) {
        "OUT_OF_MEMORY" -> AppError.OutOfMemory(
            estimatedBytes = 0L,
            availableBytes = 0L,
            technicalDetail = detail,
        )
        "UNSUPPORTED_ARCHITECTURE" -> AppError.UnsupportedArchitecture(
            architecture = detail ?: "unknown",
            technicalDetail = detail,
        )
        "INVALID_MODEL_FILE" -> AppError.InvalidModelFile(
            reason = detail ?: "Invalid or corrupt GGUF model file.",
            technicalDetail = detail,
        )
        "CORRUPT" -> AppError.Corrupt(technicalDetail = detail)
        "ENGINE_CRASH" -> AppError.EngineCrash(technicalDetail = detail)
        else -> AppError.Unknown(technicalDetail = detail)
    }
}
