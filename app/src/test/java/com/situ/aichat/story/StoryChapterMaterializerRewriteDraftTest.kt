package com.situ.aichat.story

import android.util.Log
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.repository.StoryRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 「上一版」单槽的落库编排行为测试（纯正文单口 [StoryChapterMaterializer.materializePureProseChapter] + [StoryChapterMaterializer.prepareRewrite]）。
 */
class StoryChapterMaterializerRewriteDraftTest {

    private lateinit var storyRepository: StoryRepository
    private lateinit var materializer: StoryChapterMaterializer

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        storyRepository = mockk(relaxed = true)
        materializer = StoryChapterMaterializer(storyRepository)
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    private fun story(
        rewriteInstruction: String? = null,
        pendingRewriteDraftJson: String? = null,
    ) = StoryEntity(
        id = "s1",
        title = "故事",
        storySummary = "旧摘要",
        storyBible = "旧圣经",
        rewriteInstruction = rewriteInstruction,
        pendingRewriteDraftJson = pendingRewriteDraftJson,
    )

    private suspend fun materialize(chapterNumber: Int, story: StoryEntity, nowMillis: Long = 1L) =
        materializer.materializePureProseChapter(
            rawTitle = "第一章",
            rawBody = "正文内容。",
            sentUserPrompt = "继续推进。",
            chapterNumber = chapterNumber,
            story = story,
            nowMillis = nowMillis,
        )

    private fun chapterRow(id: String, number: Int, content: String = "第${number}章正文") =
        StoryChapterEntity(
            id = id, storyId = "s1", chapterNumber = number, title = "第${number}章",
            content = content, chapterSummary = "第${number}章摘要", userChoice = "选项A",
        )

    @Test
    fun E1_正常续章_新章槽为null且不清中转位() = runBlocking {
        val slot = slot<StoryChapterEntity>()
        coEvery { storyRepository.insertChapter(capture(slot)) } just Runs

        materialize(chapterNumber = 2, story = story())

        assertNull("正常续章不该有上一版可回翻", slot.captured.previousDraftJson)
        coVerify(exactly = 0) { storyRepository.clearPendingRewriteDraft(any()) }
    }

    @Test
    fun E1_有残留中转位但非重写中_仍不挂槽() = runBlocking {
        val slot = slot<StoryChapterEntity>()
        coEvery { storyRepository.insertChapter(capture(slot)) } just Runs
        val s = story(rewriteInstruction = null, pendingRewriteDraftJson = """{"title":"陈年残留"}""")

        materialize(chapterNumber = 3, story = s)

        assertNull("消费守卫要求 rewriteInstruction != null", slot.captured.previousDraftJson)
        coVerify(exactly = 0) { storyRepository.clearPendingRewriteDraft(any()) }
    }

    @Test
    fun E2_重写准备_先存快照后删章() = runBlocking {
        val ch2 = chapterRow("c2", 2)
        coEvery { storyRepository.getChapterMetaBefore("s1", 2) } returns chapterRow("c1", 1)

        materializer.prepareRewrite(story(), latestChapter = ch2, instruction = "改温柔点", nowMillis = 5L)

        coVerifyOrder {
            storyRepository.setPendingRewriteDraft("s1", any())
            storyRepository.deleteChapter("c2")
        }
    }

    @Test
    fun E2_重写准备_存的快照就是被删那一章() = runBlocking {
        val ch2 = chapterRow("c2", 2, content = "被重写掉的正文")
        coEvery { storyRepository.getChapterMetaBefore("s1", 2) } returns chapterRow("c1", 1)
        val jsonSlot = slot<String>()
        coEvery { storyRepository.setPendingRewriteDraft("s1", capture(jsonSlot)) } just Runs

        materializer.prepareRewrite(story(), latestChapter = ch2, instruction = null, nowMillis = 5L)

        assertEquals(
            "接力棒里装的必须是被删那一章的字段",
            StoryChapterDraft.fromEntity(ch2),
            StoryChapterDraft.decode(jsonSlot.captured),
        )
    }

