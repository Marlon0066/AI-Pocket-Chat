package com.situ.aichat.chat.image

import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.local.entity.ChatVisionMode
import com.situ.aichat.data.local.entity.resolveChatVisionMode
import com.situ.aichat.data.model.VisionMode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * T1-2：`resolveChatVisionMode` 三态判定单源测试（NATIVE_VISION / BRIDGE_VISION / NONE）。
 */
class ChatVisionModeTest {

    private fun config(uuid: String, vision: VisionMode, detected: Int = -1) = ApiConfigEntity(
        uuid = uuid,
        providerName = uuid,
        apiKeyId = "key-$uuid",
        baseURL = "https://example.com/v1",
        modelName = "m-$uuid",
        creationDate = 0L,
        visionModeRaw = vision.raw,
        detectedVisionSupport = detected,
    )

    @Test
    fun `聊天配置自带视觉时返回 NATIVE_VISION`() {
        val chat = config("chat", VisionMode.ENABLED)
        val img = config("img", VisionMode.DISABLED)
        val mode = resolveChatVisionMode(
            chatAssignedUuid = "chat",
            imageAssignedUuid = "img",
            all = listOf(chat, img),
            active = img,
        )
        assertEquals(ChatVisionMode.NATIVE_VISION, mode)
    }

    @Test
    fun `聊天纯文本但图片理解配置有视觉时返回 BRIDGE_VISION`() {
        val chat = config("chat", VisionMode.DISABLED)
        val img = config("img", VisionMode.AUTO, detected = 1)
        val mode = resolveChatVisionMode(
            chatAssignedUuid = "chat",
            imageAssignedUuid = "img",
            all = listOf(chat, img),
            active = chat,
        )
        assertEquals(ChatVisionMode.BRIDGE_VISION, mode)
    }

    @Test
    fun `聊天与图片理解均无视觉时返回 NONE`() {
        val textOnly = config("text", VisionMode.AUTO, detected = 0)
        val unknown = config("unk", VisionMode.AUTO, detected = -1)
        val mode = resolveChatVisionMode(
            chatAssignedUuid = "text",
            imageAssignedUuid = "unk",
            all = listOf(textOnly, unknown),
            active = textOnly,
        )
        assertEquals(ChatVisionMode.NONE, mode)
    }

    @Test
    fun `未显式分配时回退 active 默认配置`() {
        val activeVision = config("active", VisionMode.ENABLED)
        assertEquals(
            ChatVisionMode.NATIVE_VISION,
            resolveChatVisionMode(null, null, listOf(activeVision), activeVision),
        )
        assertEquals(
            ChatVisionMode.NONE,
            resolveChatVisionMode(null, null, emptyList(), null),
        )
    }
}
