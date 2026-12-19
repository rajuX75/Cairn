package com.cairn.data.downloads

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cairn.core.common.Redacted
import com.cairn.core.database.CairnDatabase
import com.cairn.core.network.auth.HuggingFaceTokenStore
import com.cairn.core.network.hub.OkHttpHubApi
import com.cairn.core.storage.CairnStorageManager
import com.cairn.domain.catalog.GgufFileGrouper
import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.CompatibilityAssessment
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.EnqueueDownloadRequest
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.LicenseCategory
import com.cairn.domain.model.LicenseNotice
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.ModelFileItem
import com.cairn.domain.model.ModelSummary
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.TokenStatus
import com.cairn.domain.model.UserSettings
import com.cairn.domain.repository.ModelCatalogRepository
import com.cairn.domain.repository.SettingsRepository
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DownloadFlowIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: CairnDatabase
    private lateinit var server: MockWebServer
    private lateinit var storageManager: CairnStorageManager
    private lateinit var fakeScheduler: FakeWorkScheduler
    private lateinit var fakeSettings: FakeSettingsRepo
    private lateinit var downloadRepository: DownloadRepositoryImpl
    private lateinit var libraryRepository: LibraryRepositoryImpl
    private lateinit var storageRepository: StorageRepositoryImpl
    private lateinit var executionEngine: DownloadExecutionEngine
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.filesDir.mkdirs()
        // Provide realistic free space (32 GiB) for StatFs under Robolectric.
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 16_000_000, 8_000_000, 8_000_000)

        storageManager = CairnStorageManager(
            context = context,
            headerParser = GgufHeaderMetadataParser(),
            fileGrouper = GgufFileGrouper(),
        )
        storageManager.downloadsRootDir.deleteRecursively()
        storageManager.modelsRootDir.deleteRecursively()

        db = Room.inMemoryDatabaseBuilder(context, CairnDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        server = MockWebServer()
        server.start()

        val testClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

        val hubApi = OkHttpHubApi(
            client = testClient,
            json = json,
            tokenStore = FakeTokenStore(),
            ioDispatcher = Dispatchers.IO,
            baseUrl = server.url("/").toString().removeSuffix("/"),
            downloadClient = testClient,
        )

        fakeScheduler = FakeWorkScheduler()
        fakeSettings = FakeSettingsRepo()

        executionEngine = DownloadExecutionEngine(
            downloadDao = db.downloadDao(),
            installedModelDao = db.installedModelDao(),
            modelDao = db.modelDao(),
            hubApi = hubApi,
            storageManager = storageManager,
            json = json,
            ioDispatcher = Dispatchers.IO,
        )

        downloadRepository = DownloadRepositoryImpl(
            downloadDao = db.downloadDao(),
            installedModelDao = db.installedModelDao(),
            modelDao = db.modelDao(),
            settingsRepository = fakeSettings,
            storageManager = storageManager,
            workScheduler = fakeScheduler,
            json = json,
            ioDispatcher = Dispatchers.IO,
        )

        libraryRepository = LibraryRepositoryImpl(
            installedModelDao = db.installedModelDao(),
            modelDao = db.modelDao(),
            downloadDao = db.downloadDao(),
            modelCatalogRepository = UnusedCatalogRepo,
            downloadRepository = downloadRepository,
            settingsRepository = fakeSettings,
            storageManager = storageManager,
            workScheduler = fakeScheduler,
            json = json,
            ioDispatcher = Dispatchers.IO,
        )

        storageRepository = StorageRepositoryImpl(
            installedModelDao = db.installedModelDao(),
            downloadDao = db.downloadDao(),
            storageManager = storageManager,
            json = json,
            ioDispatcher = Dispatchers.IO,
        )
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
        storageManager.downloadsRootDir.deleteRecursively()
        storageManager.modelsRootDir.deleteRecursively()
        ShadowStatFs.reset()
    }

    @Test
    fun `resumable 206 download verifies sha256 and gguf header and installs atomically`() = runTest {
        val fullPayload = validGgufBytes(extraBodyBytes = 1024)
        val expectedSha = sha256Hex(fullPayload)
        val request = buildEnqueueRequest(
            repoId = "bartowski/Tiny-GGUF",
            filePath = "tiny-Q4_K_M.gguf",
            sizeBytes = fullPayload.size.toLong(),
            sha256 = expectedSha,
        )

        val enqueued = downloadRepository.enqueueGroupDownload(request)
        assertTrue(enqueued is AppResult.Success)
        val group = (enqueued as AppResult.Success).data
        assertEquals(listOf(group.groupId to true), fakeScheduler.enqueued)

        // Pre-seed partial file with first 24 bytes to exercise HTTP 206 resume.
        val taskEntity = db.downloadDao().getByGroupId(group.groupId).single()
        val partFile = File(requireNotNull(taskEntity.tempPath))
        partFile.parentFile?.mkdirs()
        partFile.writeBytes(fullPayload.copyOfRange(0, 24))

        val remainder = fullPayload.copyOfRange(24, fullPayload.size)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("ETag", "\"etag-1\"")
                .setHeader("Content-Range", "bytes 24-${fullPayload.size - 1}/${fullPayload.size}")
                .setBody(Buffer().write(remainder)),
        )

        val outcome = executionEngine.executeGroup(group.groupId)
        assertEquals(GroupExecutionOutcome.COMPLETED, outcome)

        val recordedReq = server.takeRequest()
        assertEquals("bytes=24-", recordedReq.getHeader("Range"))

        assertFalse(partFile.exists())
        val installed = libraryRepository.observeInstalledModels().first()
        assertEquals(1, installed.size)
        val model = installed.single()
        assertTrue(model.isDefault)
        assertTrue(model.sha256Verified)
        assertFalse(model.isLocalImport)
        assertEquals(InstalledModelStatus.READY, model.status)
        assertTrue(File(model.localPath).exists())
    }

    @Test
    fun `server ignoring Range falls back to full 200 download and marks rangeSupported false`() = runTest {
        val fullPayload = validGgufBytes(extraBodyBytes = 512)
        val expectedSha = sha256Hex(fullPayload)
        val request = buildEnqueueRequest(
            repoId = "bartowski/NoRange-GGUF",
            filePath = "norange-Q4_K_M.gguf",
            sizeBytes = fullPayload.size.toLong(),
            sha256 = expectedSha,
        )

        val group = (downloadRepository.enqueueGroupDownload(request) as AppResult.Success).data
        val task = db.downloadDao().getByGroupId(group.groupId).single()
        File(requireNotNull(task.tempPath)).apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Accept-Ranges", "none")
                .setBody(Buffer().write(fullPayload)),
        )

        val outcome = executionEngine.executeGroup(group.groupId)
        assertEquals(GroupExecutionOutcome.COMPLETED, outcome)

        val after = db.downloadDao().getById(task.id)!!
        assertEquals(DownloadState.COMPLETED.name, after.state)
        assertFalse(after.rangeSupported)
        assertEquals(fullPayload.size.toLong(), after.bytesTotal)
    }

    @Test
    fun `checksum mismatch deletes part file and fails as CORRUPT without installing`() = runTest {
        val payload = validGgufBytes(extraBodyBytes = 256)
        val request = buildEnqueueRequest(
            repoId = "bartowski/Corrupt-GGUF",
            filePath = "bad-Q4_K_M.gguf",
            sizeBytes = payload.size.toLong(),
            sha256 = "0".repeat(64),
        )
        val group = (downloadRepository.enqueueGroupDownload(request) as AppResult.Success).data
        val task = db.downloadDao().getByGroupId(group.groupId).single()

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val outcome = executionEngine.executeGroup(group.groupId)
        assertEquals(GroupExecutionOutcome.FAILED, outcome)

        val failed = db.downloadDao().getById(task.id)!!
        assertEquals(DownloadState.FAILED.name, failed.state)
        assertEquals("CORRUPT", failed.errorCode)
        assertFalse(File(storageManager.partFileForDownload(task.id).absolutePath).exists())
        assertTrue(libraryRepository.observeInstalledModels().first().isEmpty())
    }

    @Test
    fun `multi-shard download installs only after all shards verify and retry finishes failed shard`() = runTest {
        val shard1 = validGgufBytes(extraBodyBytes = 128)
        val shard2 = validGgufBytes(extraBodyBytes = 128)
        val repoId = "bartowski/Sharded-GGUF"
        val rev = "abc123def456"
        val groupId = "$repoId::$rev::sharded"
        val files = listOf(
            ModelFileItem(
                id = "$groupId::1",
                revision = rev,
                path = "sharded-00001-of-00002.gguf",
                sizeBytes = shard1.size.toLong(),
                sha256 = sha256Hex(shard1),
                quantization = "Q4_K_M",
                shardIndex = 1,
                shardCount = 2,
                format = "gguf",
                groupId = groupId,
            ),
            ModelFileItem(
                id = "$groupId::2",
                revision = rev,
                path = "sharded-00002-of-00002.gguf",
                sizeBytes = shard2.size.toLong(),
                sha256 = sha256Hex(shard2),
                quantization = "Q4_K_M",
                shardIndex = 2,
                shardCount = 2,
                format = "gguf",
                groupId = groupId,
            ),
        )
        val request = buildEnqueueRequestFromFiles(repoId, rev, groupId, files)
        val group = (downloadRepository.enqueueGroupDownload(request) as AppResult.Success).data

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(shard1)))
        server.enqueue(MockResponse().setResponseCode(404))

        val firstRun = executionEngine.executeGroup(group.groupId)
        assertEquals(GroupExecutionOutcome.RETRY_LATER, firstRun)
        val shardStates = db.downloadDao().getByGroupId(group.groupId).sortedBy { it.shardIndex }
        assertEquals(DownloadState.COMPLETED.name, shardStates[0].state)
        assertEquals(DownloadState.FAILED.name, shardStates[1].state)
        assertTrue(libraryRepository.observeInstalledModels().first().isEmpty())

        assertTrue(downloadRepository.retryGroup(group.groupId) is AppResult.Success)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(shard2)))
        val secondRun = executionEngine.executeGroup(group.groupId)
        assertEquals(GroupExecutionOutcome.COMPLETED, secondRun)

        val installed = libraryRepository.observeInstalledModels().first().single()
        assertEquals(2, installed.shardCount)
        assertEquals(2, installed.shardPaths.size)
        assertTrue(installed.shardPaths.all { File(it).exists() })
    }

    @Test
    fun `insufficient storage preflight and duplicate download guard trigger typed errors`() = runTest {
        val hugeRequest = buildEnqueueRequest(
            repoId = "bartowski/Huge-GGUF",
            filePath = "huge.gguf",
            sizeBytes = Long.MAX_VALUE / 4,
            sha256 = null,
        )
        val storageFailure = downloadRepository.enqueueGroupDownload(hugeRequest)
        assertTrue(storageFailure is AppResult.Failure)
        assertTrue((storageFailure as AppResult.Failure).error is AppError.InsufficientStorage)

        val small = validGgufBytes(extraBodyBytes = 64)
        val validReq = buildEnqueueRequest(
            repoId = "bartowski/Small-GGUF",
            filePath = "small-Q4_K_M.gguf",
            sizeBytes = small.size.toLong(),
            sha256 = sha256Hex(small),
        )
        assertTrue(downloadRepository.enqueueGroupDownload(validReq) is AppResult.Success)
        val dup = downloadRepository.enqueueGroupDownload(validReq)
        assertTrue(dup is AppResult.Failure)
        assertTrue((dup as AppResult.Failure).error is AppError.DuplicateDownload)
    }

    @Test
    fun `local SAF GGUF import marks unverified source verifies and cleans up on delete`() = runTest {
        val source = File(context.cacheDir, "local-q4_k_m.gguf").apply {
            writeBytes(validGgufBytes(extraBodyBytes = 64))
        }
        try {
            val importedResult = libraryRepository.importLocalGguf(
                uriString = Uri.fromFile(source).toString(),
                displayName = "local-q4_k_m.gguf",
            )
            assertTrue(importedResult is AppResult.Success)
            val imported = (importedResult as AppResult.Success).data
            assertTrue(imported.isLocalImport)
            assertFalse(imported.sha256Verified)
            assertTrue(imported.isDefault)
            assertEquals("Q4_K_M", imported.quantization)

            val verifyOk = libraryRepository.verifyInstalledModel(imported.id)
            assertTrue(verifyOk is AppResult.Success)
            assertFalse((verifyOk as AppResult.Success).data.sha256Verified)

            // Corrupt installed local file -> verify fails and marks CORRUPT
            File(imported.localPath).writeBytes(byteArrayOf(0, 1, 2, 3))
            val verifyBad = libraryRepository.verifyInstalledModel(imported.id)
            assertTrue(verifyBad is AppResult.Failure)
            val afterBad = libraryRepository.observeInstalledModels().first().single()
            assertEquals(InstalledModelStatus.CORRUPT, afterBad.status)

            // Delete removes both DB row and managed file
            assertTrue(libraryRepository.deleteInstalledModel(imported.id) is AppResult.Success)
            assertTrue(libraryRepository.observeInstalledModels().first().isEmpty())
            assertFalse(File(imported.localPath).exists())
        } finally {
            source.delete()
        }
    }

    @Test
    fun `orphan cleanup removes stray part files while preserving paused transfer`() = runTest {
        val payload = validGgufBytes(extraBodyBytes = 128)
        val req = buildEnqueueRequest(
            repoId = "bartowski/Paused-GGUF",
            filePath = "paused.gguf",
            sizeBytes = payload.size.toLong(),
            sha256 = sha256Hex(payload),
        )
        val group = (downloadRepository.enqueueGroupDownload(req) as AppResult.Success).data
        val task = db.downloadDao().getByGroupId(group.groupId).single()
        val activePart = File(requireNotNull(task.tempPath)).apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(40))
        }
        assertTrue(downloadRepository.pauseGroup(group.groupId) is AppResult.Success)

        val orphan = File(storageManager.downloadsRootDir, "stray_orphan.part").apply {
            writeBytes(ByteArray(100))
        }

        val breakdownBefore = storageRepository.observeStorageBreakdown().first()
        assertEquals(1, breakdownBefore.orphanedPartFilesCount)
        assertEquals(100L, breakdownBefore.orphanedPartBytes)
        assertEquals(40L, breakdownBefore.activeDownloadCacheBytes)

        val cleaned = storageRepository.cleanOrphanedPartFiles()
        assertTrue(cleaned is AppResult.Success)
        assertEquals(100L, (cleaned as AppResult.Success).data)
        assertFalse(orphan.exists())
        assertTrue(activePart.exists())
    }

    private fun buildEnqueueRequest(
        repoId: String,
        filePath: String,
        sizeBytes: Long,
        sha256: String?,
    ): EnqueueDownloadRequest {
        val rev = "rev123456"
        val groupId = "$repoId::$rev::${filePath.substringBeforeLast('.')}"
        val file = ModelFileItem(
            id = "$groupId::1",
            revision = rev,
            path = filePath,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            quantization = "Q4_K_M",
            shardIndex = 1,
            shardCount = 1,
            format = "gguf",
            groupId = groupId,
        )
        return buildEnqueueRequestFromFiles(repoId, rev, groupId, listOf(file))
    }

    private fun buildEnqueueRequestFromFiles(
        repoId: String,
        revision: String,
        groupId: String,
        files: List<ModelFileItem>,
    ): EnqueueDownloadRequest {
        val totalBytes = files.sumOf { file -> file.sizeBytes }
        val group = GgufFileGroup(
            groupId = groupId,
            displayName = files.first().path,
            quantization = files.first().quantization,
            files = files,
            totalSizeBytes = totalBytes,
            shardCount = files.size,
            isComplete = true,
            compatibility = CompatibilityAssessment(
                label = CompatibilityLabel.EXCELLENT,
                estimatedRamBytes = 128_000_000L,
                estimatedKvCacheBytes = 16_000_000L,
                requiredStorageBytes = totalBytes,
                targetContextLength = 4096,
                reasons = listOf("Fits comfortably"),
            ),
            isRecommended = true,
        )
        val detail = ModelDetail(
            summary = ModelSummary(
                repoId = repoId,
                author = repoId.substringBefore('/'),
                name = repoId.substringAfter('/'),
                downloads = 100L,
                likes = 10L,
                lastModified = null,
                gated = false,
                license = "apache-2.0",
                pipelineTag = "text-generation",
                tags = listOf("gguf"),
                estimatedParamCount = 1_000_000_000L,
            ),
            defaultRevision = revision,
            architecture = "llama",
            contextLength = 4096,
            licenseNotice = LicenseNotice(
                identifier = "apache-2.0",
                displayName = "Apache 2.0",
                category = LicenseCategory.PERMISSIVE,
                summary = "Permissive license",
            ),
            fileGroups = listOf(group),
            excludedFileCount = 0,
            recommendedGroupId = group.groupId,
            readmeBlocks = emptyList(),
            readmeTruncated = false,
            gatedAccessRequired = false,
            fromCache = false,
            syncedAtMillis = null,
        )
        return EnqueueDownloadRequest(
            detail = detail,
            group = group,
            licenseAcknowledged = true,
            lowCompatAcknowledged = true,
        )
    }

    private fun validGgufBytes(extraBodyBytes: Int): ByteArray {
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.put(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
        header.putInt(3)
        header.putLong(0L)
        header.putLong(0L)
        val extra = ByteArray(extraBodyBytes) { idx -> (idx % 127).toByte() }
        return header.array() + extra
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeWorkScheduler : DownloadWorkScheduler {
        val enqueued = mutableListOf<Pair<String, Boolean>>()
        val cancelled = mutableListOf<String>()

        override fun enqueueGroup(groupId: String, requiresWifi: Boolean) {
            enqueued += groupId to requiresWifi
        }

        override fun cancelGroup(groupId: String) {
            cancelled += groupId
        }
    }

    private class FakeSettingsRepo : SettingsRepository {
        private val flow = MutableStateFlow(UserSettings(wifiOnlyDownloads = true))
        override fun observeSettings(): Flow<UserSettings> = flow
        override suspend fun setThemeMode(themeMode: ThemeMode) {}
        override suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
            flow.value = flow.value.copy(wifiOnlyDownloads = wifiOnly)
        }
        override suspend fun setOnboardingCompleted(completed: Boolean) {}
        override suspend fun setIdleUnloadMinutes(minutes: Int) {}
        override suspend fun setDynamicColorEnabled(enabled: Boolean) {}
        override suspend fun setBatterySaverThrottle(enabled: Boolean) {}
    }

    private class FakeTokenStore : HuggingFaceTokenStore {
        override fun observeTokenStatus(): Flow<TokenStatus> = MutableStateFlow(TokenStatus(isConfigured = false))
        override fun readToken(): Redacted<String>? = null
        override fun writeToken(token: Redacted<String>, username: String?, verifiedAtMillis: Long) {}
        override fun clearToken() {}
    }

    private object UnusedCatalogRepo : ModelCatalogRepository {
        override suspend fun searchModels(query: com.cairn.domain.model.ModelSearchQuery) =
            AppResult.Failure(AppError.NetworkError("Unused"))
        override suspend fun getModelDetail(repoId: String, forceRefresh: Boolean) =
            AppResult.Failure(AppError.NetworkError("Unused"))
        override suspend fun inspectGgufHeader(repoId: String, revision: String, filePath: String) =
            AppResult.Failure(AppError.NetworkError("Unused"))
        override suspend fun clearCachedCatalog() = AppResult.Success(Unit)
    }
}
