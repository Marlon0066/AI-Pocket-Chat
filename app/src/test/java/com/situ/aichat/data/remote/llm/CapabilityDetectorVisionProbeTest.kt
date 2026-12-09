package com.situ.aichat.data.remote.llm

import android.util.Log
import com.situ.aichat.data.model.ApiProviderType
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.Base64
import javax.imageio.ImageIO
import java.io.ByteArrayInputStream

/**
 * T1-8：视觉能力探针升级测试（64×64 JPG 载荷、思考模型 max_tokens=256 / 标准 32、429/5xx/超时返 -1）。
 */
class CapabilityDetectorVisionProbeTest {

    private val requests = mutableListOf<String>()

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        requests.clear()
    }

    @After
    fun tearDown() = unmockkStatic(Log::class)

    private fun config(isThinking: Boolean = false) = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k",
        baseUrl = "https://example.test",
        modelName = "vision-model",
        isThinkingModel = isThinking,
    )

    private fun detectorResponding(vararg responses: Pair<Int, String>): CapabilityDetector {
        val queue = responses.toMutableList()
        val ok = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            requests.add(Buffer().also { req.body?.writeTo(it) }.readUtf8())
            val (code, body) = queue.removeAt(0)
            Response.Builder()
                .request(req).protocol(Protocol.HTTP_1_1).code(code).message("M")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        return CapabilityDetector(ok, Json { ignoreUnknownKeys = true })
    }

    @Test
    fun `静态视觉探针是合法64x64基线JPEG`() {
        val url = CapabilityDetector.PROBE_JPG_64_DATA_URL
        assertTrue(url.startsWith("data:image/jpeg;base64,"))
        val bytes = Base64.getDecoder().decode(url.removePrefix("data:image/jpeg;base64,"))
        val img = ImageIO.read(ByteArrayInputStream(bytes))
        assertEquals(64, img.width)
        assertEquals(64, img.height)
    }

    @Test
    fun `标准模型视觉探针发送64x64JPG且max_tokens为32`() = runBlocking {
        val detector = detectorResponding(
            200 to """{"choices":[{"message":{"role":"assistant","content":"A circle"}}]}""",
        )
        assertEquals(1, detector.detectVisionSupport(config(isThinking = false)))
        assertTrue(requests.single().contains("data:image/jpeg;base64,"))
        assertTrue(requests.single().contains("\"max_tokens\":32"))
    }

    @Test
    fun `思考模型视觉探针放宽max_tokens为256且仅返回reasoning_content也判支持`() = runBlocking {
        val detector = detectorResponding(
            200 to """{"choices":[{"message":{"role":"assistant","content":"","reasoning_content":"I see a warm circle"}}]}""",
        )
        assertEquals(1, detector.detectVisionSupport(config(isThinking = true)))
        assertTrue(requests.single().contains("\"max_tokens\":256"))
    }

    @Test
    fun `400与422判不支持_429与5xx与网络异常判未知不误杀`() = runBlocking {
        assertEquals(0, detectorResponding(400 to """{"error":{"message":"image not supported"}}""").detectVisionSupport(config()))
        assertEquals(0, detectorResponding(422 to """{"error":{"message":"unprocessable"}}""").detectVisionSupport(config()))
        assertEquals(-1, detectorResponding(429 to """{"error":{"message":"rate limit"}}""").detectVisionSupport(config()))
        assertEquals(-1, detectorResponding(502 to """{"error":"bad gateway"}""").detectVisionSupport(config()))
        assertEquals(-1, detectorResponding(408 to """{"error":"timeout"}""").detectVisionSupport(config()))

        val throwingClient = OkHttpClient.Builder().addInterceptor {
            throw IOException("timeout")
        }.build()
        val throwingDetector = CapabilityDetector(throwingClient, Json { ignoreUnknownKeys = true })
        assertEquals(-1, throwingDetector.detectVisionSupport(config()))
    }
}
