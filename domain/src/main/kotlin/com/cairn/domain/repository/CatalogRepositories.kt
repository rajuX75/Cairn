package com.cairn.domain.repository

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.ModelSearchQuery
import com.cairn.domain.model.PagedModels
import com.cairn.domain.model.SensitiveToken
import com.cairn.domain.model.TokenStatus
import kotlinx.coroutines.flow.Flow

interface ModelCatalogRepository {
    suspend fun searchModels(query: ModelSearchQuery): AppResult<PagedModels>
    suspend fun getModelDetail(repoId: String, forceRefresh: Boolean = false): AppResult<ModelDetail>
    suspend fun inspectGgufHeader(repoId: String, revision: String, filePath: String): AppResult<GgufHeaderInfo>
    suspend fun clearCachedCatalog(): AppResult<Unit>
}

interface HuggingFaceAuthRepository {
    fun observeTokenStatus(): Flow<TokenStatus>
    suspend fun saveAndVerifyToken(token: SensitiveToken): AppResult<TokenStatus>
    suspend fun clearToken()
}
