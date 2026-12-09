package com.situ.aichat.ui.story

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.story.StoryChoiceClassifier
import com.situ.aichat.story.StoryEndingType
import com.situ.aichat.story.StoryGenPhase
import com.situ.aichat.story.StoryGenerationService
import com.situ.aichat.story.StoryGenerationTaskManager
import com.situ.aichat.story.StoryReadingProgressStore
import com.situ.aichat.story.StoryStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * T2-2（故事重构卷二 §7）：[StoryReaderViewModel] 一步写下一章、ST11 E4 顺序锁、
 * 留空覆盖残留走向、生成中防重入、简化请求结局、重写全列重读与错误弹窗 retryable 行为测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoryReaderViewModelTest {

    private val repository = mockk<StoryRepository>(relaxed = true)
    private val generationService = mockk<StoryGenerationService>(relaxed = true)
    private val taskManager = mockk<StoryGenerationTaskManager>(relaxed = true)
    private val readingProgressStore = mockk<StoryReadingProgressStore>(relaxed = true)

    private val activeGensFlow = MutableStateFlow<Map<String, StoryGenerationTaskManager.GenerationProgress>>(emptyMap())
    private val lastErrorsFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    private val story = StoryEntity(id = "s1", cachedChapterCount = 1, status = StoryStatus.SERIALIZING)

    private val scope = CoroutineScope(Dispatchers.Main)
    private val jobs = mutableListOf<Job>()

    private fun chapter(
        hasChoice: Boolean = false,
        userChoice: String? = null,
        content: String = "完整正文内容",
    ) = StoryChapterEntity(
        id = "ch1",
        storyId = "s1",
        chapterNumber = 1,
        hasChoice = hasChoice,
        userChoice = userChoice,
        content = content,
    )

    @Before
    fun setUp() {
        every { repository.observeStory("s1") } returns flowOf(story)
        every { taskManager.activeGenerations } returns activeGensFlow
        every { taskManager.lastErrors } returns lastErrorsFlow
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun giveChapter(ch: StoryChapterEntity) {
        coEvery { repository.getChapter("ch1") } returns ch
        coEvery { repository.getChapterMetas("s1") } returns listOf(ch.copy(content = ""))
        coEvery { repository.getLatestChapterMeta("s1") } returns ch.copy(content = "")
    }

    private fun vm(): StoryReaderViewModel = StoryReaderViewModel(
        SavedStateHandle(mapOf("chapterId" to "ch1")),
        repository,
        generationService,
        taskManager,
        readingProgressStore,
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun await(message: String, condition: () -> Boolean) {
        repeat(200) {
            idle()
            if (condition()) return
            Thread.sleep(5)
        }
        error("等待超时：$message")
    }

    private fun StoryReaderViewModel.activateAll() = also {
        jobs += scope.launch { story.collect {} }
        jobs += scope.launch { chapters.collect {} }
        jobs += scope.launch { currentChapter.collect {} }
        jobs += scope.launch { activeGeneration.collect {} }
        await("story/chapters/currentChapter 就绪") {
            story.value != null && chapters.value.isNotEmpty() && currentChapter.value?.id == "ch1"
        }
    }

    @Test
    fun continueNextChapter_withDirection_commitsDirectionClearsEndingBeforeGetStoryAndStartsGeneration() {
        giveChapter(chapter())
        var started = false
        coEvery { repository.getStory("s1") } returns story
        every { taskManager.startGeneration(any()) } answers { started = true }
        val viewModel = vm().activateAll()

        viewModel.continueNextChapter("  让她先开口  ")
        await("触发生成") { started }

        coVerifyOrder {
            repository.commitUserChoice("s1", "ch1", "让她先开口", any(), setSerializing = true, fromStatus = StoryStatus.SERIALIZING)
            repository.clearEndingRequest("s1", any())
            repository.getStory("s1")
            taskManager.startGeneration(any())
        }
    }

    @Test
    fun continueNextChapter_blankInput_overwritesResidualChoiceWithNaturalFlow() {
        giveChapter(chapter(userChoice = "上次残留的旧走向"))
        var started = false
        coEvery { repository.getStory("s1") } returns story
        every { taskManager.startGeneration(any()) } answers { started = true }
        val viewModel = vm().activateAll()

        viewModel.continueNextChapter("   ")
        await("触发生成") { started }

        coVerifyOrder {
            repository.commitUserChoice(
                "s1", "ch1", StoryChoiceClassifier.NATURAL_FLOW_CHOICE, any(),
                setSerializing = true, fromStatus = StoryStatus.SERIALIZING,
            )
            repository.clearEndingRequest("s1", any())
            repository.getStory("s1")
            taskManager.startGeneration(any())
        }
    }

    @Test
    fun continueNextChapter_blankInputOnPausedOrWaitingChoice_switchesToSerializing() {
        val pausedStory = story.copy(status = StoryStatus.PAUSED)
        every { repository.observeStory("s1") } returns flowOf(pausedStory)
        giveChapter(chapter(userChoice = null))
        var started = false
        coEvery { repository.getStory("s1") } returns pausedStory.copy(status = StoryStatus.SERIALIZING)
        every { taskManager.startGeneration(any()) } answers { started = true }
        val viewModel = vm().activateAll()

        viewModel.continueNextChapter("")
        await("触发生成") { started }

        coVerifyOrder {
            repository.updateStatus("s1", StoryStatus.SERIALIZING, any())
            repository.clearEndingRequest("s1", any())
            repository.getStory("s1")
            taskManager.startGeneration(any())
        }
        coVerify(exactly = 0) { repository.commitUserChoice(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun continueNextChapter_whileGenerating_isIgnored() {
        giveChapter(chapter())
        activeGensFlow.value = mapOf(
            "s1" to StoryGenerationTaskManager.GenerationProgress(
                progress = 0.5, genPhase = StoryGenPhase.WRITING, phase = "正在写正文", storyTitle = "测试", chapterNumber = 2,
            ),
        )
        val viewModel = vm().activateAll()
        await("activeGeneration 就绪") { viewModel.activeGeneration.value != null }

        viewModel.continueNextChapter("连点")
        idle()

        coVerify(exactly = 0) { repository.commitUserChoice(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { taskManager.startGeneration(any()) }
    }

    @Test
    fun requestEnding_silentlySkipsLegacyPendingChoiceAndStartsEndingGeneration() {
        giveChapter(chapter(hasChoice = true, userChoice = null))
        var started = false
        coEvery { repository.getStory("s1") } returns story
        every { taskManager.startGeneration(any()) } answers { started = true }
        val viewModel = vm().activateAll()

        viewModel.requestEnding(StoryEndingType.CUSTOM, "圆满收尾")
        await("结局生成启动") { started }

        coVerifyOrder {
            repository.commitUserChoice("s1", "ch1", StoryChoiceClassifier.SKIP_FOR_ENDING_CHOICE, any(), setSerializing = false, fromStatus = any())
            repository.updateEndingRequest("s1", StoryEndingType.CUSTOM, "圆满收尾", StoryStatus.SERIALIZING, any())
            repository.getStory("s1")
            taskManager.startGeneration(any())
        }
    }

    @Test
    fun rewrite_readsFullChapterClearsEndingRequestBeforeStartGeneration() {
        val full = chapter(content = "必须完整保留的旧稿正文")
        giveChapter(full)
        val rewrittenSlot = slot<StoryChapterEntity>()
        var started = false
        coEvery { generationService.prepareRewrite(any(), capture(rewrittenSlot), any(), any()) } returns Unit
        coEvery { repository.getStory("s1") } returns story
        every { taskManager.startGeneration(any()) } answers { started = true }
        val viewModel = vm().activateAll()

        viewModel.rewrite("节奏加快")
        await("重写启动生成") { started }

        assertEquals("必须完整保留的旧稿正文", rewrittenSlot.captured.content)
        coVerifyOrder {
            generationService.prepareRewrite(any(), any(), "节奏加快", any())
            repository.clearEndingRequest("s1", any())
            repository.getStory("s1")
            taskManager.startGeneration(any())
        }
    }

    @Test
    fun generationFailure_exposesRetryableError_operationFailure_notRetryable() {
        giveChapter(chapter())
        every { taskManager.consumeLastError("s1") } returns "网络超时"
        val viewModel = vm().activateAll()

        lastErrorsFlow.value = mapOf("s1" to "网络超时")
        await("收到可重试错误") { viewModel.error.value?.message == "网络超时" }
        assertTrue(viewModel.error.value!!.retryable)

        viewModel.retryGeneration()
        verify(exactly = 1) { taskManager.retryGeneration(story) }

        coEvery { repository.updateChapterSummary(any(), any()) } throws IllegalStateException("磁盘满")
        viewModel.saveChapterSummary("新小结")
        await("收到不可重试操作错误") { viewModel.error.value?.message == "磁盘满" }
        assertNotNull(viewModel.error.value)
        assertFalse(viewModel.error.value!!.retryable)
    }

    @Test
    fun openingReader_fetchesChapterExactlyOnce_andLoadsFontSizeOffMainThread() {
        every { readingProgressStore.fontSizeIndex() } returns 3
        giveChapter(chapter())
        val viewModel = vm().activateAll()
        await("字号从 IO 读回") { viewModel.fontSizeIndex.value == 3 }

        coVerify(exactly = 1) { repository.getChapter("ch1") }
    }

    @Test
    fun rewrite_singleChapterDeleted_refreshesCurrentChapterToNull() {
        val ch1 = chapter()
        var deleted = false
        coEvery { repository.getChapter("ch1") } coAnswers { if (deleted) null else ch1 }
        coEvery { repository.getChapterMetas("s1") } coAnswers { if (deleted) emptyList() else listOf(ch1) }
        coEvery { repository.getLatestChapterMeta("s1") } coAnswers { if (deleted) null else ch1 }
        coEvery { generationService.prepareRewrite(any(), any(), any(), any()) } coAnswers { deleted = true }
        coEvery { repository.getStory("s1") } returns story
        every { taskManager.startGeneration(any()) } returns Unit

        val viewModel = vm().activateAll()
        assertEquals("ch1", viewModel.currentChapter.value?.id)

        viewModel.rewrite("重新开篇")
        await("唯一第 1 章被删后 currentChapter 须刷新为 null，不可滞留僵尸章") {
            viewModel.currentChapter.value == null
        }
    }
}