    @Test
    fun E2_重写产物_挂槽并清中转位() = runBlocking {
        val slot = slot<StoryChapterEntity>()
        coEvery { storyRepository.insertChapter(capture(slot)) } just Runs
        val pending = StoryChapterDraft.encode(StoryChapterDraft.fromEntity(chapterRow("c2", 2, content = "旧正文")))
        val s = story(rewriteInstruction = "改温柔点", pendingRewriteDraftJson = pending)

        materialize(chapterNumber = 2, story = s)

        assertEquals("重写产物必须带着重写前那一版", pending, slot.captured.previousDraftJson)
        coVerify(exactly = 1) { storyRepository.clearPendingRewriteDraft("s1") }
    }

    @Test
    fun E2_挂槽随插章一次写入_清中转位在插章之后() = runBlocking {
        val pending = """{"title":"旧标题","content":"旧正文"}"""
        val s = story(rewriteInstruction = "", pendingRewriteDraftJson = pending)

        materialize(chapterNumber = 2, story = s)

        coVerifyOrder {
            storyRepository.insertChapter(match { it.previousDraftJson == pending })
            storyRepository.clearPendingRewriteDraft("s1")
        }
    }

    @Test
    fun E2_空串重写指令也算重写中() = runBlocking {
        val slot = slot<StoryChapterEntity>()
        coEvery { storyRepository.insertChapter(capture(slot)) } just Runs
        val pending = """{"title":"旧标题"}"""

        materialize(
            chapterNumber = 2,
            story = story(rewriteInstruction = "", pendingRewriteDraftJson = pending),
        )

        assertEquals(pending, slot.captured.previousDraftJson)
    }

    @Test
    fun E4_重写失败后改手动推进_快照仍挂上() = runBlocking {
        val slot = slot<StoryChapterEntity>()
        coEvery { storyRepository.insertChapter(capture(slot)) } just Runs
        val pending = """{"title":"重写前的那一版"}"""
        val s = story(rewriteInstruction = "改温柔点", pendingRewriteDraftJson = pending)

        materialize(chapterNumber = 2, story = s, nowMillis = 9L)

        assertEquals("一次失败不该让旧稿丢失", pending, slot.captured.previousDraftJson)
    }

    @Test
    fun E8_连续两次重写_中转位存最近一次重写前的稿() = runBlocking {
        val first = chapterRow("c2", 2, content = "第一次重写前的正文")
        val second = chapterRow("c3", 2, content = "第二次重写前的正文")
        coEvery { storyRepository.getChapterMetaBefore("s1", 2) } returns chapterRow("c1", 1)
        val jsonSlot = mutableListOf<String?>()
        coEvery { storyRepository.setPendingRewriteDraft("s1", captureNullable(jsonSlot)) } just Runs

        materializer.prepareRewrite(story(), latestChapter = first, instruction = null, nowMillis = 1L)
        materializer.prepareRewrite(story(rewriteInstruction = ""), latestChapter = second, instruction = null, nowMillis = 2L)

        assertEquals("两次重写各存一次快照", 2, jsonSlot.size)
        assertEquals(
            "槽里最终是第二次重写前的那一版",
            StoryChapterDraft.fromEntity(second),
            StoryChapterDraft.decode(jsonSlot.last()),
        )
    }

    @Test
    fun 重写准备_既有语义零回归() = runBlocking {
        val ch2 = chapterRow("c2", 2)
        coEvery { storyRepository.getChapterMetaBefore("s1", 2) } returns chapterRow("c1", 1)

        materializer.prepareRewrite(story(), latestChapter = ch2, instruction = "改温柔点", nowMillis = 5L)

        coVerify { storyRepository.deleteChapter("c2") }
        coVerify {
            storyRepository.updateRewriteState(
                id = "s1", storyBible = any(),
                storySummary = "第1章摘要",
                rewriteInstruction = "改温柔点",
                status = StoryStatus.SERIALIZING,
                pendingChapterBeats = null,
                intimacyLedger = any(), sceneState = any(), sceneLedger = any(),
                updatedAt = 5L,
            )
        }
        coVerify { storyRepository.refreshChapterCaches("s1", any()) }
    }
}
