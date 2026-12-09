package com.situ.aichat.ui.chat

import android.util.Log
import com.situ.aichat.chat.image.ImageDetailCache
import com.situ.aichat.chat.image.ImageMemorySummaryService
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.util.ContentImageStore
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-2：多模态模型 A ↔ 纯文本模型 B 双向热切换测试（E3, E4）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImageModelHotSwitchTest {

    private val apiConfigRepo = mockk<ApiConfigRepository>()
    private val messageDao = mockk<MessageDao>(relaxed = true)
    private val contextLog = mockk<ContextLogService>()
    private val cache = ImageDetailCache()

    private val visionModelA = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k-a",
        baseUrl = "https://a.test",
        modelName = "gpt-4o",
        visionEnabled = true,
    )
    private val textModelB = ApiConfigValues(
        providerType = ApiProviderType.DEEPSEEK,
        apiKey = "k-b",
        baseUrl = "https://b.test",
        modelName = "deepseek-chat",
        visionEnabled = false,
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        mockkObject(ContentImageStore)
        coEvery { ContentImageStore.loadAsDataUri(any()) } returns "data:image/jpeg;base64,AAAA"
        coEvery { ContentImageStore.readDimensions(any()) } returns (1200 to 900)
        coEvery { messageDao.updateMediaMemorySummary(any(), any()) } just Runs
        cache.clear()
    }

    @After
    fun tearDown() {
        unmockkObject(ContentImageStore)
        unmockkStatic(Log::class)
    }

    private fun msg(uuid: String, summary: String = "") = MessageEntity(
        messageUUID = uuid,
        conversationUuid = "conv-1",
        roleRaw = "user",
        content = "[图片]",
        timestamp = 1L,
        imageRelativePath = "/img/$uuid.jpg",
        mediaMemorySummary = summary,
    )

    @Test
    fun `E3_多模态A时期双层识图落缓存后_热切纯文本B零额外请求即用完整细节`() = runTest {
        // 阶段 1：默认/图片理解未配视觉，仅 CHAT 是多模态模型 A；双层识图仍应回退 CHAT 成功产出简述+细节
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns textModelB
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns visionModelA
        coEvery { contextLog.completion(any(), any(), any(), any(), any(), any(), any()) } returns
            "【简述】桌上一块草莓奶油蛋糕与两支点亮的蜡烛。\n【细节】白色瓷盘上放着三角草莓奶油蛋糕，顶部插着两支金色细蜡烛，背景是暖黄色餐桌。"

        val summaryService = ImageMemorySummaryService(apiConfigRepo, messageDao, contextLog, cache)
        val brief = summaryService.summarize("img-a1", "/img/img-a1.jpg", "小雨")
        assertEquals("桌上一块草莓奶油蛋糕与两支点亮的蜡烛。", brief)
        assertTrue(cache.get("img-a1")?.detail?.contains("金色细蜡烛") == true)

        // 阶段 2：用户热切为无独立识图的纯文本模型 B，准备下一轮上下文
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns textModelB
        val bridge = TurnVisionBridge(apiConfigRepo, summaryService, cache)
        val result = bridge.prepareForTurn(
            history = listOf(msg("img-a1", summary = brief)),
            turnUserMessageUuids = setOf("next-text"),
            chatConfigHasVision = false,
            conversationUuid = "conv-1",
            characterUuid = "char-1",
            characterName = "小雨",
        )

        assertTrue(result.pureTextVisionBridge)
        assertTrue(result.imageDetails["img-a1"]?.contains("金色细蜡烛") == true)
        // 仅在阶段 1 调用过 1 次 completion，阶段 2 零额外识图调用
        coVerify(exactly = 1) { contextLog.completion(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `E4_模型A发图未出细节就切纯文本B且配了视觉眼睛_当轮自动同步补看`() = runTest {
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionModelA
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns textModelB
        coEvery { contextLog.completion(any(), any(), any(), any(), any(), any(), any()) } returns
            "【简述】一只蹲在书桌旁的银渐层猫咪。\n【细节】银渐层短毛猫睁着圆圆的绿色眼睛蹲在笔记本电脑旁边，桌上有一盏米色台灯。"

        val summaryService = ImageMemorySummaryService(apiConfigRepo, messageDao, contextLog, cache)
        val bridge = TurnVisionBridge(apiConfigRepo, summaryService, cache)

        // 当轮图片 img-pending 在缓存中为空 → 同步补看
        val result = bridge.prepareForTurn(
            history = listOf(msg("img-pending")),
            turnUserMessageUuids = setOf("img-pending"),
            chatConfigHasVision = false,
            conversationUuid = "conv-1",
            characterUuid = "char-1",
            characterName = "小雨",
        )

        assertTrue(result.pureTextVisionBridge)
        assertTrue(result.imageDetails["img-pending"]?.contains("银渐层短毛猫") == true)
        assertFalse("img-pending" in result.failedImageUuids)
        coVerify(exactly = 1) { messageDao.updateMediaMemorySummary("img-pending", "一只蹲在书桌旁的银渐层猫咪。") }
    }

    @Test
    fun `识图失败时绝不覆写清空DB已有有效摘要`() = runTest {
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionModelA
        coEvery { contextLog.completion(any(), any(), any(), any(), any(), any(), any()) } throws RuntimeException("502")

        val summaryService = ImageMemorySummaryService(apiConfigRepo, messageDao, contextLog, cache)
        val out = summaryService.summarizeWithFocus("img-existing", "/img/existing.jpg", "小雨")
        assertEquals(null, out)
        assertTrue(cache.get("img-existing")?.failed == true)
        coVerify(exactly = 0) { messageDao.updateMediaMemorySummary(any(), any()) }
    }

    @Test
    fun `极端细长图命中护栏直接短路不发上游视觉请求防400`() = runTest {
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionModelA
        coEvery { ContentImageStore.readDimensions("/img/thin.jpg") } returns (20 to 1600)

        val summaryService = ImageMemorySummaryService(apiConfigRepo, messageDao, contextLog, cache)
        val out = summaryService.summarizeWithFocus("img-thin", "/img/thin.jpg", "小雨")
        assertEquals(null, out)
        assertTrue(cache.get("img-thin")?.failed == true)
        coVerify(exactly = 0) { contextLog.completion(any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { messageDao.updateMediaMemorySummary(any(), any()) }
    }
}
