package com.cairn.data.chat

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.BenchmarkResultDao
import com.cairn.core.database.entity.BenchmarkResultEntity
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.repository.BenchmarkRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class BenchmarkRepositoryImpl @Inject constructor(
    private val benchmarkResultDao: BenchmarkResultDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : BenchmarkRepository {

    override fun observeBenchmarks(installedModelId: String): Flow<List<BenchmarkSummary>> =
        benchmarkResultDao.observeForInstalledModel(installedModelId).map { entities ->
            entities.map { it.toDomain() }
        }

    override fun observeAllBenchmarks(): Flow<List<BenchmarkSummary>> =
        benchmarkResultDao.observeAll().map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun recordBenchmark(summary: BenchmarkSummary): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            benchmarkResultDao.insert(
                BenchmarkResultEntity(
                    id = summary.id,
                    installedModelId = summary.installedModelId,
                    deviceFingerprint = summary.deviceFingerprint,
                    tokensPerSec = summary.tokensPerSec,
                    ttftMs = summary.ttftMs,
                    contextLen = summary.contextLen,
                    createdAt = summary.createdAtMillis,
                ),
            )
            AppResult.Success(Unit)
        }.getOrElse { err ->
            AppResult.Failure(AppError.Unknown(err.message))
        }
    }

    override suspend fun clearBenchmarks(): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            benchmarkResultDao.deleteAll()
            AppResult.Success(Unit)
        }.getOrElse { err ->
            AppResult.Failure(AppError.Unknown(err.message))
        }
    }

    private fun BenchmarkResultEntity.toDomain(): BenchmarkSummary = BenchmarkSummary(
        id = id,
        installedModelId = installedModelId,
        deviceFingerprint = deviceFingerprint,
        tokensPerSec = tokensPerSec,
        ttftMs = ttftMs,
        contextLen = contextLen,
        createdAtMillis = createdAt,
    )
}
