package com.situ.aichat.ui.chat

import android.util.Log
import com.situ.aichat.chat.image.DualImageSummary
import com.situ.aichat.chat.image.ImageDetailCache
import com.situ.aichat.chat.image.ImageMemorySummaryService
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ApiConfigRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-1 & T2-3：`TurnVisionBridge` 纯文本借眼并发识图（带焦点）、结果写缓存/回调与 12s 超时/报错诚实失败态。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TurnVisionBridgeTest {

    private val apiConfigRepo = mockk<ApiConfigRepository>()
    private val summaryService = mockk<ImageMemorySummaryService>()
    private val cache = ImageDetailCache()

    private val visionConfig = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k",
        baseUrl = "https://example.test",
        modelName = "vision-eye",
        visionEnabled = true,
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        cache.clear()
    }

    @After
    fun tearDown() = unmockkStatic(Log::class)

    private fun bridge() = TurnVisionBridge(apiConfigRepo, summaryService, cache)

    private fun msg(
        uuid: String,
        content: String = "[图片]",
        imagePath: String? = "/img/$uuid.jpg",
        summary: String = "",
    ) = MessageEntity(
        messageUUID = uuid,
        conversationUuid = "conv-1",
        roleRaw = "user",
        content = content,
        timestamp = 1L,
        imageRelativePath = imagePath,
        mediaMemorySummary = summary,
    )

    @Test
    fun `原生视觉模式零等待且不注入细节`() = runTest {
        val result = bridge().prepareForTurn(
            history = listOf(msg("m1")),
            turnUserMessageUuids = setOf("m1"),
            chatConfigHasVision = true,
            conversationUuid = "conv-1",
            characterUuid = "char-1",
            characterName = "小雨",
        )
        assertFalse(result.pureTextVisionBridge)
        assertTrue(result.imageDetails.isEmpty())
        assertTrue(result.failedImageUuids.isEmpty())
        coVerify(exactly = 0) { summaryService.summarizeWithFocus(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `T2-1_纯文本借眼并发看图并传递本轮配文焦点与触发嵌入回调`() = runTest {
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionConfig
        val capturedFocus = mutableListOf<String?>()
        val readyUuids = mutableListOf<String>()

        coEvery {
            summaryService.summarizeWithFocus(any(), any(), any(), any(), any(), any())
        } coAnswers {
            val uuid = firstArg<String>()
            val focus = arg<String?>(3)
            capturedFocus += focus
            val detail = "清晰细节_$uuid：菜单上拿铁32元"
            cache.putSuccess(uuid, detail)
            DualImageSummary(brief = "菜单简述_$uuid", detail = detail)
        }

        val history = listOf(
            msg("img-1"),
            msg("img-2"),
            msg("txt-1", content = "帮我看看哪杯最便宜", imagePath = null),
        )
        val result = bridge().prepareForTurn(
            history = history,
            turnUserMessageUuids = setOf("img-1", "img-2", "txt-1"),
            chatConfigHasVision = false,
            conversationUuid = "conv-1",
            characterUuid = "char-1",
            characterName = "小雨",
            onSummaryReady = { readyUuids += it },
        )

        assertTrue(result.pureTextVisionBridge)
        assertEquals(listOf("帮我看看哪杯最便宜", "帮我看看哪杯最便宜"), capturedFocus)
        assertEquals("清晰细节_img-1：菜单上拿铁32元", result.imageDetails["img-1"])
        assertEquals("清晰细节_img-2：菜单上拿铁32元", result.imageDetails["img-2"])
        assertEquals(setOf("img-1", "img-2"), readyUuids.toSet())
        assertTrue(result.failedImageUuids.isEmpty())
    }

    @Test
    fun `T2-3_识图超时12秒标记失败态不死锁并开启诚实守卫`() = runTest {
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionConfig
        coEvery {
            summaryService.summarizeWithFocus(any(), any(), any(), any(), any(), any())
        } coAnswers {
            delay(TurnVisionBridge.BRIDGE_VISION_TIMEOUT_MS + 5_000L)
            DualImageSummary("晚了", "晚了")
        }

        val result = bridge().prepareForTurn(
            history = listOf(msg("slow-1")),
            turnUserMessageUuids = setOf("slow-1"),
            chatConfigHasVision = false,
            conversationUuid = "conv-1",
            characterUuid = "char-1",
            characterName = "小雨",
        )

        assertTrue(result.pureTextVisionBridge)
        assertTrue("超时图必须记入 failedImageUuids", "slow-1" in result.failedImageUuids)
        assertTrue(cache.get("slow-1")?.failed == true)
        assertFalse(result.imageDetails.containsKey("slow-1"))
    }

    @Test
    fun `T2-3_识图抛异常标记失败态不影响同批其余成功图片`() = runTest {
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionConfig
        coEvery {
            summaryService.summarizeWithFocus("ok-1", any(), any(), any(), any(), any())
        } coAnswers {
            cache.putSuccess("ok-1", "窗台上的橘猫正晒太阳")
            DualImageSummary("窗台橘猫", "窗台上的橘猫正晒太阳")
        }
        coEvery {
            summaryService.summarizeWithFocus("bad-1", any(), any(), any(), any(), any())
        } throws RuntimeException("502 Bad Gateway")

        val result = bridge().prepareForTurn(
            history = listOf(msg("ok-1"), msg("bad-1")),
            turnUserMessageUuids = setOf("ok-1", "bad-1"),
            chatConfigHasVision = false,
            conversationUuid = "conv-1",
            characterUuid = "char-1",
            characterName = "小雨",
        )

        assertTrue(result.pureTextVisionBridge)
        assertEquals("窗台上的橘猫正晒太阳", result.imageDetails["ok-1"])
        assertTrue("bad-1" in result.failedImageUuids)
        assertEquals(12_000L, TurnVisionBridge.BRIDGE_VISION_TIMEOUT_MS)
        assertEquals(3, TurnVisionBridge.BRIDGE_MAX_CONCURRENCY)
    }

    @Test
    fun `线上回合隔离过滤掉线下模式图片_不占名额不误触发借眼`() = runTest {
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionConfig
        cache.putSuccess("offline-img", "线下老图的细节")
        val offlineMsg = msg("offline-img").copy(isOfflineMode = true, offlineSessionId = "s-1")
        val onlineText = msg("online-txt", content = "回到线上了", imagePath = null)

        val result = bridge().prepareForTurn(
            history = listOf(offlineMsg, onlineText),
            turnUserMessageUuids = setOf("online-txt"),
            chatConfigHasVision = false,
            conversationUuid = "conv-1",
            characterUuid = "char-1",
            characterName = "小雨",
            inOfflineMode = false,
            currentOfflineSessionId = null,
        )

        assertFalse("线上模式不应把线下图片带入借眼守卫", result.pureTextVisionBridge)
        assertTrue(result.imageDetails.isEmpty())
    }
}
