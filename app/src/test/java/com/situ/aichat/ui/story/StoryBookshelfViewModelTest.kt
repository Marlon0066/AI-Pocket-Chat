package com.situ.aichat.ui.story

import android.os.Looper
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.story.StoryArchiver
import com.situ.aichat.story.StoryDeleter
import com.situ.aichat.story.StoryGenerationTaskManager
import com.situ.aichat.story.StoryReadingProgressStore
import com.situ.aichat.story.StoryStatus
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 书架 VM T2（ST10-4 完结归档）：fresh 读守卫三分支（非完结写 COMPLETED+成功 toast / 生成中拒绝+忙 toast /
 * 已完结幂等静默）+ togglePause 既有语义回归钉。MockK 假仓库/任务管理器；viewModelScope 由 Robolectric
 * 主循环驱动（照 StorySettingsViewModelTest 先例）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoryBookshelfViewModelTest {

    private val repo = mockk<StoryRepository>()
    private val taskManager = mockk<StoryGenerationTaskManager>()
    private val readingProgressStore = mockk<StoryReadingProgressStore>(relaxed = true)

    private val activeGenerations =
        MutableStateFlow<Map<String, StoryGenerationTaskManager.GenerationProgress>>(emptyMap())

    private fun vm(): StoryBookshelfViewModel {
        every { repo.observeStoriesLite() } returns flowOf(emptyList())
        every { taskManager.activeGenerations } returns activeGenerations
        return StoryBookshelfViewModel(
            repo, taskManager, readingProgressStore, StoryArchiver(repo, taskManager),
            StoryDeleter(repo),
        )
    }

    private fun story(id: String = "s1", status: String) = StoryEntity(id = id, title = "书", status = status)

    private fun await(message: String, condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(5)
        }
        error("等待超时：$message")
    }

    /** 订阅 toast 事件流（先订阅后触发——SharedFlow 无 replay，后订阅收不到）。 */
    private fun collectToasts(viewModel: StoryBookshelfViewModel, into: MutableList<Int>): CoroutineScope {
        val scope = CoroutineScope(Dispatchers.Main)
        scope.launch { viewModel.toastEvents.collect { into += it } }
        shadowOf(Looper.getMainLooper()).idle()
        return scope
    }

    @Test
    fun 归档_等待选择书_写COMPLETED并发成功toast() {
        coEvery { repo.getStory("s1") } returns story(status = StoryStatus.WAITING_CHOICE)
        coEvery { repo.updateStatus(any(), any(), any()) } just Runs
        val viewModel = vm()
        val toasts = mutableListOf<Int>()
        val scope = collectToasts(viewModel, toasts)

        viewModel.archiveStory("s1")
        await("归档写库") { toasts.isNotEmpty() }

        coVerify(exactly = 1) { repo.updateStatus("s1", StoryStatus.COMPLETED, any()) }
        assertEquals(listOf(R.string.story_archived_toast), toasts)
        scope.cancel()
    }

    @Test
    fun 归档_fresh读到生成中_拒绝且零写库() {
        // 长按时刻卡片快照是 waitingChoice，fresh 读发现已进 generating（陈旧快照防御，PITFALLS 1b）
        coEvery { repo.getStory("s1") } returns story(status = StoryStatus.GENERATING)
        val viewModel = vm()
        val toasts = mutableListOf<Int>()
        val scope = collectToasts(viewModel, toasts)

        viewModel.archiveStory("s1")
        await("忙提示") { toasts.isNotEmpty() }

        coVerify(exactly = 0) { repo.updateStatus(any(), any(), any()) }
        assertEquals(listOf(R.string.story_archive_busy_toast), toasts)
        scope.cancel()
    }

    @Test
    fun 归档_手动生成任务活跃_拒绝且零写库() {
        coEvery { repo.getStory("s1") } returns story(status = StoryStatus.SERIALIZING)
        activeGenerations.value = mapOf("s1" to mockk())
        val viewModel = vm()
        val toasts = mutableListOf<Int>()
        val scope = collectToasts(viewModel, toasts)

        viewModel.archiveStory("s1")
        await("忙提示") { toasts.isNotEmpty() }

        coVerify(exactly = 0) { repo.updateStatus(any(), any(), any()) }
        assertEquals(listOf(R.string.story_archive_busy_toast), toasts)
        scope.cancel()
    }

    @Test
    fun 归档_已完结_幂等静默零写零toast() {
        coEvery { repo.getStory("s1") } returns story(status = StoryStatus.COMPLETED)
        var lookedUp = false
        coEvery { repo.getStory("s1") } answers { lookedUp = true; story(status = StoryStatus.COMPLETED) }
        val viewModel = vm()
        val toasts = mutableListOf<Int>()
        val scope = collectToasts(viewModel, toasts)

        viewModel.archiveStory("s1")
        await("fresh 读完成") { lookedUp }
        shadowOf(Looper.getMainLooper()).idle()

        coVerify(exactly = 0) { repo.updateStatus(any(), any(), any()) }
        assertTrue(toasts.isEmpty())
        scope.cancel()
    }

    @Test
    fun 删除_委托仓库级联删除() {
        var deleted = false
        coEvery { repo.deleteStory("s1") } answers { deleted = true }
        val viewModel = vm()

        viewModel.deleteStory("s1")
        await("删除写库") { deleted }

        coVerify(exactly = 1) { repo.deleteStory("s1") }
    }

    @Test
    fun 删除_仓库抛错_吞掉不崩且可再删() {
        coEvery { repo.deleteStory("bad") } throws RuntimeException("disk io")
        var deleted = false
        coEvery { repo.deleteStory("ok") } answers { deleted = true }
        val viewModel = vm()

        viewModel.deleteStory("bad")
        shadowOf(Looper.getMainLooper()).idle()
        viewModel.deleteStory("ok")
        await("二次删除写库") { deleted }

        coVerify(exactly = 1) { repo.deleteStory("bad") }
        coVerify(exactly = 1) { repo.deleteStory("ok") }
    }

    @Test
    fun 上次阅读章号_通过IO线程正常读出() {
        val list = listOf(story(id = "s1", status = StoryStatus.SERIALIZING))
        every { repo.observeStoriesLite() } returns flowOf(list)
        every { taskManager.activeGenerations } returns activeGenerations
        every { readingProgressStore.lastReadChapterNumber("s1") } returns 7
        val viewModel = StoryBookshelfViewModel(
            repo, taskManager, readingProgressStore, StoryArchiver(repo, taskManager),
            StoryDeleter(repo),
        )
        org.junit.Assert.assertFalse("首发射前 storiesLoaded 须为 false", viewModel.storiesLoaded.value)
        val scope = CoroutineScope(Dispatchers.Main)
        scope.launch { viewModel.lastReadChapterNumbers.collect {} }
        await("读取 lastReadChapterNumbers") { viewModel.lastReadChapterNumbers.value["s1"] == 7 }
        assertTrue("首次发射后 storiesLoaded 须翻 true", viewModel.storiesLoaded.value)
        assertEquals(mapOf("s1" to 7), viewModel.lastReadChapterNumbers.value)
        scope.cancel()
    }
}
