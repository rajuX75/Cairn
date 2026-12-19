package com.cairn.core.network.hub

import com.cairn.core.common.IoDispatcher
import com.cairn.core.common.Redacted
import com.cairn.core.network.auth.HuggingFaceTokenStore
import com.cairn.core.network.dto.HubModelSummaryDto
import com.cairn.core.network.dto.HubTreeEntryDto
import com.cairn.core.network.dto.HubWhoAmIDto
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ModelSort
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * OkHttp-backed implementation of [HubApi] enforcing Cairn's security rules:
 * - TLS-only in production via injected [OkHttpClient] (`ConnectionSpec.MODERN_TLS`).
 * - Never forwards `Authorization` headers to redirected CDN hosts (`followRedirects(false)` + manual hop loop).
 * - Explicit handling of 401/403 (gated/auth), 404, 429 (`Retry-After`), 304 (`ETag`), and non-Range responses.
 * - Never logs tokens or raw headers containing credentials.
 */
class OkHttpHubApi(
    private val client: OkHttpClient,
    private val json: Json,
    private val tokenStore: HuggingFaceTokenStore,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    baseUrl: String = DEFAULT_BASE_URL,
    private val downloadClient: OkHttpClient = client,
) : HubApi {

    private val baseHttpUrl: HttpUrl = baseUrl.toHttpUrl()

    private fun isSameTrustedOrigin(url: HttpUrl): Boolean = url.scheme.equals(baseHttpUrl.scheme, ignoreCase = true) &&
        url.host.equals(baseHttpUrl.host, ignoreCase = true) &&
        url.port == baseHttpUrl.port

    override suspend fun searchGgufModels(
        search: String,
        sort: ModelSort,
        limit: Int,
        cursorUrl: String?,
    ): AppResult<HubPageResponse> = withContext(ioDispatcher) {
        val url = resolveSearchUrl(search, sort, limit, cursorUrl)
            ?: return@withContext AppResult.Failure(AppError.NetworkError("Invalid Hugging Face pagination URL"))

        executeRequest(url = url, repoIdForError = null, tokenOverride = tokenStore.readToken()) { response ->
            val bodyString = readBoundedText(response, MAX_JSON_BYTES)
            val dtos = json.decodeFromString<List<HubModelSummaryDto>>(bodyString)
            val nextCursor = parseNextLinkHeader(response.header("Link"))
            AppResult.Success(
                HubPageResponse(
                    models = dtos,
                    nextCursorUrl = nextCursor,
                    etag = response.header("ETag"),
                ),
            )
        }
    }

    override suspend fun getModelDetail(repoId: String, ifNoneMatch: String?): AppResult<HubModelDetailResponse> =
        withContext(ioDispatcher) {
            val url = buildRepoApiUrl(repoId)
                ?: return@withContext AppResult.Failure(AppError.InvalidModelFile("Invalid repository identifier"))

            executeRequest(
                url = url,
                repoIdForError = repoId,
                tokenOverride = tokenStore.readToken(),
                extraHeaders = if (ifNoneMatch != null) mapOf("If-None-Match" to ifNoneMatch) else emptyMap(),
                allowNotModified = true,
            ) { response ->
                if (response.code == HTTP_NOT_MODIFIED) {
                    AppResult.Success(
                        HubModelDetailResponse(
                            model = null,
                            etag = response.header("ETag") ?: ifNoneMatch,
                            notModified = true,
                        ),
                    )
                } else {
                    val bodyString = readBoundedText(response, MAX_JSON_BYTES)
                    val dto = json.decodeFromString<HubModelSummaryDto>(bodyString)
                    AppResult.Success(
                        HubModelDetailResponse(
                            model = dto,
                            etag = response.header("ETag"),
                            notModified = false,
                        ),
                    )
                }
            }
        }

    override suspend fun getRepoTree(repoId: String, revision: String): AppResult<List<HubTreeEntryDto>> =
        withContext(ioDispatcher) {
            val base = buildRepoApiUrl(repoId)
                ?: return@withContext AppResult.Failure(AppError.InvalidModelFile("Invalid repository identifier"))
            val url = base.newBuilder()
                .addPathSegment("tree")
                .addPathSegment(revision)
                .addQueryParameter("recursive", "true")
                .build()

            executeRequest(url = url, repoIdForError = repoId, tokenOverride = tokenStore.readToken()) { response ->
                val bodyString = readBoundedText(response, MAX_JSON_BYTES)
                val entries = json.decodeFromString<List<HubTreeEntryDto>>(bodyString)
                AppResult.Success(entries)
            }
        }

    override suspend fun getReadmeMarkdown(repoId: String, revision: String): AppResult<String?> =
        withContext(ioDispatcher) {
            val url = buildResolveUrl(repoId = repoId, revision = revision, path = "README.md")
                ?: return@withContext AppResult.Failure(AppError.InvalidModelFile("Invalid README path"))

            executeRequest(
                url = url,
                repoIdForError = repoId,
                tokenOverride = tokenStore.readToken(),
                allowNotFoundAsNull = true,
            ) { response ->
                if (response.code == HTTP_NOT_FOUND) {
                    AppResult.Success(null)
                } else {
                    AppResult.Success(readBoundedText(response, MAX_README_BYTES))
                }
            }
        }

    override suspend fun fetchGgufHeaderRange(
        repoId: String,
        revision: String,
        filePath: String,
        maxBytes: Int,
    ): AppResult<ByteArray> = withContext(ioDispatcher) {
        val boundedMax = maxBytes.coerceIn(1024, MAX_RANGE_BYTES)
        val url = buildResolveUrl(repoId = repoId, revision = revision, path = filePath)
            ?: return@withContext AppResult.Failure(AppError.InvalidModelFile("Invalid GGUF file path"))

        executeRequest(
            url = url,
            repoIdForError = repoId,
            tokenOverride = tokenStore.readToken(),
            extraHeaders = mapOf("Range" to "bytes=0-${boundedMax - 1}"),
        ) { response ->
            // Works safely even if a mirror/CDN ignores Range and responds 200 OK:
            // we read at most boundedMax bytes and immediately close the stream.
            val bytes = readBoundedBytes(response, boundedMax)
            AppResult.Success(bytes)
        }
    }

    override suspend fun downloadFile(
        repoId: String,
        revision: String,
        filePath: String,
        rangeStartBytes: Long,
        ifMatchEtag: String?,
        writer: HubDownloadWriter,
    ): AppResult<HubFileDownloadOutcome> = withContext(ioDispatcher) {
        val url = buildResolveUrl(repoId = repoId, revision = revision, path = filePath)
            ?: return@withContext AppResult.Failure(AppError.InvalidModelFile("Invalid GGUF file path"))
        val safeStart = rangeStartBytes.coerceAtLeast(0L)
        executeDownloadAttempt(
            url = url,
            repoId = repoId,
            rangeStartBytes = safeStart,
            ifMatchEtag = ifMatchEtag,
            writer = writer,
            allowRetryFromStartOnPrecondition = true,
        )
    }

    private suspend fun executeDownloadAttempt(
        url: HttpUrl,
        repoId: String,
        rangeStartBytes: Long,
        ifMatchEtag: String?,
        writer: HubDownloadWriter,
        allowRetryFromStartOnPrecondition: Boolean,
    ): AppResult<HubFileDownloadOutcome> {
        val headers = buildMap {
            if (rangeStartBytes > 0L) {
                put("Range", "bytes=$rangeStartBytes-")
                if (!ifMatchEtag.isNullOrBlank()) {
                    put("If-Match", ifMatchEtag)
                }
            }
        }
        return try {
            executeWithSafeRedirects(
                initialUrl = url,
                token = tokenStore.readToken(),
                extraHeaders = headers,
                httpClient = downloadClient,
            ).use { response ->
                when (response.code) {
                    HTTP_PRECONDITION_FAILED -> {
                        if (allowRetryFromStartOnPrecondition && rangeStartBytes > 0L) {
                            executeDownloadAttempt(
                                url = url,
                                repoId = repoId,
                                rangeStartBytes = 0L,
                                ifMatchEtag = null,
                                writer = writer,
                                allowRetryFromStartOnPrecondition = false,
                            )
                        } else {
                            AppResult.Failure(AppError.NetworkError("Remote file changed (HTTP 412)."))
                        }
                    }
                    HTTP_RANGE_NOT_SATISFIABLE -> handleRangeNotSatisfiable(
                        response = response,
                        rangeStartBytes = rangeStartBytes,
                        fallbackEtag = ifMatchEtag,
                    )
                    HTTP_OK, HTTP_PARTIAL_CONTENT -> streamDownloadResponse(
                        response = response,
                        rangeStartBytes = rangeStartBytes,
                        fallbackEtag = ifMatchEtag,
                        writer = writer,
                    )
                    else -> mapHttpResponse(
                        res = response,
                        repoIdForError = repoId,
                        allowNotModified = false,
                        allowNotFoundAsNull = false,
                    ) { AppResult.Failure(AppError.NetworkError("Unexpected response HTTP ${response.code}.")) }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ioe: IOException) {
            AppResult.Failure(AppError.NetworkError(ioe.message ?: "Download stream interrupted"))
        } catch (ise: IllegalStateException) {
            AppResult.Failure(AppError.NetworkError(ise.message ?: "Invalid download stream state"))
        }
    }

    private fun handleRangeNotSatisfiable(
        response: Response,
        rangeStartBytes: Long,
        fallbackEtag: String?,
    ): AppResult<HubFileDownloadOutcome> {
        val total = parseContentRangeTotal(response.header("Content-Range"))
        return if (total != null && total > 0L && rangeStartBytes == total) {
            AppResult.Success(
                HubFileDownloadOutcome(
                    totalBytes = total,
                    resumedFromOffset = true,
                    rangeSupported = true,
                    etag = response.header("ETag") ?: fallbackEtag,
                ),
            )
        } else {
            val rangeHeader = response.header("Content-Range") ?: "416"
            AppResult.Failure(
                AppError.Corrupt(
                    technicalDetail = "Partial file offset $rangeStartBytes is incompatible " +
                        "with server range ($rangeHeader).",
                ),
            )
        }
    }

    private suspend fun streamDownloadResponse(
        response: Response,
        rangeStartBytes: Long,
        fallbackEtag: String?,
        writer: HubDownloadWriter,
    ): AppResult<HubFileDownloadOutcome> {
        val stream = response.body?.byteStream()
            ?: return AppResult.Failure(AppError.NetworkError("Download response contained an empty body."))

        val isPartial = response.code == HTTP_PARTIAL_CONTENT && rangeStartBytes > 0L
        val etag = response.header("ETag") ?: fallbackEtag
        val rangeSupported = resolveRangeSupported(response, rangeStartBytes, isPartial)
        val expectedTotal = computeExpectedDownloadTotal(response, rangeStartBytes, isPartial)

        writer.prepare(
            append = isPartial,
            expectedTotalBytes = expectedTotal,
            etag = etag,
            rangeSupported = rangeSupported,
        )

        val bytesReadThisTransfer = pumpDownloadStream(stream, writer)
        val finalTotal = resolveFinalDownloadTotal(
            expectedTotal = expectedTotal,
            isPartial = isPartial,
            rangeStartBytes = rangeStartBytes,
            bytesReadThisTransfer = bytesReadThisTransfer,
        )
        return AppResult.Success(
            HubFileDownloadOutcome(
                totalBytes = finalTotal,
                resumedFromOffset = isPartial,
                rangeSupported = rangeSupported,
                etag = etag,
            ),
        )
    }

    override suspend fun whoAmI(token: Redacted<String>): AppResult<HubWhoAmIDto> = withContext(ioDispatcher) {
        val url = baseHttpUrl.newBuilder()
            .addPathSegment("api")
            .addPathSegment("whoami-v2")
            .build()

        executeRequest(url = url, repoIdForError = "whoami", tokenOverride = token) { response ->
            val bodyString = readBoundedText(response, MAX_JSON_BYTES)
            val dto = json.decodeFromString<HubWhoAmIDto>(bodyString)
            AppResult.Success(dto)
        }
    }

    private fun resolveSearchUrl(search: String, sort: ModelSort, limit: Int, cursorUrl: String?): HttpUrl? {
        if (!cursorUrl.isNullOrBlank()) {
            val parsed = cursorUrl.toHttpUrlOrNull() ?: return null
            if (!isSameTrustedOrigin(parsed)) return null
            return parsed
        }
        val builder = baseHttpUrl.newBuilder()
            .addPathSegment("api")
            .addPathSegment("models")
            .addQueryParameter("filter", "gguf")
            .addQueryParameter("sort", sort.apiParam)
            .addQueryParameter("direction", sort.apiDirection)
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .addQueryParameter("full", "false")
            .addQueryParameter("config", "false")
        if (search.isNotBlank()) {
            builder.addQueryParameter("search", search.trim())
        }
        return builder.build()
    }

    private fun buildRepoApiUrl(repoId: String): HttpUrl? {
        val segments = validateRepoIdSegments(repoId) ?: return null
        val builder = baseHttpUrl.newBuilder()
            .addPathSegment("api")
            .addPathSegment("models")
        segments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun buildResolveUrl(repoId: String, revision: String, path: String): HttpUrl? {
        val repoSegments = validateRepoIdSegments(repoId) ?: return null
        val rev = revision.trim().takeIf { it.isNotEmpty() && !it.contains('/') && !it.contains("..") } ?: return null
        val pathSegments = path.split('/')
        if (pathSegments.any { it.isEmpty() || it == "." || it == ".." }) return null

        val builder = baseHttpUrl.newBuilder()
        repoSegments.forEach { builder.addPathSegment(it) }
        builder.addPathSegment("resolve")
        builder.addPathSegment(rev)
        pathSegments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun <T> executeRequest(
        url: HttpUrl,
        repoIdForError: String?,
        tokenOverride: Redacted<String>?,
        extraHeaders: Map<String, String> = emptyMap(),
        allowNotModified: Boolean = false,
        allowNotFoundAsNull: Boolean = false,
        parser: (Response) -> AppResult<T>,
    ): AppResult<T> = try {
        executeWithSafeRedirects(url, tokenOverride, extraHeaders).use { res ->
            mapHttpResponse(res, repoIdForError, allowNotModified, allowNotFoundAsNull, parser)
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (ioe: IOException) {
        AppResult.Failure(AppError.NetworkError(ioe.message ?: "Network connection error"))
    } catch (se: SerializationException) {
        AppResult.Failure(AppError.NetworkError("Unexpected response format: ${se.message}"))
    } catch (iae: IllegalArgumentException) {
        AppResult.Failure(AppError.NetworkError(iae.message ?: "Invalid network request"))
    } catch (ise: IllegalStateException) {
        AppResult.Failure(AppError.NetworkError(ise.message ?: "Invalid network response state"))
    }

    private fun <T> mapHttpResponse(
        res: Response,
        repoIdForError: String?,
        allowNotModified: Boolean,
        allowNotFoundAsNull: Boolean,
        parser: (Response) -> AppResult<T>,
    ): AppResult<T> = when {
        res.isSuccessful -> parser(res)
        allowNotModified && res.code == HTTP_NOT_MODIFIED -> parser(res)
        allowNotFoundAsNull && res.code == HTTP_NOT_FOUND -> parser(res)
        res.code == HTTP_UNAUTHORIZED || res.code == HTTP_FORBIDDEN ->
            AppResult.Failure(
                AppError.Gated(
                    repoId = repoIdForError.orEmpty(),
                    technicalDetail = "HTTP ${res.code}",
                ),
            )
        res.code == HTTP_TOO_MANY_REQUESTS ->
            AppResult.Failure(
                AppError.RateLimited(
                    retryAfterSeconds = parseRetryAfterSeconds(res.header("Retry-After")),
                    technicalDetail = "HTTP 429",
                ),
            )
        res.code == HTTP_NOT_FOUND ->
            AppResult.Failure(AppError.NetworkError("Requested resource was not found (HTTP 404)."))
        else ->
            AppResult.Failure(AppError.NetworkError("Hugging Face returned HTTP ${res.code}."))
    }

    /**
     * Manually follows redirects so `Authorization` is NEVER forwarded to external CDN hosts.
     */
    private fun executeWithSafeRedirects(
        initialUrl: HttpUrl,
        token: Redacted<String>?,
        extraHeaders: Map<String, String>,
        httpClient: OkHttpClient = client,
    ): Response {
        var currentUrl = initialUrl
        var hops = 0
        while (hops <= MAX_REDIRECTS) {
            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", USER_AGENT)
            extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

            if (isSameTrustedOrigin(currentUrl) && token != null) {
                reqBuilder.header("Authorization", "Bearer ${token.expose()}")
            }

            val response = httpClient.newCall(reqBuilder.build()).execute()
            val location = response.header("Location")
            val isRedirect = response.code in REDIRECT_CODES && !location.isNullOrBlank()
            if (!isRedirect) {
                return response
            }
            val nextUrl = currentUrl.resolve(location)
            response.close()
            if (nextUrl == null || hops == MAX_REDIRECTS) {
                throw IOException("Invalid or excessive redirect chain")
            }
            currentUrl = nextUrl
            hops++
        }
        throw IOException("Too many redirects")
    }

    private fun parseNextLinkHeader(linkHeader: String?): String? {
        if (linkHeader.isNullOrBlank()) return null
        val match = NEXT_LINK_REGEX.find(linkHeader) ?: return null
        val candidate = match.groupValues[1].trim()
        val parsed = candidate.toHttpUrlOrNull() ?: return null
        return if (isSameTrustedOrigin(parsed)) parsed.toString() else null
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://huggingface.co"
        private const val USER_AGENT = "Cairn-Android/0.3.0"
        private const val MAX_REDIRECTS = 5
        private const val MAX_JSON_BYTES = 2 * 1024 * 1024
        private const val MAX_README_BYTES = 256 * 1024
        private const val MAX_RANGE_BYTES = 256 * 1024

        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val HTTP_NOT_MODIFIED = 304
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_PRECONDITION_FAILED = 412
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        private val NEXT_LINK_REGEX = Regex("""<([^>]+)>;\s*rel="next"""")
    }
}

private const val DOWNLOAD_STREAM_BUFFER_SIZE = 64 * 1024
private const val HTTP_OK_CODE = 200

private fun validateRepoIdSegments(repoId: String): List<String>? {
    val trimmed = repoId.trim()
    if (trimmed.isEmpty() || trimmed.length > 200) return null
    val parts = trimmed.split('/')
    return if (parts.size in 1..2 && parts.all(::isValidRepoSegment)) parts else null
}

private fun isValidRepoSegment(segment: String): Boolean =
    segment.isNotBlank() && segment != "." && segment != ".." && !segment.contains('\\')

private fun resolveRangeSupported(response: Response, rangeStartBytes: Long, isPartial: Boolean): Boolean {
    val acceptRangesNone = response.header("Accept-Ranges").equals("none", ignoreCase = true)
    return when {
        isPartial -> true
        rangeStartBytes > 0L && response.code == HTTP_OK_CODE -> false
        else -> !acceptRangesNone
    }
}

private fun computeExpectedDownloadTotal(response: Response, rangeStartBytes: Long, isPartial: Boolean): Long {
    val contentLength = response.body?.contentLength()?.takeIf { it >= 0L } ?: -1L
    val totalFromContentRange = parseContentRangeTotal(response.header("Content-Range"))
    return when {
        isPartial && totalFromContentRange != null -> totalFromContentRange
        isPartial && contentLength >= 0L -> rangeStartBytes + contentLength
        !isPartial && contentLength >= 0L -> contentLength
        else -> -1L
    }
}

private suspend fun pumpDownloadStream(stream: java.io.InputStream, writer: HubDownloadWriter): Long {
    val buffer = ByteArray(DOWNLOAD_STREAM_BUFFER_SIZE)
    var totalRead = 0L
    stream.use { input ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            writer.writeChunk(buffer, read)
            totalRead += read
        }
    }
    return totalRead
}

private fun resolveFinalDownloadTotal(
    expectedTotal: Long,
    isPartial: Boolean,
    rangeStartBytes: Long,
    bytesReadThisTransfer: Long,
): Long = when {
    expectedTotal > 0L -> expectedTotal
    isPartial -> rangeStartBytes + bytesReadThisTransfer
    else -> bytesReadThisTransfer
}

private fun readBoundedText(response: Response, maxBytes: Int): String =
    String(readBoundedBytes(response, maxBytes), Charsets.UTF_8)

private fun readBoundedBytes(response: Response, maxBytes: Int): ByteArray {
    val stream = response.body?.byteStream() ?: return ByteArray(0)
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var remaining = maxBytes
    while (remaining > 0) {
        val toRead = minOf(buffer.size, remaining)
        val read = stream.read(buffer, 0, toRead)
        if (read == -1) break
        out.write(buffer, 0, read)
        remaining -= read
    }
    return out.toByteArray()
}

private fun parseRetryAfterSeconds(headerValue: String?): Long? = headerValue?.trim()?.toLongOrNull()?.coerceAtLeast(1L)

private fun parseContentRangeTotal(headerValue: String?): Long? {
    if (headerValue.isNullOrBlank()) return null
    val slashPart = headerValue.substringAfter('/', "").trim()
    if (slashPart == "*" || slashPart.isEmpty()) return null
    return slashPart.toLongOrNull()?.takeIf { it >= 0L }
}
