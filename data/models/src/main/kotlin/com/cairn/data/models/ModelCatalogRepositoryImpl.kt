package com.cairn.data.models

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.ModelDao
import com.cairn.core.database.entity.ModelEntity
import com.cairn.core.database.entity.ModelFileEntity
import com.cairn.core.network.dto.HubModelSummaryDto
import com.cairn.core.network.hub.HubApi
import com.cairn.domain.catalog.GgufFileGrouper
import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.catalog.LicenseClassifier
import com.cairn.domain.catalog.MarkdownSanitizer
import com.cairn.domain.catalog.RawRepoFile
import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.CompatibilityFilter
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.ModelSearchQuery
import com.cairn.domain.model.ModelSort
import com.cairn.domain.model.ModelSummary
import com.cairn.domain.model.PagedModels
import com.cairn.domain.model.ParameterSizeFilter
import com.cairn.domain.repository.ConnectivityRepository
import com.cairn.domain.repository.DeviceProfileRepository
import com.cairn.domain.repository.ModelCatalogRepository
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
@Suppress("TooManyFunctions")
class ModelCatalogRepositoryImpl @Inject constructor(
    private val hubApi: HubApi,
    private val modelDao: ModelDao,
    private val deviceProfileRepository: DeviceProfileRepository,
    private val connectivityRepository: ConnectivityRepository,
    private val fileGrouper: GgufFileGrouper,
    private val headerParser: GgufHeaderMetadataParser,
    private val compatibilityEvaluator: CompatibilityEvaluator,
    private val markdownSanitizer: MarkdownSanitizer,
    private val licenseClassifier: LicenseClassifier,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ModelCatalogRepository {

    override suspend fun searchModels(query: ModelSearchQuery): AppResult<PagedModels> = withContext(ioDispatcher) {
        val device = currentDeviceProfile()
        if (!connectivityRepository.currentNetworkStatus().isOnline) {
            return@withContext searchCachedFallback(
                query = query,
                device = device,
                fallbackError = AppError.NetworkError("Offline: reconnect to browse Hugging Face."),
            )
        }
        when (
            val remote = hubApi.searchGgufModels(
                search = query.search,
                sort = query.sort,
                limit = query.limit,
                cursorUrl = query.cursorUrl,
            )
        ) {
            is AppResult.Success -> {
                val now = System.currentTimeMillis()
                val entities = remote.data.models.mapNotNull { dto -> dtoToEntity(dto, now) }
                if (entities.isNotEmpty()) {
                    modelDao.upsertAll(entities)
                }
                val summaries = entities.map { entity -> entityToSummary(entity, device) }
                val filtered = applyLocalFilters(summaries, query)
                AppResult.Success(
                    PagedModels(
                        items = filtered,
                        nextCursorUrl = remote.data.nextCursorUrl,
                        fromCache = false,
                        syncedAtMillis = now,
                    ),
                )
            }
            is AppResult.Failure -> searchCachedFallback(query = query, device = device, fallbackError = remote.error)
        }
    }

    private suspend fun searchCachedFallback(
        query: ModelSearchQuery,
        device: DeviceProfile?,
        fallbackError: AppError,
    ): AppResult<PagedModels> {
        if (query.cursorUrl != null || modelDao.countCached() == 0) {
            return AppResult.Failure(fallbackError)
        }
        val cached = modelDao.searchCached(query = query.search.trim(), limit = query.limit * 2)
        val sorted = sortCachedEntities(cached, query.sort)
        val summaries = sorted.map { entity -> entityToSummary(entity, device) }
        val filtered = applyLocalFilters(summaries, query)
        return AppResult.Success(
            PagedModels(
                items = filtered,
                nextCursorUrl = null,
                fromCache = true,
                syncedAtMillis = cached.maxOfOrNull { it.lastSynced },
            ),
        )
    }

    override suspend fun getModelDetail(repoId: String, forceRefresh: Boolean): AppResult<ModelDetail> =
        withContext(ioDispatcher) {
            val device = currentDeviceProfile()
            val cachedEntity = modelDao.getByRepoId(repoId)
            val cachedFiles = if (cachedEntity != null) modelDao.getFilesForModel(cachedEntity.id) else emptyList()
            if (!connectivityRepository.currentNetworkStatus().isOnline) {
                return@withContext cachedFallbackOrError(
                    cachedEntity = cachedEntity,
                    cachedFiles = cachedFiles,
                    device = device,
                    error = AppError.NetworkError("Offline: reconnect to load model details from Hugging Face."),
                )
            }
            val ifNoneMatch = if (forceRefresh) null else cachedEntity?.etag

            when (val detailResult = hubApi.getModelDetail(repoId = repoId, ifNoneMatch = ifNoneMatch)) {
                is AppResult.Success -> handleRemoteModelDetail(
                    repoId = repoId,
                    response = detailResult.data,
                    cachedEntity = cachedEntity,
                    cachedFiles = cachedFiles,
                    device = device,
                )
                is AppResult.Failure -> {
                    if (detailResult.error is AppError.Gated && cachedEntity == null) {
                        detailResult
                    } else {
                        cachedFallbackOrError(cachedEntity, cachedFiles, device, detailResult.error)
                    }
                }
            }
        }

    private suspend fun handleRemoteModelDetail(
        repoId: String,
        response: com.cairn.core.network.hub.HubModelDetailResponse,
        cachedEntity: ModelEntity?,
        cachedFiles: List<ModelFileEntity>,
        device: DeviceProfile?,
    ): AppResult<ModelDetail> {
        if (response.notModified && cachedEntity != null && cachedFiles.isNotEmpty()) {
            return AppResult.Success(buildDetailFromCache(cachedEntity, cachedFiles, device, fromCache = true))
        }
        val dto = response.model ?: return cachedFallbackOrError(
            cachedEntity,
            cachedFiles,
            device,
            AppError.NetworkError("Empty model detail response"),
        )

        val now = System.currentTimeMillis()
        val revision = dto.sha?.takeIf { it.isNotBlank() } ?: cachedEntity?.defaultRevision ?: DEFAULT_REVISION
        val (rawFiles, gatedTreeBlocked) = fetchRawRepoFiles(repoId, revision, dto)
        val readmeMarkdown = when (val readme = hubApi.getReadmeMarkdown(repoId, revision)) {
            is AppResult.Success -> readme.data ?: cachedEntity?.readmeMarkdown
            is AppResult.Failure -> cachedEntity?.readmeMarkdown
        }

        val grouped = fileGrouper.groupFiles(repoId = repoId, revision = revision, rawFiles = rawFiles)
        val baseEntity = dtoToEntity(
            dto = dto,
            syncedAtMillis = now,
            readmeMarkdown = readmeMarkdown,
            defaultRevision = revision,
            etag = response.etag,
        ) ?: return AppResult.Failure(AppError.InvalidModelFile("Missing repository id"))

        val evaluatedGroups = evaluateFileGroups(
            groups = grouped.groups,
            device = device,
            architecture = baseEntity.architecture,
            paramCount = baseEntity.paramCount,
            contextLength = baseEntity.contextLength,
        )
        persistModelAndFiles(baseEntity, evaluatedGroups)

        return AppResult.Success(
            assembleModelDetail(
                entity = baseEntity,
                groups = evaluatedGroups,
                excludedFileCount = grouped.excludedCount,
                device = device,
                gatedAccessRequired = baseEntity.gated || gatedTreeBlocked,
                fromCache = false,
            ),
        )
    }

    private suspend fun fetchRawRepoFiles(
        repoId: String,
        revision: String,
        dto: HubModelSummaryDto,
    ): Pair<List<RawRepoFile>, Boolean> = when (val treeResult = hubApi.getRepoTree(repoId, revision)) {
        is AppResult.Success ->
            treeResult.data
                .filter { it.type == null || it.type == "file" }
                .mapNotNull { entry ->
                    entry.path?.let { path ->
                        RawRepoFile(path = path, sizeBytes = entry.effectiveSize, sha256 = entry.effectiveSha256)
                    }
                } to false
        is AppResult.Failure -> {
            val fallback = dto.siblings.mapNotNull { sibling ->
                sibling.rfilename?.let { path ->
                    RawRepoFile(
                        path = path,
                        sizeBytes = sibling.lfs?.size ?: sibling.size ?: 0L,
                        sha256 = sibling.lfs?.oid ?: sibling.lfs?.sha256,
                    )
                }
            }
            fallback to (treeResult.error is AppError.Gated)
        }
    }

    private suspend fun persistModelAndFiles(baseEntity: ModelEntity, evaluatedGroups: List<GgufFileGroup>) {
        modelDao.upsert(baseEntity)
        val fileEntities = evaluatedGroups.flatMap { group ->
            group.files.map { file ->
                ModelFileEntity(
                    id = file.id,
                    modelId = baseEntity.id,
                    revision = file.revision,
                    path = file.path,
                    sizeBytes = file.sizeBytes,
                    sha256 = file.sha256,
                    quantization = file.quantization,
                    shardIndex = file.shardIndex,
                    shardCount = file.shardCount,
                    format = file.format,
                    compatLabel = group.compatibility?.label?.name,
                    fileGroupId = group.groupId,
                    compatReason = group.compatibility?.reasons?.firstOrNull(),
                )
            }
        }
        if (fileEntities.isNotEmpty()) {
            modelDao.upsertFiles(fileEntities)
            modelDao.deleteStaleUnusedFiles(
                modelId = baseEntity.id,
                keepIds = fileEntities.map { it.id },
            )
        }
    }

    override suspend fun inspectGgufHeader(
        repoId: String,
        revision: String,
        filePath: String,
    ): AppResult<GgufHeaderInfo> = withContext(ioDispatcher) {
        if (!connectivityRepository.currentNetworkStatus().isOnline) {
            return@withContext AppResult.Failure(
                AppError.NetworkError("Offline: GGUF header inspection requires an internet connection."),
            )
        }
        val rangeResult = hubApi.fetchGgufHeaderRange(
            repoId = repoId,
            revision = revision,
            filePath = filePath,
        )
        when (rangeResult) {
            is AppResult.Success -> {
                val parsed = headerParser.parse(rangeResult.data)
                if (parsed != null) {
                    AppResult.Success(parsed)
                } else {
                    AppResult.Failure(
                        AppError.InvalidModelFile(
                            reason = "Could not decode GGUF header metadata from first 64 KB.",
                        ),
                    )
                }
            }
            is AppResult.Failure -> rangeResult
        }
    }

    override suspend fun clearCachedCatalog(): AppResult<Unit> = withContext(ioDispatcher) {
        modelDao.clearUnreferencedCatalog()
        AppResult.Success(Unit)
    }

    private suspend fun currentDeviceProfile(): DeviceProfile? {
        val cached = deviceProfileRepository.observeDeviceProfile().firstOrNull()
        if (cached != null) return cached
        return when (val fresh = deviceProfileRepository.analyzeDevice(forceRefresh = false)) {
            is AppResult.Success -> fresh.data
            is AppResult.Failure -> null
        }
    }

    private fun cachedFallbackOrError(
        cachedEntity: ModelEntity?,
        cachedFiles: List<ModelFileEntity>,
        device: DeviceProfile?,
        error: AppError,
    ): AppResult<ModelDetail> = if (cachedEntity != null) {
        AppResult.Success(buildDetailFromCache(cachedEntity, cachedFiles, device, fromCache = true))
    } else {
        AppResult.Failure(error)
    }

    private fun buildDetailFromCache(
        entity: ModelEntity,
        cachedFiles: List<ModelFileEntity>,
        device: DeviceProfile?,
        fromCache: Boolean,
    ): ModelDetail {
        val revision = entity.defaultRevision ?: cachedFiles.firstOrNull()?.revision ?: DEFAULT_REVISION
        val rawFiles = cachedFiles.map { f ->
            RawRepoFile(path = f.path, sizeBytes = f.sizeBytes, sha256 = f.sha256)
        }
        val grouped = fileGrouper.groupFiles(repoId = entity.repoId, revision = revision, rawFiles = rawFiles)
        val evaluated = evaluateFileGroups(
            groups = grouped.groups,
            device = device,
            architecture = entity.architecture,
            paramCount = entity.paramCount,
            contextLength = entity.contextLength,
        )
        return assembleModelDetail(
            entity = entity,
            groups = evaluated,
            excludedFileCount = grouped.excludedCount,
            device = device,
            gatedAccessRequired = entity.gated,
            fromCache = fromCache,
        )
    }

    private fun evaluateFileGroups(
        groups: List<GgufFileGroup>,
        device: DeviceProfile?,
        architecture: String?,
        paramCount: Long?,
        contextLength: Int?,
    ): List<GgufFileGroup> {
        val withCompat = groups.map { group ->
            val assessment = device?.let { profile ->
                compatibilityEvaluator.evaluate(
                    device = profile,
                    fileGroup = group,
                    architecture = architecture,
                    paramCount = paramCount,
                    modelContextLength = contextLength,
                )
            }
            group.copy(compatibility = assessment)
        }
        val recommendedId = compatibilityEvaluator.pickRecommendedGroupId(withCompat)
        return withCompat
            .map { group -> group.copy(isRecommended = group.groupId == recommendedId) }
            .sortedWith(
                compareBy<GgufFileGroup>(
                    { !it.isRecommended },
                    { CompatibilityEvaluator.rankOf(it.compatibility?.label) },
                    { !it.isComplete },
                    { CompatibilityEvaluator.quantRankOf(it.quantization) },
                    { it.totalSizeBytes },
                ),
            )
    }

    private fun assembleModelDetail(
        entity: ModelEntity,
        groups: List<GgufFileGroup>,
        excludedFileCount: Int,
        device: DeviceProfile?,
        gatedAccessRequired: Boolean,
        fromCache: Boolean,
    ): ModelDetail {
        val tags = decodeTags(entity.tagsJson)
        val recommended = groups.firstOrNull { it.isRecommended }
        val summary = entityToSummary(entity, device).copy(
            bestCompatibility = recommended?.compatibility?.label
                ?: groups.firstNotNullOfOrNull { it.compatibility?.label }
                ?: entityToSummary(entity, device).bestCompatibility,
            recommendedQuantization = recommended?.quantization,
            recommendedSizeBytes = recommended?.totalSizeBytes,
        )
        val sanitized = markdownSanitizer.sanitize(entity.readmeMarkdown)
        val licenseNotice = licenseClassifier.classify(entity.license, tags)
        return ModelDetail(
            summary = summary,
            defaultRevision = entity.defaultRevision ?: DEFAULT_REVISION,
            architecture = entity.architecture,
            contextLength = entity.contextLength,
            licenseNotice = licenseNotice,
            fileGroups = groups,
            excludedFileCount = excludedFileCount,
            recommendedGroupId = recommended?.groupId,
            readmeBlocks = sanitized.blocks,
            readmeTruncated = sanitized.truncated,
            gatedAccessRequired = gatedAccessRequired,
            fromCache = fromCache,
            syncedAtMillis = entity.lastSynced,
        )
    }

    private fun dtoToEntity(
        dto: HubModelSummaryDto,
        syncedAtMillis: Long,
        readmeMarkdown: String? = null,
        defaultRevision: String? = null,
        etag: String? = null,
    ): ModelEntity? {
        val repoId = dto.resolvedRepoId.takeIf { it.isNotEmpty() } ?: return null
        val author = dto.author?.takeIf { it.isNotBlank() }
            ?: repoId.substringBefore('/', missingDelimiterValue = "community")
        val name = repoId.substringAfter('/', missingDelimiterValue = repoId)
        val estimatedParams = dto.ggufTotalParams ?: inferParamCountFromName(repoId)

        return ModelEntity(
            id = repoId,
            repoId = repoId,
            author = author,
            name = name,
            license = dto.declaredLicense,
            gated = dto.isGated,
            pipelineTag = dto.pipelineTag,
            architecture = dto.ggufArchitecture,
            paramCount = estimatedParams,
            contextLength = dto.ggufContextLength,
            lastSynced = syncedAtMillis,
            downloads = dto.downloads,
            likes = dto.likes,
            tagsJson = json.encodeToString(dto.tags.take(MAX_STORED_TAGS)),
            readmeMarkdown = readmeMarkdown,
            defaultRevision = defaultRevision ?: dto.sha,
            etag = etag,
            lastModified = dto.lastModified,
        )
    }

    private fun entityToSummary(entity: ModelEntity, device: DeviceProfile?): ModelSummary {
        val tags = decodeTags(entity.tagsJson)
        val paramCount = entity.paramCount ?: inferParamCountFromName(entity.repoId)
        val compat = device?.let {
            compatibilityEvaluator.estimateSummaryLabel(
                device = it,
                estimatedParamCount = paramCount,
                architecture = entity.architecture,
                repoId = entity.repoId,
            )
        }
        return ModelSummary(
            repoId = entity.repoId,
            author = entity.author,
            name = entity.name,
            downloads = entity.downloads,
            likes = entity.likes,
            lastModified = entity.lastModified,
            gated = entity.gated,
            license = entity.license,
            pipelineTag = entity.pipelineTag,
            tags = tags,
            estimatedParamCount = paramCount,
            bestCompatibility = compat,
        )
    }

    private fun applyLocalFilters(items: List<ModelSummary>, query: ModelSearchQuery): List<ModelSummary> =
        items.filter { summary ->
            matchesParameterFilter(summary.estimatedParamCount, query.parameterSize) &&
                matchesCompatibilityFilter(summary.bestCompatibility, query.compatibility)
        }

    private fun matchesParameterFilter(paramCount: Long?, filter: ParameterSizeFilter): Boolean {
        if (filter == ParameterSizeFilter.ANY) return true
        val params = paramCount ?: return false
        return when (filter) {
            ParameterSizeFilter.ANY -> true
            ParameterSizeFilter.UNDER_2B -> params < 2_000_000_000L
            ParameterSizeFilter.FROM_2B_TO_4B -> params in 2_000_000_000L..4_500_000_000L
            ParameterSizeFilter.FROM_4B_TO_8B -> params in 4_500_000_001L..8_900_000_000L
            ParameterSizeFilter.OVER_8B -> params > 8_900_000_000L
        }
    }

    private fun matchesCompatibilityFilter(label: CompatibilityLabel?, filter: CompatibilityFilter): Boolean =
        when (filter) {
            CompatibilityFilter.ALL -> true
            CompatibilityFilter.COMPATIBLE_ONLY ->
                label == null ||
                    label in setOf(
                        CompatibilityLabel.EXCELLENT,
                        CompatibilityLabel.GOOD,
                        CompatibilityLabel.LIMITED,
                    )
            CompatibilityFilter.EXCELLENT_OR_GOOD ->
                label in setOf(CompatibilityLabel.EXCELLENT, CompatibilityLabel.GOOD)
        }

    private fun sortCachedEntities(items: List<ModelEntity>, sort: ModelSort): List<ModelEntity> = when (sort) {
        ModelSort.DOWNLOADS, ModelSort.TRENDING -> items.sortedByDescending { it.downloads }
        ModelSort.LIKES -> items.sortedByDescending { it.likes }
        ModelSort.RECENT -> items.sortedByDescending { it.lastModified ?: "" }
    }

    private fun decodeTags(tagsJson: String): List<String> = runCatching {
        json.decodeFromString<List<String>>(tagsJson)
    }.getOrDefault(emptyList())

    private fun inferParamCountFromName(repoId: String): Long? {
        val match = PARAM_SIZE_REGEX.find(repoId.lowercase(Locale.US)) ?: return null
        val number = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2]
        val multiplier = if (unit == "m") 1_000_000.0 else 1_000_000_000.0
        return (number * multiplier).toLong()
    }

    companion object {
        private const val DEFAULT_REVISION = "main"
        private const val MAX_STORED_TAGS = 24
        private val PARAM_SIZE_REGEX = Regex("""(?:^|[._-])(\d+(?:\.\d+)?)(b|m)(?:[._-]|$)""")
    }
}
