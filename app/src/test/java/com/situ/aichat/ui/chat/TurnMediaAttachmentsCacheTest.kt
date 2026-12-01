package com.situ.aichat.ui.chat

import android.util.Base64
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiConfigValues
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * T1-5（热聊缓存冻结与闲时无损收口 §7 · E18）：
 * 黑盒实证 `TurnMediaAttachments` 进程内 6 槽 LRU 缓存：
 * 首轮编码入缓存 → 原地替换磁盘字节但保持原 mtime → 连续 4 轮仍返回首轮缓存值（证明零读盘重编）→
 * 更新文件 mtime → 自动失效并读出新字节重编。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TurnMediaAttachmentsCacheTest {

    private lateinit var tempImage: File
    private lateinit var tempAudio: File
    private val initialMtime = 1_700_000_000_000L

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        apiKey = "k",
        modelName = "gpt-4o",
        visionEnabled = true,
        audioInputEnabled = true,
    )

    @Before
    fun setUp() {
        TurnMediaAttachments.clearCacheForTest()
        tempImage = File.createTempFile("hot_session_img_", ".jpg").apply {
            writeBytes("img-v1".toByteArray())
            setLastModified(initialMtime)
        }
        tempAudio = File.createTempFile("hot_session_aud_", ".wav").apply {
            writeBytes("aud-v1".toByteArray())
            setLastModified(initialMtime)
        }
    }

    @After
    fun tearDown() {
        TurnMediaAttachments.clearCacheForTest()
        tempImage.delete()
        tempAudio.delete()
    }

    @Test
    fun `同路径同mtime图片连续5轮仅编码1次_mtime变化自动重读`() = runBlocking {
        val v1Uri = "data:image/jpeg;base64," + Base64.encodeToString("img-v1".toByteArray(), Base64.NO_WRAP)
        val v2Uri = "data:image/jpeg;base64," + Base64.encodeToString("img-v2".toByteArray(), Base64.NO_WRAP)
        val history = listOf(
            MessageEntity(
                messageUUID = "m1",
                conversationUuid = "conv1",
                roleRaw = "user",
                content = "[图片]",
                timestamp = 1000L,
                imageRelativePath = tempImage.absolutePath,
            ),
        )

        val first = TurnMediaAttachments.images(history, config, inOfflineMode = false, currentOfflineSessionId = null)
        assertEquals(v1Uri, first["m1"])

        // 替换磁盘内容但保留原 mtime：命中缓存应持续返回 v1Uri（零读盘重编）
        tempImage.writeBytes("img-v2".toByteArray())
        tempImage.setLastModified(initialMtime)
        repeat(4) {
            val cached = TurnMediaAttachments.images(history, config, inOfflineMode = false, currentOfflineSessionId = null)
            assertEquals("同 mtime 必须命中缓存不重读磁盘", v1Uri, cached["m1"])
        }

        // 更新 mtime 后缓存自动失效，重读得到 v2Uri
        tempImage.setLastModified(initialMtime + 5_000L)
        val refreshed = TurnMediaAttachments.images(history, config, inOfflineMode = false, currentOfflineSessionId = null)
        assertEquals(v2Uri, refreshed["m1"])
    }

    @Test
    fun `同路径同mtime语音连续5轮仅读盘编码1次_mtime变化自动重读`() = runBlocking {
        val v1B64 = Base64.encodeToString("aud-v1".toByteArray(), Base64.NO_WRAP)
        val v2B64 = Base64.encodeToString("aud-v2".toByteArray(), Base64.NO_WRAP)
        val history = listOf(
            MessageEntity(
                messageUUID = "v1",
                conversationUuid = "conv1",
                roleRaw = "user",
                content = "在吗",
                timestamp = 2000L,
                isVoiceMessage = true,
                audioRelativePath = tempAudio.absolutePath,
            ),
        )

        val first = TurnMediaAttachments.audio(history, config, inOfflineMode = false, currentOfflineSessionId = null)
        assertEquals(v1B64, first["v1"])

        tempAudio.writeBytes("aud-v2".toByteArray())
        tempAudio.setLastModified(initialMtime)
        repeat(4) {
            val cached = TurnMediaAttachments.audio(history, config, inOfflineMode = false, currentOfflineSessionId = null)
            assertEquals("同 mtime 必须命中缓存不重读磁盘", v1B64, cached["v1"])
        }

        tempAudio.setLastModified(initialMtime + 9_000L)
        val refreshed = TurnMediaAttachments.audio(history, config, inOfflineMode = false, currentOfflineSessionId = null)
        assertEquals(v2B64, refreshed["v1"])
    }
}
