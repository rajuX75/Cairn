package com.cairn.data.models

import com.cairn.core.common.IoDispatcher
import com.cairn.core.common.Redacted
import com.cairn.core.network.auth.HuggingFaceTokenStore
import com.cairn.core.network.hub.HubApi
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.SensitiveToken
import com.cairn.domain.model.TokenStatus
import com.cairn.domain.repository.ConnectivityRepository
import com.cairn.domain.repository.HuggingFaceAuthRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

@Singleton
class HuggingFaceAuthRepositoryImpl @Inject constructor(
    private val hubApi: HubApi,
    private val tokenStore: HuggingFaceTokenStore,
    private val connectivityRepository: ConnectivityRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : HuggingFaceAuthRepository {

    override fun observeTokenStatus(): Flow<TokenStatus> = tokenStore.observeTokenStatus()

    override suspend fun saveAndVerifyToken(token: SensitiveToken): AppResult<TokenStatus> = withContext(ioDispatcher) {
        val trimmed = token.value().trim()
        if (trimmed.isEmpty()) {
            return@withContext AppResult.Failure(
                AppError.InvalidModelFile(reason = "Token cannot be empty."),
            )
        }
        if (!connectivityRepository.currentNetworkStatus().isOnline) {
            return@withContext AppResult.Failure(
                AppError.NetworkError("Offline: reconnect to verify your Hugging Face token."),
            )
        }

        val redacted = Redacted(trimmed)
        when (val whoAmI = hubApi.whoAmI(redacted)) {
            is AppResult.Success -> {
                val now = System.currentTimeMillis()
                val username = whoAmI.data.name?.takeIf { it.isNotBlank() }
                    ?: whoAmI.data.fullname?.takeIf { it.isNotBlank() }
                tokenStore.writeToken(token = redacted, username = username, verifiedAtMillis = now)
                AppResult.Success(
                    TokenStatus(
                        isConfigured = true,
                        username = username,
                        verifiedAtMillis = now,
                    ),
                )
            }
            is AppResult.Failure -> whoAmI
        }
    }

    override suspend fun clearToken() = withContext(ioDispatcher) {
        tokenStore.clearToken()
    }
}
