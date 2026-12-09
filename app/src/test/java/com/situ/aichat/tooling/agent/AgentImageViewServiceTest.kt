package com.situ.aichat.tooling.agent

import com.situ.aichat.chat.image.ImageShortId
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.MaxOutputLength
import com.situ.aichat.data.model.ThinkingBudgetLevel
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-5（图纸 §7 / E6）：验证 `view_image` 短编号与关键词定位（严格按角色隔离）、
 * 极端长宽比护栏、统一视觉子调用（`LogSource.IMAGE_UNDERSTANDING` 返回纯文本）、
 * 原图缺失回退 `mediaMemorySummary` 及超时/报错兜底文案。
 */
class AgentImageViewServiceTest {

    private fun visionConfig(model: String = "gpt-4o", vision: Boolean = true) = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "sk-test",
        baseUrl = "https://api.example.com/v1",
        modelName = model,
        thinkingBudgetLevel = ThinkingBudgetLevel.AUTO,
        isThinkingModel = false,
        maxOutputLength = MaxOutputLength.AUTO,
        visionEnabled = vision,
    )

    @Test fun locates_by_short_id_and_routes_to_image_understanding_subcall() = runTest {
        val messageDao = mockk<MessageDao>()
        val apiConfigRepo = mockk<ApiConfigRepository>()
        val contextLog = mockk<ContextLogService>()

        val imgMsg = MessageEntity(
            messageUUID = "a1b2c3d4-1111-2222-3333-444444444444",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = "[图片]",
            timestamp = 1_765_000_000_000L,
            imageRelativePath = "/app/files/content_images/menu.jpg",
            mediaMemorySummary = "咖啡馆桌上的手写菜单",
        )
        coEvery { messageDao.findImageMessagesForCharacter("char-a", AgentImageViewService.IMAGE_SCAN_LIMIT) } returns listOf(imgMsg)
        // CHAT 纯文本无视觉 → 自动路由至 IMAGE_UNDERSTANDING 视觉模型
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns visionConfig("deepseek-chat", vision = false)
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING) } returns visionConfig("qwen-vl-max", vision = true)

        val capturedMessages = slot<List<ChatMessageDto>>()
        coEvery {
            contextLog.completion(
                source = LogSource.IMAGE_UNDERSTANDING,
                characterName = "阿川",
                config = any(),
                messages = capture(capturedMessages),
                temperature = AgentImageViewService.VIEW_IMAGE_TEMPERATURE,
                maxTokens = AgentImageViewService.VIEW_IMAGE_MAX_TOKENS,
                responseFormat = any(),
                segments = any(),
                onFinishReason = any(),
                cacheControlMode = any(),
            )
        } returns "<think>观察中</think>菜单第二行写着「桂花燕麦拿铁 32元」。"

        val service = AgentImageViewService(
            messageDao = messageDao,
            apiConfigRepository = apiConfigRepo,
            contextLog = contextLog,
            readDimensions = { 1080 to 1440 },
            loadDataUri = { "data:image/jpeg;base64,AAAA" },
        )

        val out = service.viewImage(
            characterUuid = "char-a",
            characterName = "阿川",
            args = ViewImageArgs(imageId = ImageShortId.of(imgMsg.messageUUID), query = null, question = "菜单第二行写了什么价格？"),
        )

        assertEquals("菜单第二行写着「桂花燕麦拿铁 32元」。", out)
        assertEquals(2, capturedMessages.captured.size)
        assertEquals(AgentImageViewService.VISION_SUBCALL_SYSTEM_PROMPT, capturedMessages.captured[0].content)
        val userParts = capturedMessages.captured[1].contentParts!!
        assertTrue(userParts[0] is ChatContentPart.ImageUrl)
        assertTrue((userParts[1] as ChatContentPart.Text).text.contains("菜单第二行写了什么价格？"))
        coVerify(exactly = 0) { messageDao.findImageMessagesForCharacter("char-b", any()) }
    }

    @Test fun falls_back_to_summary_when_file_missing_or_aspect_ratio_exceeded() = runTest {
        val messageDao = mockk<MessageDao>()
        val apiConfigRepo = mockk<ApiConfigRepository>()
        val contextLog = mockk<ContextLogService>()

        val restoredOnly = MessageEntity(
            messageUUID = "f0e1d2c3-0000-0000-0000-000000000001",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = "[图片]",
            timestamp = 1_765_000_000_000L,
            imageRelativePath = null,
            mediaMemorySummary = "一只戴着蓝围巾的橘猫",
        )
        val extremeAspect = MessageEntity(
            messageUUID = "11223344-0000-0000-0000-000000000002",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = "[图片]",
            timestamp = 1_765_000_010_000L,
            imageRelativePath = "/app/files/ultra_long.jpg",
            mediaMemorySummary = "很长的聊天记录拼图",
        )
        coEvery { messageDao.findImageMessagesForCharacter("char-a", any()) } returns listOf(restoredOnly, extremeAspect)

        // 1) 纯文本备份还原的无文件老图 → 按关键词命中并回退 mediaMemorySummary
        val missingFileService = AgentImageViewService(
            messageDao = messageDao,
            apiConfigRepository = apiConfigRepo,
            contextLog = contextLog,
            readDimensions = { null },
            loadDataUri = { null },
        )
        val restoredOut = missingFileService.viewImage(
            characterUuid = "char-a",
            characterName = "阿川",
            args = ViewImageArgs(imageId = null, query = "蓝围巾橘猫", question = "围巾是什么花纹？"),
        )
        assertTrue("无文件时应回退简述: $restoredOut", restoredOut.contains("原图文件已不在本地") && restoredOut.contains("橘猫"))

        // 2) 极端长宽比（50x2000，比值 40:1 > 20:1）→ 护栏拦下不调视觉接口，回退简述
        val aspectService = AgentImageViewService(
            messageDao = messageDao,
            apiConfigRepository = apiConfigRepo,
            contextLog = contextLog,
            readDimensions = { 50 to 2000 },
            loadDataUri = { "data:image/jpeg;base64,BBBB" },
        )
        val aspectOut = aspectService.viewImage(
            characterUuid = "char-a",
            characterName = "阿川",
            args = ViewImageArgs(imageId = ImageShortId.of(extremeAspect.messageUUID), query = null, question = "最底下写了什么？"),
        )
        assertTrue("超比图应被护栏拦截并回退简述: $aspectOut", aspectOut.contains("长宽比例超出视觉接口安全范围") && aspectOut.contains("拼图"))
        coVerify(exactly = 0) { contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test fun returns_honest_fallback_on_vision_error() = runTest {
        val messageDao = mockk<MessageDao>()
        val apiConfigRepo = mockk<ApiConfigRepository>()
        val contextLog = mockk<ContextLogService>()

        val imgMsg = MessageEntity(
            messageUUID = "deadbeef-1111-2222-3333-444444444444",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = "[图片]",
            timestamp = 1_765_000_000_000L,
            imageRelativePath = "/app/files/photo.jpg",
            mediaMemorySummary = "窗边晚霞",
        )
        coEvery { messageDao.findImageMessagesForCharacter("char-a", any()) } returns listOf(imgMsg)
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns visionConfig("gpt-4o", vision = true)
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } throws RuntimeException("upstream 502")

        val service = AgentImageViewService(
            messageDao = messageDao,
            apiConfigRepository = apiConfigRepo,
            contextLog = contextLog,
            readDimensions = { 800 to 600 },
            loadDataUri = { "data:image/jpeg;base64,CCCC" },
        )

        val out = service.viewImage(
            characterUuid = "char-a",
            characterName = "阿川",
            args = ViewImageArgs(imageId = "#img_deadbe", query = null, question = "云是什么颜色？"),
        )
        assertEquals(
            "当前未能成功查看原图（视觉接口超时或不可用）。请自然告诉对方这张照片暂时没刷出来，绝不要编造图片内容。",
            out,
        )
    }
}
