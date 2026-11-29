package app.zhinengtika.nativeapp.data

import java.io.IOException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NativeReleaseCheckerTest {
    private lateinit var server: MockWebServer
    @Before fun startServer() { server = MockWebServer().apply { start() } }
    @After fun stopServer() { server.shutdown() }

    @Test
    fun selectsHighestStableNativeTagAndIgnoresQtDraftAndPrerelease() {
        server.enqueue(MockResponse().setBody("[" + listOf(
            release("native-v1.0.12"), release("native-v1.0.9"), release("v9.9.9"),
            release("native-v8.0.0", prerelease = true), release("native-v9.0.0", draft = true),
            release("native-v2.0.0-rc1"),
        ).joinToString(",") + "]"))
        val result = check("1.0.3") as NativeReleaseCheck.UpdateAvailable
        assertEquals("1.0.12", result.latestVersion)
        assertEquals("https://github.com/2034974607/ZhiNengTiKa/releases/tag/native-v1.0.12", result.releaseUrl)
        val request = server.takeRequest()
        assertEquals("100", request.requestUrl!!.queryParameter("per_page"))
        assertEquals("1", request.requestUrl!!.queryParameter("page"))
        assertEquals(null, request.getHeader("Authorization"))
    }

    @Test
    fun checksNextPageInsteadOfMistakingQtOnlyFirstPageForLatest() {
        server.enqueue(MockResponse().setBody("[" + (1..100).joinToString(",") { release("v1.8.$it") } + "]"))
        server.enqueue(MockResponse().setBody("[${release("native-v1.1.0")}]"))
        assertEquals("1.1.0", (check("1.0.3") as NativeReleaseCheck.UpdateAvailable).latestVersion)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun acceptsDebugVersionAndDoesNotSuggestDowngrade() {
        repeat(2) { server.enqueue(MockResponse().setBody("[${release("native-v1.0.3")}]")) }
        assertEquals(NativeReleaseCheck.UpToDate("1.0.3-debug"), check("1.0.3-debug"))
        assertEquals(NativeReleaseCheck.UpToDate("1.0.4"), check("1.0.4"))
    }

    @Test
    fun rateLimitAndNoNativeReleaseAreErrorsNotUpToDate() {
        server.enqueue(MockResponse().setResponseCode(403))
        assertTrue(assertThrows(IOException::class.java) { check("1.0.3") }.message!!.contains("限流"))
        server.enqueue(MockResponse().setBody("[${release("v1.8.1")}]"))
        assertThrows(IOException::class.java) { check("1.0.3") }
    }

    @Test
    fun ignoresUntrustedHtmlUrlAndConstructsOwnReleaseLink() {
        server.enqueue(MockResponse().setBody("[{\"tag_name\":\"native-v1.0.4\",\"draft\":false,\"prerelease\":false,\"html_url\":\"https://attacker.example\"}]"))
        assertEquals("https://github.com/2034974607/ZhiNengTiKa/releases/tag/native-v1.0.4",
            (check("1.0.3") as NativeReleaseCheck.UpdateAvailable).releaseUrl)
    }

    @Test
    fun cancellationStopsAnInFlightCallWithoutRequestingMorePages() = kotlinx.coroutines.runBlocking {
        val failed = java.util.concurrent.CountDownLatch(1)
        val client = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
            override fun callFailed(call: okhttp3.Call, ioe: IOException) { failed.countDown() }
        }).build()
        server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE))
        val operation = launch {
            NativeReleaseChecker(client, server.url("/releases").toString()).check("1.0.3")
        }
        val request = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)
        }
        assertTrue("The check must start a real request", request != null)
        kotlinx.coroutines.withTimeout(2_000) { operation.cancelAndJoin() }
        assertTrue("Cancellation must reach the HTTP call", kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            failed.await(2, java.util.concurrent.TimeUnit.SECONDS)
        })
        assertTrue(operation.isCancelled)
        assertEquals(1, server.requestCount)
    }

    private fun check(version: String) = kotlinx.coroutines.runBlocking { checker().check(version) }
    private fun checker() = NativeReleaseChecker(OkHttpClient(), server.url("/releases").toString())
    private fun release(tag: String, draft: Boolean = false, prerelease: Boolean = false): String =
        """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease}"""
}
