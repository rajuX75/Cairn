package com.cairn.core.network.di

import com.cairn.core.common.IoDispatcher
import com.cairn.core.network.auth.AndroidKeystoreTokenStore
import com.cairn.core.network.auth.HuggingFaceTokenStore
import com.cairn.core.network.connectivity.AndroidConnectivityRepository
import com.cairn.core.network.hub.HubApi
import com.cairn.core.network.hub.OkHttpHubApi
import com.cairn.domain.repository.ConnectivityRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DownloadHttpClient

@Module
@InstallIn(SingletonComponent::class)
abstract class NetworkBindingsModule {
    @Binds
    @Singleton
    abstract fun bindTokenStore(impl: AndroidKeystoreTokenStore): HuggingFaceTokenStore

    @Binds
    @Singleton
    abstract fun bindConnectivityRepository(impl: AndroidConnectivityRepository): ConnectivityRepository
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideHubJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideHubOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    @DownloadHttpClient
    fun provideDownloadOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideHubApi(
        client: OkHttpClient,
        @DownloadHttpClient downloadClient: OkHttpClient,
        json: Json,
        tokenStore: HuggingFaceTokenStore,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): HubApi = OkHttpHubApi(
        client = client,
        json = json,
        tokenStore = tokenStore,
        ioDispatcher = ioDispatcher,
        downloadClient = downloadClient,
    )
}
