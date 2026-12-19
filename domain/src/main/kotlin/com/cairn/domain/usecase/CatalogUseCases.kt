package com.cairn.domain.usecase

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.ModelSearchQuery
import com.cairn.domain.model.PagedModels
import com.cairn.domain.model.SensitiveToken
import com.cairn.domain.model.TokenStatus
import com.cairn.domain.repository.HuggingFaceAuthRepository
import com.cairn.domain.repository.ModelCatalogRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class SearchModelsUseCase @Inject constructor(private val repository: ModelCatalogRepository) {
    suspend operator fun invoke(query: ModelSearchQuery): AppResult<PagedModels> = repository.searchModels(query)
}

class GetModelDetailUseCase @Inject constructor(private val repository: ModelCatalogRepository) {
    suspend operator fun invoke(repoId: String, forceRefresh: Boolean = false): AppResult<ModelDetail> =
        repository.getModelDetail(repoId = repoId, forceRefresh = forceRefresh)
}

class InspectGgufHeaderUseCase @Inject constructor(private val repository: ModelCatalogRepository) {
    suspend operator fun invoke(repoId: String, revision: String, filePath: String): AppResult<GgufHeaderInfo> =
        repository.inspectGgufHeader(repoId = repoId, revision = revision, filePath = filePath)
}

class ObserveHuggingFaceTokenStatusUseCase @Inject constructor(private val repository: HuggingFaceAuthRepository) {
    operator fun invoke(): Flow<TokenStatus> = repository.observeTokenStatus()
}

class SaveHuggingFaceTokenUseCase @Inject constructor(private val repository: HuggingFaceAuthRepository) {
    suspend operator fun invoke(token: SensitiveToken): AppResult<TokenStatus> = repository.saveAndVerifyToken(token)
}

class ClearHuggingFaceTokenUseCase @Inject constructor(private val repository: HuggingFaceAuthRepository) {
    suspend operator fun invoke() = repository.clearToken()
}

class ClearCachedCatalogUseCase @Inject constructor(private val repository: ModelCatalogRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.clearCachedCatalog()
}
