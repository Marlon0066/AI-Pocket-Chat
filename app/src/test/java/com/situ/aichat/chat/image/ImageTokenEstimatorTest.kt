package com.situ.aichat.chat.image

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-5：`ImageTokenEstimator` 视觉 Token 估算、长截图识别、极端长宽比护栏与多模态消息核算测试。
 */
class ImageTokenEstimatorTest {

    @Test
    fun `单张图片 Token 估算按面积并钳位在 256 到 2048 之间`() {
        assertEquals(1500, ImageTokenEstimator.estimateImageTokens(0, 0))
        assertEquals(1500, ImageTokenEstimator.estimateImageTokens(-1, 500))
        // 100*100/750 = 13 -> clamp 256
        assertEquals(256, ImageTokenEstimator.estimateImageTokens(100, 100))
        // 1000*750/750 = 1000
        assertEquals(1000, ImageTokenEstimator.estimateImageTokens(1000, 750))
        // 1568*1568/750 = 3278 -> clamp 2048
        assertEquals(2048, ImageTokenEstimator.estimateImageTokens(1568, 1568))
    }

    @Test
    fun `长截图识别要求比例至少3倍且长边至少1500`() {
        assertTrue(ImageTokenEstimator.isLongScreenshot(1080, 3240))
        assertTrue(ImageTokenEstimator.isLongScreenshot(1080, 15000))
        assertTrue(ImageTokenEstimator.isLongScreenshot(4500, 1080))
        // 比例够但尺寸小（如小图标横条 600x100）不算长截图
        assertFalse(ImageTokenEstimator.isLongScreenshot(600, 100))
        // 普通竖图 1080x2400 (2.22x) 不算长截图
        assertFalse(ImageTokenEstimator.isLongScreenshot(1080, 2400))
        assertFalse(ImageTokenEstimator.isLongScreenshot(0, 3000))
    }

    @Test
    fun `极端细长图护栏拒绝短边小于28或比例超20比1`() {
        assertTrue(ImageTokenEstimator.isWithinVisionAspectGuard(1024, 768))
        assertTrue(ImageTokenEstimator.isWithinVisionAspectGuard(28, 560)) // 20:1 边界允许
        assertFalse(ImageTokenEstimator.isWithinVisionAspectGuard(27, 500)) // 短边 < 28
        assertFalse(ImageTokenEstimator.isWithinVisionAspectGuard(50, 1050)) // 21:1 > 20
        assertFalse(ImageTokenEstimator.isWithinVisionAspectGuard(0, 100))
    }

    @Test
    fun `多模态消息核算包含图片与语音视觉估值`() {
        val messages = listOf(
            ChatMessageDto(
                role = "user",
                contentParts = listOf(
                    ChatContentPart.ImageUrl("data:image/jpeg;base64,AAA"),
                    ChatContentPart.ImageUrl("data:image/jpeg;base64,BBB"),
                    ChatContentPart.Text("你看这两张照片"),
                ),
            ),
            ChatMessageDto(
                role = "user",
                contentParts = listOf(
                    ChatContentPart.InputAudio("UklGRg=="),
                ),
            ),
            ChatMessageDto(role = "assistant", content = "好看"),
        )
        val est = ImageTokenEstimator.estimateMessages(messages)
        // 字符数 = "你看这两张照片"(7) + "好看"(2) = 9
        assertEquals(9, est.chars)
        // tokens = 2*1500 + 7 + 500 + 2 = 3509
        assertEquals(3509, est.tokens)
    }

    @Test
    fun `历史消息估算对近窗带图算1500对远窗图按摘要文本算`() {
        val imgMsg = MessageEntity(
            messageUUID = "m1",
            conversationUuid = "c1",
            content = "[图片]",
            roleRaw = "user",
            timestamp = 1L,
            imageRelativePath = "/img/1.jpg",
            mediaMemorySummary = "桌上一杯拿铁咖啡",
        )
        assertEquals(1500, ImageTokenEstimator.estimateHistoryMessageTokens(imgMsg, countAsAttachedImage = true))
        val degraded = ImageTokenEstimator.estimateHistoryMessageTokens(imgMsg, countAsAttachedImage = false)
        assertTrue("退化历史图不应按 1500 算，实测 $degraded", degraded in 8..30)
    }
}
