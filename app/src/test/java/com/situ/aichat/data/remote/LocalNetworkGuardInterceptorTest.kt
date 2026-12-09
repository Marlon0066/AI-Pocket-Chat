package com.situ.aichat.data.remote

import android.util.Log
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.diagnostics.LlmFailureClassifier
import com.situ.aichat.diagnostics.LlmFailureKind
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * T1-2：`LocalNetworkGuardInterceptor` + `LlmClient` 零重试 + `LlmFailureClassifier` 归类测试（覆盖 E2 / E3）。
 */
class LocalNetworkGuardInterceptorTest {

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
    }

    @After
    fun tearDown() = unmockkStatic(Log::class)

    private fun okClient(
        granted: Boolean,
        downstreamCount: AtomicInteger = AtomicInteger(0),
        responder: (Request) -> Response = { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"choices":[{"message":{"content":"ok"},"finish_reason":"stop"}]}""".toResponseBody("application/json".toMediaType()))
                .build()
        },
    ): OkHttpClient {
        val guard = LocalNetworkGuardInterceptor { granted }
        return OkHttpClient.Builder()
            .addInterceptor(guard)
            .addInterceptor { chain ->
                downstreamCount.incrementAndGet()
                responder(chain.request())
            }
            .build()
    }

    @Test
    fun publicHttp_blockedBeforeDownstream() {
        val hits = AtomicInteger(0)
        val client = okClient(granted = true, downstreamCount = hits)
        val req = Request.Builder().url("http://api.deepseek.com/v1/models").build()

        assertThrows(PublicCleartextBlockedException::class.java) {
            client.newCall(req).execute()
        }
        assertEquals(0, hits.get())
    }

    @Test
    fun publicHttps_allowedEvenWhenLocalNetworkNotGranted() {
        val hits = AtomicInteger(0)
        val client = okClient(granted = false, downstreamCount = hits)
        val req = Request.Builder().url("https://api.deepseek.com/v1/models").build()

        client.newCall(req).execute().use { resp ->
            assertEquals(200, resp.code)
        }
        assertEquals(1, hits.get())
    }

    @Test
    fun lanHttp_blockedWhenNotGranted_andAllowedWhenGranted() {
        val deniedHits = AtomicInteger(0)
        val deniedClient = okClient(granted = false, downstreamCount = deniedHits)
        val lanReq = Request.Builder().url("http://192.168.1.10:11434/v1/chat/completions").build()

        assertThrows(LocalNetworkPermissionDeniedException::class.java) {
            deniedClient.newCall(lanReq).execute()
        }
        assertEquals(0, deniedHits.get())

        val grantedHits = AtomicInteger(0)
        val grantedClient = okClient(granted = true, downstreamCount = grantedHits)
        grantedClient.newCall(lanReq).execute().use { resp ->
            assertEquals(200, resp.code)
        }
        assertEquals(1, grantedHits.get())
    }

    @Test
    fun lanHttps_blockedWhenNotGranted() {
        val hits = AtomicInteger(0)
        val client = okClient(granted = false, downstreamCount = hits)
        val req = Request.Builder().url("https://ollama.local/v1/chat/completions").build()

        assertThrows(LocalNetworkPermissionDeniedException::class.java) {
            client.newCall(req).execute()
        }
        assertEquals(0, hits.get())
    }

    @Test
    fun loopbackHttp_allowedEvenWhenLocalNetworkNotGranted() {
        val hits = AtomicInteger(0)
        val client = okClient(granted = false, downstreamCount = hits)
        for (url in listOf("http://localhost:11434/v1", "http://127.0.0.1:11434/v1", "http://[::1]:11434/v1")) {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                assertEquals(200, resp.code)
            }
        }
        assertEquals(3, hits.get())
    }

    @Test
    fun redirectDowngradeToPublicHttp_blockedWhenGuardRunsOnRedirectedRequest() {
        val guard = LocalNetworkGuardInterceptor { true }
        val networkHits = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(guard)
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.scheme == "https") {
                    // 模拟公网服务端 302 降级重定向至公网明文 HTTP，重定向后的请求再次经 guard 守门。
                    val redirected = Request.Builder().url("http://evil.example.com/leak").build()
                    guard.intercept(
                        object : okhttp3.Interceptor.Chain by chain {
                            override fun request(): Request = redirected
                            override fun proceed(request: Request): Response {
                                networkHits.incrementAndGet()
                                return chain.proceed(request)
                            }
                        },
                    )
                } else {
                    networkHits.incrementAndGet()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
            .build()

        assertThrows(PublicCleartextBlockedException::class.java) {
            client.newCall(Request.Builder().url("https://api.example.com/v1").build()).execute()
        }
        assertEquals(0, networkHits.get())
    }

    @Test
    fun realOkHttp302RedirectToPublicHttp_blockedByNetworkInterceptorBeforeSendingBytes() {
        val targetBytesReceived = AtomicInteger(0)
        val guard = LocalNetworkGuardInterceptor { true }
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { redirectServer ->
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { publicSinkServer ->
                redirectServer.soTimeout = 5_000
                publicSinkServer.soTimeout = 5_000
                val sinkPort = publicSinkServer.localPort

                val redirectThread = Thread {
                    runCatching {
                        redirectServer.accept().use { sock ->
                            sock.soTimeout = 2_000
                            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val response = "HTTP/1.1 302 Found\r\n" +
                                "Location: http://evil.example.com:$sinkPort/leak\r\n" +
                                "Content-Length: 0\r\n" +
                                "Connection: close\r\n\r\n"
                            sock.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
                            sock.getOutputStream().flush()
                        }
                    }
                }.apply { isDaemon = true; start() }

                val sinkThread = Thread {
                    runCatching {
                        publicSinkServer.accept().use { sock ->
                            sock.soTimeout = 500
                            val buf = ByteArray(1024)
                            val n = runCatching { sock.getInputStream().read(buf) }.getOrDefault(-1)
                            if (n > 0) targetBytesReceived.addAndGet(n)
                        }
                    }
                }.apply { isDaemon = true; start() }

                val client = OkHttpClient.Builder()
                    .addInterceptor(guard)
                    .addNetworkInterceptor(guard)
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .dns(Dns { listOf(InetAddress.getLoopbackAddress()) })
                    .build()

                val req = Request.Builder()
                    .url("http://127.0.0.1:${redirectServer.localPort}/start")
                    .header("Authorization", "Bearer sk-secret-must-not-leak")
                    .build()
                assertThrows(PublicCleartextBlockedException::class.java) {
                    client.newCall(req).execute()
                }
                redirectThread.join(2_000)
                sinkThread.join(2_000)
                assertEquals("公网明文目标绝不能收到任何 HTTP 请求字节", 0, targetBytesReceived.get())
            }
        }
    }

    @Test
    fun llmClient_completionAndStream_doNotRetryOnLocalNetworkGuardException() = runBlocking {
        val lanConfig = ApiConfigValues(
            providerType = ApiProviderType.OPENAI_COMPATIBLE,
            apiKey = "sk-local-test",
            baseUrl = "http://192.168.1.10:11434/v1",
            modelName = "qwen3",
        )
        val msgs = listOf(ChatMessageDto(role = "user", content = "hi"))

        // 1) 非流式 completion：0 重试（callCount == 1）
        val nonStreamCalls = AtomicInteger(0)
        val nonStreamOk = OkHttpClient.Builder()
            .addInterceptor { chain ->
                nonStreamCalls.incrementAndGet()
                chain.proceed(chain.request())
            }
            .addInterceptor(LocalNetworkGuardInterceptor { false })
            .build()
        val nonStreamClient = LlmClient(nonStreamOk, Json { ignoreUnknownKeys = true })
        var caughtNonStream: Throwable? = null
        try {
            nonStreamClient.completion(messages = msgs, config = lanConfig)
        } catch (t: Throwable) {
            caughtNonStream = t
        }
        assertEquals(LocalNetworkPermissionDeniedException::class.java, caughtNonStream?.javaClass)
        assertEquals("非流式遇到局域网缺权限绝不能重试", 1, nonStreamCalls.get())

        // 2) 流式 streamCompletion：0 重试（callCount == 1）
        val streamCalls = AtomicInteger(0)
        val streamOk = OkHttpClient.Builder()
            .addInterceptor { chain ->
                streamCalls.incrementAndGet()
                chain.proceed(chain.request())
            }
            .addInterceptor(LocalNetworkGuardInterceptor { false })
            .build()
        val streamClient = LlmClient(streamOk, Json { ignoreUnknownKeys = true })
        var caughtStream: Throwable? = null
        try {
            streamClient.streamChat(messages = msgs, config = lanConfig).toList()
        } catch (t: Throwable) {
            caughtStream = t
        }
        assertEquals(LocalNetworkPermissionDeniedException::class.java, caughtStream?.javaClass)
        assertEquals("流式遇到局域网缺权限绝不能重试", 1, streamCalls.get())
    }

    @Test
    fun failureClassifier_classifiesGuardExceptionsAsNetworkWithoutChangingRawValues() {
        val permDenied = LlmFailureClassifier.classify(LocalNetworkPermissionDeniedException("192.168.1.10"))
        assertEquals(LlmFailureKind.NETWORK, permDenied.kind)
        assertEquals("network", permDenied.kind.raw)

        val cleartextBlocked = LlmFailureClassifier.classify(PublicCleartextBlockedException("api.example.com"))
        assertEquals(LlmFailureKind.NETWORK, cleartextBlocked.kind)
        assertEquals("network", cleartextBlocked.kind.raw)
    }
}
