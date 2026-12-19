package com.cairn.data.models

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cairn.core.common.Redacted
import com.cairn.core.database.CairnDatabase
import com.cairn.core.network.dto.HubLfsDto
import com.cairn.core.network.dto.HubModelSummaryDto
import com.cairn.core.network.dto.HubTreeEntryDto
import com.cairn.core.network.dto.HubWhoAmIDto
import com.cairn.core.network.hub.HubApi
import com.cairn.core.network.hub.HubModelDetailResponse
import com.cairn.core.network.hub.HubPageResponse
import com.cairn.domain.catalog.GgufFileGrouper
import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.catalog.LicenseClassifier
import com.cairn.domain.catalog.MarkdownSanitizer
import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BackendAvailability
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.ModelSearchQuery
import com.cairn.domain.model.ModelSort
import com.cairn.domain.model.NetworkStatus
import com.cairn.domain.model.ParameterSizeFilter
import com.cairn.domain.model.ThermalLevel
import com.cairn.domain.repository.ConnectivityRepository
import com.cairn.domain.repository.DeviceProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModelCatalogRepositoryImplTest {

    private lateinit var database: CairnDatabase
    private lateinit var fakeHubApi: FakeHubApi
    private lateinit var fakeConnectivity: FakeConnectivityRepository
    private lateinit var repository: ModelCatalogRepositoryImpl

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CairnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeHubApi = FakeHubApi()
        fakeConnectivity = FakeConnectivityRepository()
        repository = ModelCatalogRepositoryImpl(
            hubApi = fakeHubApi,
            modelDao = database.modelDao(),
            deviceProfileRepository = FakeDeviceProfileRepository(),
            connectivityRepository = fakeConnectivity,
            fileGrouper = GgufFileGrouper(),
            headerParser = GgufHeaderMetadataParser(),
            compatibilityEvaluator = CompatibilityEvaluator(),
            markdownSanitizer = MarkdownSanitizer(),
            licenseClassifier = LicenseClassifier(),
            json = Json { ignoreUnknownKeys = true },
            ioDispatcher = Dispatchers.IO,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `searchModels caches results in Room and serves offline fallback when network fails`() = runTest {
        val online = repository.searchModels(ModelSearchQuery(search = "qwen"))
        assertTrue(online is AppResult.Success)
        val onlinePage = (online as AppResult.Success).data
        assertFalse(onlinePage.fromCache)
        assertEquals(1, onlinePage.items.size)
        assertEquals("Qwen/Qwen2.5-3B-Instruct-GGUF", onlinePage.items.first().repoId)

        fakeHubApi.failNetwork = true
        val offline = repository.searchModels(ModelSearchQuery(search = "qwen"))
        assertTrue(offline is AppResult.Success)
        val offlinePage = (offline as AppResult.Success).data
        assertTrue(offlinePage.fromCache)
        assertEquals(1, offlinePage.items.size)
        assertEquals("Qwen/Qwen2.5-3B-Instruct-GGUF", offlinePage.items.first().repoId)
    }

    @Test
    fun `getModelDetail groups GGUF files, evaluates compatibility, picks recommendation, and sanitizes README`() =
        runTest {
            val result = repository.getModelDetail("Qwen/Qwen2.5-3B-Instruct-GGUF")
            assertTrue(result is AppResult.Success)
            val detail = (result as AppResult.Success).data
            assertEquals("rev-sha-123", detail.defaultRevision)
            assertEquals(1, detail.fileGroups.size)
            assertEquals(1, detail.excludedFileCount) // README.md excluded
            assertNotNull(detail.recommendedGroupId)
            assertEquals(CompatibilityLabel.EXCELLENT, detail.fileGroups.first().compatibility?.label)
            assertTrue(detail.readmeBlocks.isNotEmpty())
        }

    @Test
    fun `getModelDetail refresh preserves active download and installed_model rows instead of cascade deleting`() =
        runTest {
            val initial = repository.getModelDetail("Qwen/Qwen2.5-3B-Instruct-GGUF")
            assertTrue(initial is AppResult.Success)
            val detail = (initial as AppResult.Success).data
            val fileId = detail.fileGroups.first().files.first().id
            val groupId = detail.fileGroups.first().groupId

            database.downloadDao().upsert(
                com.cairn.core.database.entity.DownloadEntity(
                    id = "dl-active",
                    modelFileId = fileId,
                    state = "DOWNLOADING",
                    bytesDownloaded = 128L,
                    bytesTotal = 2_000_000_000L,
                    etag = "\"etag\"",
                    tempPath = "/tmp/a.part",
                    errorCode = null,
                    createdAt = 100L,
                    updatedAt = 200L,
                    repoId = detail.summary.repoId,
                    fileGroupId = groupId,
                ),
            )
            database.installedModelDao().upsert(
                com.cairn.core.database.entity.InstalledModelEntity(
                    id = "inst-active",
                    modelId = detail.summary.repoId,
                    fileGroupId = groupId,
                    localPath = "/tmp/model.gguf",
                    installedAt = 100L,
                    verifiedAt = 200L,
                    status = "READY",
                    isDefault = true,
                ),
            )

            val refreshed = repository.getModelDetail("Qwen/Qwen2.5-3B-Instruct-GGUF", forceRefresh = true)
            assertTrue(refreshed is AppResult.Success)
            assertNotNull(database.downloadDao().getById("dl-active"))
            assertNotNull(database.installedModelDao().getById("inst-active"))
        }

    @Test
    fun `offline connectivity short-circuits HubApi and returns cached catalog including filtered empty pages`() =
        runTest {
            // Prime Room cache while online
            val initial = repository.getModelDetail("Qwen/Qwen2.5-3B-Instruct-GGUF")
            assertTrue(initial is AppResult.Success)
            val detail = (initial as AppResult.Success).data
            val initialFile = detail.fileGroups.first().files.first()
            val searchCountBeforeOffline = fakeHubApi.searchCalls
            val detailCountBeforeOffline = fakeHubApi.detailCalls

            // Switch offline
            fakeConnectivity.setOnline(false)

            val offlineSearch = repository.searchModels(ModelSearchQuery(search = "qwen"))
            assertTrue(offlineSearch is AppResult.Success)
            assertTrue((offlineSearch as AppResult.Success).data.fromCache)
            assertEquals(1, offlineSearch.data.items.size)
            assertEquals(searchCountBeforeOffline, fakeHubApi.searchCalls)

            // Even a filter with zero matches returns cached empty page instead of NetworkError when cache exists
            val filteredEmpty = repository.searchModels(
                ModelSearchQuery(search = "qwen", parameterSize = ParameterSizeFilter.OVER_8B),
            )
            assertTrue(filteredEmpty is AppResult.Success)
            assertTrue((filteredEmpty as AppResult.Success).data.fromCache)
            assertTrue(filteredEmpty.data.items.isEmpty())

            // Model detail forceRefresh short-circuits cleanly from cache with 0 HubApi calls
            val offlineDetail = repository.getModelDetail("Qwen/Qwen2.5-3B-Instruct-GGUF", forceRefresh = true)
            assertTrue(offlineDetail is AppResult.Success)
            assertEquals(detailCountBeforeOffline, fakeHubApi.detailCalls)

            // Header range inspection fails immediately without network call
            val headerCallsBefore = fakeHubApi.headerCalls
            val headerRes = repository.inspectGgufHeader(
                repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
                revision = detail.defaultRevision,
                filePath = initialFile.path,
            )
            assertTrue(headerRes is AppResult.Failure)
            assertTrue((headerRes as AppResult.Failure).error is AppError.NetworkError)
            assertEquals(headerCallsBefore, fakeHubApi.headerCalls)
        }

    @Test
    fun `clearCachedCatalog deletes unreferenced models while preserving installed models and active downloads`() =
        runTest {
            val cachedRepo = "Qwen/Qwen2.5-3B-Instruct-GGUF"
            val installedRepo = "bartowski/Llama-3.2-3B-Instruct-GGUF"

            // Insert cached-only model & file
            repository.getModelDetail(cachedRepo)
            // Insert installed model & download-referenced model
            database.modelDao().upsert(
                com.cairn.core.database.entity.ModelEntity(
                    id = installedRepo,
                    repoId = installedRepo,
                    author = "bartowski",
                    name = "Llama-3.2-3B-Instruct-GGUF",
                    license = "llama3",
                    gated = false,
                    pipelineTag = "text-generation",
                    architecture = "llama",
                    paramCount = 3_200_000_000L,
                    contextLength = 8192,
                    lastSynced = 1_000L,
                    downloads = 50_000L,
                    likes = 400L,
                    tagsJson = "[\"gguf\"]",
                    readmeMarkdown = null,
                    defaultRevision = "rev-llama",
                    etag = null,
                ),
            )
            database.modelDao().upsertFiles(
                listOf(
                    com.cairn.core.database.entity.ModelFileEntity(
                        id = "file-installed-1",
                        modelId = installedRepo,
                        revision = "rev-llama",
                        path = "llama-3.2-3b-q4_k_m.gguf",
                        sizeBytes = 2_000_000_000L,
                        sha256 = "deadbeef",
                        quantization = "Q4_K_M",
                        shardIndex = 0,
                        shardCount = 1,
                        format = "gguf",
                        compatLabel = "EXCELLENT",
                        fileGroupId = "grp-llama",
                        compatReason = "Fits comfortably",
                    ),
                ),
            )
            database.installedModelDao().upsert(
                com.cairn.core.database.entity.InstalledModelEntity(
                    id = "inst-keep",
                    modelId = installedRepo,
                    fileGroupId = "grp-llama",
                    localPath = "/tmp/llama.gguf",
                    installedAt = 100L,
                    verifiedAt = 200L,
                    status = "READY",
                    isDefault = true,
                ),
            )
            database.downloadDao().upsert(
                com.cairn.core.database.entity.DownloadEntity(
                    id = "dl-keep",
                    modelFileId = "file-installed-1",
                    state = "PAUSED",
                    bytesDownloaded = 64L,
                    bytesTotal = 2_000_000_000L,
                    etag = "\"etag\"",
                    tempPath = "/tmp/llama.part",
                    errorCode = null,
                    createdAt = 100L,
                    updatedAt = 200L,
                    repoId = installedRepo,
                    fileGroupId = "grp-llama",
                ),
            )

            val cleared = repository.clearCachedCatalog()
            assertTrue(cleared is AppResult.Success)
            assertEquals(null, database.modelDao().getById(cachedRepo))
            assertTrue(database.modelDao().getFilesForModel(cachedRepo).isEmpty())
            assertNotNull(database.modelDao().getById(installedRepo))
            assertNotNull(database.installedModelDao().getById("inst-keep"))
            assertNotNull(database.downloadDao().getById("dl-keep"))
        }

    private class FakeHubApi : HubApi {
        var failNetwork: Boolean = false
        var searchCalls: Int = 0
        var detailCalls: Int = 0
        var headerCalls: Int = 0

        private val sampleModel = HubModelSummaryDto(
            id = "Qwen/Qwen2.5-3B-Instruct-GGUF",
            author = "Qwen",
            sha = "rev-sha-123",
            downloads = 95_000L,
            likes = 1_200L,
            gated = JsonPrimitive(false),
            pipelineTag = "text-generation",
            tags = listOf("gguf", "license:apache-2.0"),
            gguf = buildJsonObject {
                put("architecture", JsonPrimitive("qwen2"))
                put("context_length", JsonPrimitive(32768))
                put("total", JsonPrimitive(3_090_000_000L))
            },
        )

        override suspend fun searchGgufModels(
            search: String,
            sort: ModelSort,
            limit: Int,
            cursorUrl: String?,
        ): AppResult<HubPageResponse> {
            searchCalls++
            return if (failNetwork) {
                AppResult.Failure(AppError.NetworkError("Offline"))
            } else {
                AppResult.Success(HubPageResponse(models = listOf(sampleModel), nextCursorUrl = null, etag = "\"e1\""))
            }
        }

        override suspend fun getModelDetail(repoId: String, ifNoneMatch: String?): AppResult<HubModelDetailResponse> {
            detailCalls++
            return if (failNetwork) {
                AppResult.Failure(AppError.NetworkError("Offline"))
            } else {
                AppResult.Success(HubModelDetailResponse(model = sampleModel, etag = "\"e2\""))
            }
        }

        override suspend fun getRepoTree(repoId: String, revision: String): AppResult<List<HubTreeEntryDto>> =
            AppResult.Success(
                listOf(
                    HubTreeEntryDto(
                        type = "file",
                        path = "qwen2.5-3b-instruct-q4_k_m.gguf",
                        size = 2_000_000_000L,
                        lfs = HubLfsDto(oid = "sha256abc", size = 2_000_000_000L),
                    ),
                    HubTreeEntryDto(type = "file", path = "README.md", size = 1024L),
                ),
            )

        override suspend fun getReadmeMarkdown(repoId: String, revision: String): AppResult<String?> =
            AppResult.Success("# Qwen 2.5\nRuns great locally on Android.")

        override suspend fun fetchGgufHeaderRange(
            repoId: String,
            revision: String,
            filePath: String,
            maxBytes: Int,
        ): AppResult<ByteArray> {
            headerCalls++
            return AppResult.Failure(AppError.NetworkError("Not needed"))
        }

        override suspend fun downloadFile(
            repoId: String,
            revision: String,
            filePath: String,
            rangeStartBytes: Long,
            ifMatchEtag: String?,
            writer: com.cairn.core.network.hub.HubDownloadWriter,
        ): AppResult<com.cairn.core.network.hub.HubFileDownloadOutcome> =
            AppResult.Failure(AppError.NetworkError("Not needed"))

        override suspend fun whoAmI(token: Redacted<String>): AppResult<HubWhoAmIDto> =
            AppResult.Success(HubWhoAmIDto(name = "cairn-user"))
    }

    private class FakeConnectivityRepository : ConnectivityRepository {
        private val statusFlow = MutableStateFlow(NetworkStatus(isOnline = true, isWifi = true, isAirplaneMode = false))

        fun setOnline(online: Boolean) {
            statusFlow.value = NetworkStatus(isOnline = online, isWifi = online, isAirplaneMode = !online)
        }

        override fun observeNetworkStatus(): Flow<NetworkStatus> = statusFlow

        override fun currentNetworkStatus(): NetworkStatus = statusFlow.value
    }

    private class FakeDeviceProfileRepository : DeviceProfileRepository {
        private val profile = DeviceProfile(
            manufacturer = "Google",
            modelName = "Pixel 9",
            socModel = "Tensor G4",
            androidVersion = "15",
            sdkInt = 35,
            totalRamBytes = 12L * 1024 * 1024 * 1024,
            availableRamBytes = 7L * 1024 * 1024 * 1024,
            lowMemory = false,
            totalStorageBytes = 128L * 1024 * 1024 * 1024,
            freeStorageBytes = 64L * 1024 * 1024 * 1024,
            supportedAbis = listOf("arm64-v8a"),
            supportsArm64 = true,
            cpuFeatures = CpuFeatures(true, true, true, true, 8, "aarch64", true),
            backends = BackendAvailability(true, true, "1.3", false, false),
            thermalLevel = ThermalLevel.NONE,
            tier = DeviceTier.HIGH,
            probeStatus = DeviceProbeStatus.COMPLETE,
            capturedAtMillis = 1_700_000_000_000L,
        )

        override fun observeDeviceProfile(): Flow<DeviceProfile?> = MutableStateFlow(profile)
        override suspend fun analyzeDevice(forceRefresh: Boolean): AppResult<DeviceProfile> = AppResult.Success(profile)
    }
}
