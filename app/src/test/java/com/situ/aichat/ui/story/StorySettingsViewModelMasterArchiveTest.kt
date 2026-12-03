package com.situ.aichat.ui.story

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ApiFunctionRouter
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.story.StoryArchiveCoordinator
import com.situ.aichat.story.StoryGenerationService
import com.situ.aichat.story.StoryGenerationTaskManager
import com.situ.aichat.story.StoryStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 故事重构卷三 T2-1：`StorySettingsViewModel` 手动整理总档 4 路径 + 防重入 + 单书周期覆写钳位（E2, E3, E4, E5）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorySettingsViewModelMasterArchiveTest {

    private val repo = mockk<StoryRepository>(relaxed = true)
    private val generationService = mockk<StoryGenerationService>()
    private val taskManager = mockk<StoryGenerationTaskManager>(relaxed = true)
    private val archiveCoordinator = mockk<StoryArchiveCoordinator>()
    private val functionRouter = mockk<ApiFunctionRouter>()
    private val apiConfigs = mockk<ApiConfigRepository>()
    private val settingsRepository = mockk<SettingsRepository>(relaxed = true)

    private val fakeConfig = ApiConfigValues(
        providerType = ApiProviderType.DEEPSEEK,
        apiKey = "k",
        baseUrl = "https://api.example.com/v1",
        modelName = "deepseek-chat",
    )

    private fun fixture(
        freshStory: StoryEntity?,
        activeIds: Set<String> = emptySet(),
    ): Pair<StorySettingsViewModel, MutableList<Int>> {
        every { repo.observeStory("s1") } returns flowOf(freshStory)
        every { repo.observeEmbeddedChapterCount("s1") } returns flowOf(3)
        coEvery { repo.getRoles("s1") } returns emptyList()
        coEvery { repo.getStory("s1") } returns freshStory
        every { settingsRepository.appSettings } returns flowOf(AppSettings())
        every { functionRouter.assignments } returns flowOf(emptyMap())
        every { apiConfigs.observeAll() } returns flowOf(emptyList())
        every { apiConfigs.observeActive() } returns flowOf(null)
        every { taskManager.activeGenerations } returns MutableStateFlow(activeIds.associateWith { mockk() })

        val vm = StorySettingsViewModel(
            savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1")),
            repository = repo,
            generationService = generationService,
            taskManager = taskManager,
            worldInfoService = mockk(relaxed = true),
            archiver = mockk(relaxed = true),
            deleter = mockk(relaxed = true),
            personaDrafter = mockk(relaxed = true),
            archiveCoordinator = archiveCoordinator,
            functionRouter = functionRouter,
            apiConfigs = apiConfigs,
            settingsRepository = settingsRepository,
            userStoryTemplateDao = mockk(relaxed = true),
        )
        val toasts = mutableListOf<Int>()
        CoroutineScope(Dispatchers.Unconfined).launch { vm.toastEvents.collect { toasts += it } }
        return vm to toasts
    }

    @Test
    fun 手动整理_正常成功_调用coordinator并弹成功提示() {
        val story = StoryEntity(id = "s1", status = StoryStatus.SERIALIZING, cachedLatestChapterNumber = 12, lastArchiveChapter = 10)
        val (vm, toasts) = fixture(story)
        coEvery { generationService.creationConfig() } returns fakeConfig
        coEvery { archiveCoordinator.triggerManualArchive("s1", 12, fakeConfig) } returns true

        runBlocking { vm.consolidateMasterArchive() }

        coVerify(exactly = 1) { archiveCoordinator.triggerManualArchive("s1", 12, fakeConfig) }
        assertEquals(listOf(R.string.story_master_archive_done), toasts)
        assertFalse(vm.consolidating.value)
    }

    @Test
    fun 手动整理_coordinator验收失败_弹失败提示并复位() {
        val story = StoryEntity(id = "s1", status = StoryStatus.SERIALIZING, cachedLatestChapterNumber = 12, lastArchiveChapter = 10)
        val (vm, toasts) = fixture(story)
        coEvery { generationService.creationConfig() } returns fakeConfig
        coEvery { archiveCoordinator.triggerManualArchive("s1", 12, fakeConfig) } returns false

        runBlocking { vm.consolidateMasterArchive() }

        assertEquals(listOf(R.string.story_master_archive_failed), toasts)
        assertFalse(vm.consolidating.value)
    }

    @Test
    fun e3_手动整理_生成中拒绝_DB态与任务表双路均拦() {
        val (vmDb, toastsDb) = fixture(StoryEntity(id = "s1", status = StoryStatus.GENERATING, cachedLatestChapterNumber = 5))
        runBlocking { vmDb.consolidateMasterArchive() }
        assertEquals(listOf(R.string.story_archive_busy_toast), toastsDb)
        coVerify(exactly = 0) { archiveCoordinator.triggerManualArchive(any(), any(), any()) }

        val (vmMem, toastsMem) = fixture(
            StoryEntity(id = "s1", status = StoryStatus.SERIALIZING, cachedLatestChapterNumber = 5),
            activeIds = setOf("s1"),
        )
        runBlocking { vmMem.consolidateMasterArchive() }
        assertEquals(listOf(R.string.story_archive_busy_toast), toastsMem)
        coVerify(exactly = 0) { archiveCoordinator.triggerManualArchive(any(), any(), any()) }
    }

    @Test
    fun e2_手动整理_无新增章_提示已最新且零调用() {
        val (vm, toasts) = fixture(StoryEntity(id = "s1", cachedLatestChapterNumber = 10, lastArchiveChapter = 10))
        runBlocking { vm.consolidateMasterArchive() }
        assertEquals(listOf(R.string.story_master_archive_up_to_date), toasts)
        coVerify(exactly = 0) { archiveCoordinator.triggerManualArchive(any(), any(), any()) }
    }

    @Test
    fun e4_手动整理_未配置API_提示配模型且零调用() {
        val (vm, toasts) = fixture(StoryEntity(id = "s1", cachedLatestChapterNumber = 4, lastArchiveChapter = 0))
        coEvery { generationService.creationConfig() } returns null
        runBlocking { vm.consolidateMasterArchive() }
        assertEquals(listOf(R.string.story_master_archive_no_api), toasts)
        coVerify(exactly = 0) { archiveCoordinator.triggerManualArchive(any(), any(), any()) }
    }

    @Test
    fun e5_手动整理_重入短路只触发一次() {
        val story = StoryEntity(id = "s1", cachedLatestChapterNumber = 6, lastArchiveChapter = 0)
        val (vm, _) = fixture(story)
        val gate = CompletableDeferred<Unit>()
        coEvery { generationService.creationConfig() } returns fakeConfig
        coEvery { archiveCoordinator.triggerManualArchive("s1", 6, fakeConfig) } coAnswers {
            gate.await()
            true
        }

        val first = CoroutineScope(Dispatchers.Default).launch { vm.consolidateMasterArchive() }
        repeat(200) {
            if (vm.consolidating.value) return@repeat
            Thread.sleep(5)
        }
        runBlocking { vm.consolidateMasterArchive() }
        gate.complete(Unit)
        runBlocking { first.join() }

        coVerify(exactly = 1) { archiveCoordinator.triggerManualArchive("s1", 6, fakeConfig) }
        assertFalse(vm.consolidating.value)
    }

    @Test
    fun 手动整理_coordinator抛出异常_兜底弹失败提示并复位() {
        val story = StoryEntity(id = "s1", status = StoryStatus.SERIALIZING, cachedLatestChapterNumber = 12, lastArchiveChapter = 10)
        val (vm, toasts) = fixture(story)
        coEvery { generationService.creationConfig() } returns fakeConfig
        coEvery { archiveCoordinator.triggerManualArchive("s1", 12, fakeConfig) } throws IllegalStateException("db err")

        runBlocking { vm.consolidateMasterArchive() }

        assertEquals(listOf(R.string.story_master_archive_failed), toasts)
        assertFalse(vm.consolidating.value)
    }

    @Test
    fun 手动整理_协程取消_向上重抛并复位状态() {
        val story = StoryEntity(id = "s1", status = StoryStatus.SERIALIZING, cachedLatestChapterNumber = 12, lastArchiveChapter = 10)
        val (vm, toasts) = fixture(story)
        coEvery { generationService.creationConfig() } returns fakeConfig
        coEvery { archiveCoordinator.triggerManualArchive("s1", 12, fakeConfig) } throws CancellationException("cancelled")

        var caught: CancellationException? = null
        try {
            runBlocking { vm.consolidateMasterArchive() }
        } catch (e: CancellationException) {
            caught = e
        }

        assertEquals("cancelled", caught?.message)
        assertEquals(emptyList<Int>(), toasts)
        assertFalse(vm.consolidating.value)
    }

    @Test
    fun 单书周期覆写_钳位到3至30并支持清空为null() {
        val (vm, _) = fixture(StoryEntity(id = "s1"))
        vm.setArchiveIntervalOverride(1)
        vm.setArchiveIntervalOverride(99)
        vm.setArchiveIntervalOverride(null)
        repeat(40) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(2) }

        coVerify(exactly = 1) { repo.updateArchiveIntervalOverride("s1", 3) }
        coVerify(exactly = 1) { repo.updateArchiveIntervalOverride("s1", 30) }
        coVerify(exactly = 1) { repo.updateArchiveIntervalOverride("s1", null) }
    }
}
