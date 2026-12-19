package com.cairn.core.network.hub

import com.cairn.core.common.Redacted
import com.cairn.core.network.auth.HuggingFaceTokenStore
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ModelSort
import com.cairn.domain.model.SensitiveToken
import com.cairn.domain.model.TokenStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OkHttpHubApiContractTest {

    private lateinit var apiServer: MockWebServer
    private lateinit var cdnServer: MockWebServer
    private lateinit var tokenStore: FakeTokenStore
    private lateinit var hubApi: OkHttpHubApi

    @Before
    fun setUp() {
        apiServer = MockWebServer()
        cdnServer = MockWebServer()
        apiServer.start()
        cdnServer.start()

        tokenStore = FakeTokenStore(Redacted("hf_super_secret_test_token_12345"))
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
        }
        hubApi = OkHttpHubApi(
            client = client,
            json = json,
            tokenStore = tokenStore,
            ioDispatcher = Dispatchers.IO,
            baseUrl = apiServer.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        apiServer.shutdown()
        cdnServer.shutdown()
    }

    @Test
    fun `searchGgufModels sends filter=gguf, parses models, and extracts Link next cursor`() = runTest {
        val nextUrl = apiServer.url("/api/models?filter=gguf&cursor=page2").toString()
        apiServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Link", "<$nextUrl>; rel=\"next\"")
                .setHeader("ETag", "\"etag-search-1\"")
                .setBody(
                    """
                    [
                      {
                        "id": "Qwen/Qwen2.5-3B-Instruct-GGUF",
                        "author": "Qwen",
                        "downloads": 42000,
                        "likes": 850,
                        "gated": false,
                        "pipeline_tag": "text-generation",
                        "tags": ["gguf", "license:apache-2.0"],
                        "gguf": { "architecture": "qwen2", "context_length": 32768, "total": 3090000000 }
                      }
                    ]
                    """.trimIndent(),
                ),
        )

        val result = hubApi.searchGgufModels(search = "qwen", sort = ModelSort.DOWNLOADS, limit = 20)
        assertTrue(result is AppResult.Success)
        val page = (result as AppResult.Success).data
        assertEquals(1, page.models.size)
        assertEquals("Qwen/Qwen2.5-3B-Instruct-GGUF", page.models.first().resolvedRepoId)
        assertEquals(nextUrl, page.nextCursorUrl)

        val recorded = apiServer.takeRequest()
        assertTrue(recorded.path!!.contains("filter=gguf"))
        assertTrue(recorded.path!!.contains("search=qwen"))
        assertEquals("Bearer hf_super_secret_test_token_12345", recorded.getHeader("Authorization"))
    }

    @Test
    fun `getModelDetail supports ETag 304, 403 gated, and 429 Retry-After`() = runTest {
        apiServer.enqueue(MockResponse().setResponseCode(304).setHeader("ETag", "\"v1\""))
        val notMod = hubApi.getModelDetail("Qwen/Qwen2.5-3B-Instruct-GGUF", ifNoneMatch = "\"v1\"")
        assertTrue(notMod is AppResult.Success)
        assertTrue((notMod as AppResult.Success).data.notModified)

        apiServer.enqueue(MockResponse().setResponseCode(403))
        val gated = hubApi.getModelDetail("meta-llama/Llama-3.2-3B-Instruct")
        assertTrue(gated is AppResult.Failure)
        assertTrue((gated as AppResult.Failure).error is AppError.Gated)

        apiServer.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "45"))
        val rateLimited = hubApi.getModelDetail("Qwen/Qwen2.5-3B-Instruct-GGUF")
        assertTrue(rateLimited is AppResult.Failure)
        val rlError = (rateLimited as AppResult.Failure).error as AppError.RateLimited
        assertEquals(45L, rlError.retryAfterSeconds)
    }

    @Test
    fun `redirect to external CDN strips Authorization header and caps ranged GGUF header bytes`() = runTest {
        val cdnUrl = cdnServer.url("/cdn-blobs/model-q4.gguf").toString()
        apiServer.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", cdnUrl),
        )
        val payload = ByteArray(4096) { if (it < 4) "GGUF"[it].code.toByte() else 0x11 }
        cdnServer.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody(Buffer().write(payload)),
        )

        val result = hubApi.fetchGgufHeaderRange(
            repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
            revision = "abc123",
            filePath = "qwen2.5-3b-q4_k_m.gguf",
            maxBytes = 2048,
        )
        assertTrue(result is AppResult.Success)
        val bytes = (result as AppResult.Success).data
        assertEquals(2048, bytes.size)

        val apiReq = apiServer.takeRequest()
        assertEquals("Bearer hf_super_secret_test_token_12345", apiReq.getHeader("Authorization"))
        assertEquals("bytes=0-2047", apiReq.getHeader("Range"))

        val cdnReq = cdnServer.takeRequest()
        assertNull("Authorization header MUST NOT be forwarded to CDN redirects", cdnReq.getHeader("Authorization"))
        assertEquals("bytes=0-2047", cdnReq.getHeader("Range"))
    }

    @Test
    fun `downloadFile supports 206 Range resume, 200 non-Range fallback, and strips Authorization on CDN redirect`() =
        runTest {
            val fullPayload = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)
            val cdnResumedUrl = cdnServer.url("/cdn-blobs/resumed.gguf").toString()
            apiServer.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cdnResumedUrl))
            cdnServer.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 6-15/16")
                    .setHeader("ETag", "\"etag-1\"")
                    .setBody(Buffer().write(fullPayload, 6, 10)),
            )

            val output = java.io.ByteArrayOutputStream()
            output.write(fullPayload, 0, 6)
            var preparedAppend = false
            var preparedRangeSupported = false
            val writer = object : HubDownloadWriter {
                override suspend fun prepare(
                    append: Boolean,
                    expectedTotalBytes: Long,
                    etag: String?,
                    rangeSupported: Boolean,
                ) {
                    preparedAppend = append
                    preparedRangeSupported = rangeSupported
                    if (!append) output.reset()
                }

                override suspend fun writeChunk(buffer: ByteArray, length: Int) {
                    output.write(buffer, 0, length)
                }
            }

            val resumed = hubApi.downloadFile(
                repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
                revision = "abc123",
                filePath = "model.gguf",
                rangeStartBytes = 6L,
                ifMatchEtag = "\"etag-1\"",
                writer = writer,
            )
            assertTrue(resumed is AppResult.Success)
            val outcome = (resumed as AppResult.Success).data
            assertTrue(outcome.resumedFromOffset)
            assertTrue(outcome.rangeSupported)
            assertTrue(preparedAppend)
            assertTrue(preparedRangeSupported)
            assertEquals(16L, outcome.totalBytes)
            assertEquals("0123456789ABCDEF", output.toString(Charsets.US_ASCII.name()))

            val apiReq = apiServer.takeRequest()
            assertEquals("Bearer hf_super_secret_test_token_12345", apiReq.getHeader("Authorization"))
            assertEquals("bytes=6-", apiReq.getHeader("Range"))
            assertEquals("\"etag-1\"", apiReq.getHeader("If-Match"))
            val cdnReq = cdnServer.takeRequest()
            assertNull(cdnReq.getHeader("Authorization"))

            // Non-Range server returning 200 OK resets buffer cleanly and marks rangeSupported = false
            apiServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(Buffer().write(fullPayload)),
            )
            val nonRange = hubApi.downloadFile(
                repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
                revision = "abc123",
                filePath = "model.gguf",
                rangeStartBytes = 6L,
                ifMatchEtag = null,
                writer = writer,
            )
            assertTrue(nonRange is AppResult.Success)
            val nonRangeOutcome = (nonRange as AppResult.Success).data
            assertFalse(nonRangeOutcome.resumedFromOffset)
            assertFalse(nonRangeOutcome.rangeSupported)
            assertFalse(preparedAppend)
            assertFalse(preparedRangeSupported)
            assertEquals("0123456789ABCDEF", output.toString(Charsets.US_ASCII.name()))
        }

    @Test
    fun `token wrappers redact secrets from toString`() {
        val secret = "hf_do_not_ever_log_this_secret"
        val redacted = Redacted(secret)
        val domainToken = SensitiveToken(secret)

        assertFalse(redacted.toString().contains(secret))
        assertFalse(domainToken.toString().contains(secret))
        assertEquals("<redacted>", redacted.toString())
        assertEquals("<redacted>", domainToken.toString())
    }

    private class FakeTokenStore(private var token: Redacted<String>?) : HuggingFaceTokenStore {
        private val flow = MutableStateFlow(TokenStatus(isConfigured = token != null))
        override fun observeTokenStatus(): Flow<TokenStatus> = flow
        override fun readToken(): Redacted<String>? = token
        override fun writeToken(token: Redacted<String>, username: String?, verifiedAtMillis: Long) {
            this.token = token
            flow.value = TokenStatus(true, username, verifiedAtMillis)
        }

        override fun clearToken() {
            token = null
            flow.value = TokenStatus(false)
        }
    }
}
