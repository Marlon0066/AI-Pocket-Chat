package com.situ.aichat.ui.story

import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.story.StoryGenPhase
import com.situ.aichat.story.StoryGenerationTaskManager.GenerationProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * T2-1（故事重构卷二 §7）：流式零跳顶交接与旧章「翻开」胶囊协作者测试（[StoryReaderGenerationWatcher]）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StoryReaderGenerationWatcherTest {

    private val c1 = StoryChapterEntity(id = "c1", storyId = "s1", chapterNumber = 1)
    private val c2 = StoryChapterEntity(id = "c2", storyId = "s1", chapterNumber = 2)
    private val c3 = StoryChapterEntity(id = "c3", storyId = "s1", chapterNumber = 3)

    private fun writing(n: Int) = GenerationProgress(
        progress = 0.3, genPhase = StoryGenPhase.WRITING, phase = "正在写正文", storyTitle = "对面楼的灯", chapterNumber = n,
    )

    private class Rig(
        val gen: MutableStateFlow<GenerationProgress?>,
        val current: MutableStateFlow<String>,
        val storyId: MutableStateFlow<String?>,
        var latest: StoryChapterEntity?,
        var viewingLive: Boolean,
    ) {
        lateinit var watcher: StoryReaderGenerationWatcher
    }

    private fun TestScope.rig(
        current: String,
        latest: StoryChapterEntity?,
        viewingLive: Boolean,
        storyId: String? = "s1",
    ): Rig {
        val r = Rig(MutableStateFlow(null), MutableStateFlow(current), MutableStateFlow(storyId), latest, viewingLive)
        r.watcher = StoryReaderGenerationWatcher(
            scope = backgroundScope,
            activeGeneration = r.gen,
            storyId = r.storyId,
            latestChapterMeta = { r.latest },
            currentChapterId = r.current,
            isViewingLiveStream = { r.viewingLive },
        )
        r.watcher.start()
        runCurrent()
        return r
    }

    /** 在写第 [n] 章 → 写完时最新章变成 [after]（null = 不变）→ 活跃生成清空。 */
    private fun TestScope.finishWriting(r: Rig, n: Int, after: StoryChapterEntity?) {
        r.gen.value = writing(n)
        runCurrent()
        if (after != null) r.latest = after
        r.gen.value = null
        runCurrent()
    }

    @Test
    fun g1_viewingLiveStream_seamlesslyHandsOffAndPublishesSkipResetId() = runTest {
        val r = rig(current = "c2", latest = c2, viewingLive = true)
        finishWriting(r, 3, after = c3)
        assertEquals("c3", r.current.value)
        assertEquals("c3", r.watcher.handedOffLiveChapterId.value)
        assertNull(r.watcher.ready.value)

        r.watcher.consumeLiveHandoff()
        assertNull(r.watcher.handedOffLiveChapterId.value)
    }

    @Test
    fun g2_readingOlderChapter_staysAndOffersReadyPill() = runTest {
        val r = rig(current = "c1", latest = c2, viewingLive = false)
        finishWriting(r, 3, after = c3)
        assertEquals("c1", r.current.value)
        assertNull(r.watcher.handedOffLiveChapterId.value)
        assertEquals(StoryReadyChapter("c3", 3), r.watcher.ready.value)
    }

    @Test
    fun g3_failedWrite_noJumpNoHandoffNoReady() = runTest {
        val liveFail = rig(current = "c2", latest = c2, viewingLive = true)
        finishWriting(liveFail, 3, after = null)
        assertEquals("c2", liveFail.current.value)
        assertNull(liveFail.watcher.handedOffLiveChapterId.value)
        assertNull(liveFail.watcher.ready.value)

        // 最新章 ≠ 当前章但章号对不上（在写第 3 章失败，最新仍是第 2 章）→ 绝不切章也不出胶囊。
        val mismatchLive = rig(current = "c1", latest = c2, viewingLive = true)
        finishWriting(mismatchLive, 3, after = null)
        assertEquals("c1", mismatchLive.current.value)
        assertNull(mismatchLive.watcher.handedOffLiveChapterId.value)
        assertNull(mismatchLive.watcher.ready.value)

        val mismatchOld = rig(current = "c1", latest = c2, viewingLive = false)
        finishWriting(mismatchOld, 3, after = null)
        assertEquals("c1", mismatchOld.current.value)
        assertNull(mismatchOld.watcher.ready.value)
    }

    @Test
    fun g4_openReady_jumpsAndClears_noopWhenEmpty() = runTest {
        val r = rig(current = "c2", latest = c2, viewingLive = false)
        r.watcher.openReady()
        runCurrent()
        assertEquals("没有写好的章时点翻开不动", "c2", r.current.value)

        finishWriting(r, 3, after = c3)
        r.watcher.openReady()
        runCurrent()
        assertEquals("c3", r.current.value)
        assertNull(r.watcher.ready.value)
        assertNull("用户主动点翻开属于普通切章，不置免回顶标记", r.watcher.handedOffLiveChapterId.value)
    }

    @Test
    fun g5_userNavigatesToReadyChapter_clears() = runTest {
        val r = rig(current = "c2", latest = c2, viewingLive = false)
        finishWriting(r, 3, after = c3)
        assertEquals(StoryReadyChapter("c3", 3), r.watcher.ready.value)
        r.current.value = "c3"
        runCurrent()
        assertNull(r.watcher.ready.value)
    }

    @Test
    fun g6_newRoundOfWriting_clearsReady() = runTest {
        val r = rig(current = "c2", latest = c2, viewingLive = false)
        finishWriting(r, 3, after = c3)
        assertEquals(StoryReadyChapter("c3", 3), r.watcher.ready.value)
        r.gen.value = writing(4)
        runCurrent()
        assertNull(r.watcher.ready.value)
    }

    @Test
    fun g7_noStoryId_doesNothing() = runTest {
        val live = rig(current = "c2", latest = c2, viewingLive = true, storyId = null)
        finishWriting(live, 3, after = c3)
        assertEquals("c2", live.current.value)
        assertNull(live.watcher.handedOffLiveChapterId.value)

        val old = rig(current = "c2", latest = c2, viewingLive = false, storyId = null)
        finishWriting(old, 3, after = c3)
        assertEquals("c2", old.current.value)
        assertNull(old.watcher.ready.value)
    }
}
