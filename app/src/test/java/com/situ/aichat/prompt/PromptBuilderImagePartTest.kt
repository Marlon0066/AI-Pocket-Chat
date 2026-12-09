package com.situ.aichat.prompt

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MessageContentSentinels
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.ui.chat.TurnVisionBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T1-4：图片消息报文装配（`PromptBuilderHistory` 多图合并、`[ImageUrl..., Text]` 顺序、
 * 永久短编号 `#img_<6>`、纯文本借眼【细节】与失败守卫、`finalizeSegments` 多模态 token 核算）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PromptBuilderImagePartTest {

    private val dataUri = "data:image/jpeg;base64,QQ=="
    private val dataUri2 = "data:image/jpeg;base64,QkI="

    private fun imageMessage(
        uuid: String = "a3f8b299-1111",
        content: String = MessageContentSentinels.IMAGE_PLACEHOLDER,
        summary: String = "",
        ts: Long = 1_000L,
        imagePath: String? = "/data/x.jpg",
    ) = MessageEntity(
        messageUUID = uuid,
        conversationUuid = "c1",
        roleRaw = "user",
        content = content,
        timestamp = ts,
        imageRelativePath = imagePath,
        mediaMemorySummary = summary,
    )

    private fun build(
        messages: List<MessageEntity>,
        visionEnabled: Boolean,
        attachments: Map<String, String> = emptyMap(),
        imageDetails: Map<String, String> = emptyMap(),
        failedImageUuids: Set<String> = emptySet(),
        pureTextVisionBridge: Boolean = false,
        segmentSink: MutableList<ContextSegment>? = null,
    ): List<ChatMessageDto> = PromptBuilder.buildMessages(
        character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L),
        sortedMessages = messages,
        userProfile = null,
        appSettings = AppSettings(),
        strings = PromptStrings(RuntimeEnvironment.getApplication()),
        visionEnabled = visionEnabled,
        imageAttachments = attachments,
        imageDetails = imageDetails,
        failedImageUuids = failedImageUuids,
        pureTextVisionBridge = pureTextVisionBridge,
        segmentSink = segmentSink,
    )

    private fun List<ChatMessageDto>.userParts(): List<ChatContentPart>? =
        lastOrNull { it.role == PromptBuilder.ROLE_USER }?.contentParts

    private fun String.stripTrailingTimeTag(): String =
        replace(Regex("""\n<time>[^<\n]{0,60}</time>$"""), "")

    private fun List<ChatMessageDto>.userText(): String =
        lastOrNull { it.role == PromptBuilder.ROLE_USER }?.content.orEmpty().stripTrailingTimeTag()

    // ---------- 挂图路径：[ImageUrl..., Text] + 同轮多图合并 ----------

    @Test
    fun `视觉开启且有附件时_ImageUrl在前Text在后保缓存断点`() {
        val m1 = imageMessage(uuid = "m1")
        val parts = build(listOf(m1), visionEnabled = true, attachments = mapOf("m1" to dataUri)).userParts()
        assertEquals(2, parts?.size)
        assertEquals(ChatContentPart.ImageUrl(dataUri), parts?.get(0))
        assertTrue("Text 段必须在最后以让 OpenRouter 缓存断点包住全部图片", parts?.get(1) is ChatContentPart.Text)
    }

    @Test
    fun `同轮连续多图与配文合并进单条user消息`() {
        val m1 = imageMessage(uuid = "m1", ts = 1_000L)
        val m2 = imageMessage(uuid = "m2", ts = 1_001L)
        val m3 = MessageEntity(
            messageUUID = "m3",
            conversationUuid = "c1",
            roleRaw = "user",
            content = "你看这两张哪张好看",
            timestamp = 1_002L,
        )
        val msgs = build(
            messages = listOf(m1, m2, m3),
            visionEnabled = true,
            attachments = mapOf("m1" to dataUri, "m2" to dataUri2),
        )
        val userMsgs = msgs.filter { it.role == PromptBuilder.ROLE_USER }
        assertEquals("同轮多图+配文应合并为 1 条 user 消息", 1, userMsgs.size)
        val parts = userMsgs.single().contentParts!!
        assertEquals(3, parts.size)
        assertEquals(ChatContentPart.ImageUrl(dataUri), parts[0])
        assertEquals(ChatContentPart.ImageUrl(dataUri2), parts[1])
        val tailText = (parts[2] as ChatContentPart.Text).text
        assertTrue(tailText.endsWith("</time>"))
        assertEquals("你看这两张哪张好看", tailText.stripTrailingTimeTag())
    }

    @Test
    fun `纯图片消息的 text 段不得漏出内部哨兵`() {
        val parts = build(listOf(imageMessage(uuid = "m1")), visionEnabled = true, attachments = mapOf("m1" to dataUri)).userParts()
        val rawText = (parts?.last() as ChatContentPart.Text).text
        assertTrue("在线聊天图片多模态 text 段末尾应带 <time> 尾标：$rawText", rawText.endsWith("</time>"))
        val text = rawText.stripTrailingTimeTag()
        assertFalse("`[图片]` 是内部哨兵，绝不能喂给模型，实际：$text", text.contains("[图片]"))
        assertEquals("发送了一张图片", text)
    }

    @Test
    fun `有配文时 text 段用用户配文`() {
        val parts = build(
            listOf(imageMessage(uuid = "m1", content = "你看这个")),
            visionEnabled = true,
            attachments = mapOf("m1" to dataUri),
        ).userParts()
        val rawText = (parts?.last() as ChatContentPart.Text).text
        assertTrue(rawText.endsWith("</time>"))
        assertEquals("你看这个", rawText.stripTrailingTimeTag())
    }

    // ---------- 历史退场带永久短编号 + 纯文本借眼【细节】与失败守卫 ----------

    @Test
    fun `视觉关闭或退场历史图输出带永久短编号的语义占位`() {
        val msgs = build(listOf(imageMessage(uuid = "a3f8b299-1111", summary = "一只橘猫")), visionEnabled = false)
        assertNull(msgs.userParts())
        assertEquals("发送了一张图片 [#img_a3f8b2]：一只橘猫", msgs.userText())
    }

    @Test
    fun `纯文本备份还原的无路径图片行输出带短编号摘要不漏裸占位`() {
        val restored = imageMessage(uuid = "c0ffee12-0000", summary = "毕业合影", imagePath = null)
        val msgs = build(listOf(restored), visionEnabled = false)
        assertEquals("发送了一张图片 [#img_c0ffee]：毕业合影", msgs.userText())
    }

    @Test
    fun `纯文本借眼模式注入内存细节与失败诚实守卫`() {
        val okMsg = imageMessage(uuid = "111111aa", ts = 1_000L, summary = "简述")
        val failMsg = imageMessage(uuid = "222222bb", ts = 1_001L, summary = "")
        val msgs = build(
            messages = listOf(okMsg, failMsg),
            visionEnabled = false,
            imageDetails = mapOf("111111aa" to "咖啡杯旁放着一块芝士蛋糕，菜单写着32元"),
            failedImageUuids = setOf("222222bb"),
            pureTextVisionBridge = true,
        )
        val userText = msgs.userText()
        assertTrue(userText.contains("咖啡杯旁放着一块芝士蛋糕，菜单写着32元"))
        assertTrue(userText.contains("图片加载失败，暂时看不到画面"))
        val systemText = msgs.filter { it.role == PromptBuilder.ROLE_SYSTEM }.joinToString("\n") { it.content.orEmpty() }
        assertTrue(systemText.contains(TurnVisionBridge.GUARD_NORMAL))
        assertTrue(systemText.contains(TurnVisionBridge.GUARD_FAILED))
    }

    @Test
    fun `窗口外老图在imageDetails或failedImageUuids里但未进窗口时_绝不凭空注入借眼守卫`() {
        val plainOnly = MessageEntity(
            messageUUID = "plain-1",
            conversationUuid = "c1",
            roleRaw = "user",
            content = "今晚吃什么",
            timestamp = 2_000L,
        )
        val msgs = build(
            messages = listOf(plainOnly),
            visionEnabled = false,
            imageDetails = mapOf("old-out-of-window-img" to "200条之前的老照片细节"),
            failedImageUuids = setOf("old-out-of-window-fail"),
            pureTextVisionBridge = true,
        )
        val systemText = msgs.filter { it.role == PromptBuilder.ROLE_SYSTEM }.joinToString("\n") { it.content.orEmpty() }
        assertFalse("窗口内无借眼图时不能凭空注入借眼守卫", systemText.contains(TurnVisionBridge.GUARD_NORMAL))
        assertFalse("窗口内无失败图时不能凭空注入失败守卫", systemText.contains(TurnVisionBridge.GUARD_FAILED))
    }

    @Test
    fun `finalizeSegments 对多模态图片消息核算视觉 Token 而非 0`() {
        val sink = mutableListOf<ContextSegment>()
        build(
            messages = listOf(imageMessage(uuid = "m1"), imageMessage(uuid = "m2", ts = 1_001L)),
            visionEnabled = true,
            attachments = mapOf("m1" to dataUri, "m2" to dataUri2),
            segmentSink = sink,
        )
        val histSeg = sink.first { it.name == "对话历史" }
        assertTrue("2 张图应至少计入 3000 视觉 token，实测 ${histSeg.estimatedTokens}", histSeg.estimatedTokens >= 3000)
    }

    @Test
    fun `无图普通消息装配不变`() {
        val plain = MessageEntity(
            messageUUID = "m2",
            conversationUuid = "c1",
            roleRaw = "user",
            content = "普通一句话",
            timestamp = 1L,
        )
        val msgs = build(listOf(plain), visionEnabled = true, attachments = mapOf("m1" to dataUri))
        assertNull("无图消息不该被挂上 contentParts", msgs.userParts())
        assertEquals("普通一句话", msgs.userText())
    }
}
