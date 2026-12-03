package com.situ.aichat.ui.story

import android.os.Looper
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.story.StoryDeleter
import com.situ.aichat.story.StoryStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 结局档案全览 VM T2：archived 流只含已完结 + deleteStory 委托共用 [StoryDeleter] 级联删库 + 仓库抛错吞掉不崩。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoryArchiveAllViewModelTest {

    private val repo = mockk<StoryRepository>()

    private fun story(id: String, status: String) = StoryEntity(id = id, title = "书$id", status = status)

    private fun await(message: String, condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(5)
        }
        error("等待超时：$message")
    }

    @Test
    fun 归档流_只含已完结() {
        every { repo.observeStoriesLite() } returns flowOf(
            listOf(
                story("s1", StoryStatus.COMPLETED),
                story("s2", StoryStatus.SERIALIZING),
                story("s3", StoryStatus.PAUSED),
                story("s4", StoryStatus.COMPLETED),
            ),
        )
        val viewModel = StoryArchiveAllViewModel(repo, StoryDeleter(repo))
        val scope = CoroutineScope(Dispatchers.Main)
        scope.launch { viewModel.archived.collect {} }
        await("archived 流出值") { viewModel.archived.value.isNotEmpty() }

        assertEquals(listOf("s1", "s4"), viewModel.archived.value.map { it.id })
        scope.cancel()
    }

    @Test
    fun 删除_委托仓库级联删除() {
        every { repo.observeStoriesLite() } returns flowOf(emptyList())
        var deleted = false
        coEvery { repo.deleteStory("s1") } answers { deleted = true }
        val viewModel = StoryArchiveAllViewModel(repo, StoryDeleter(repo))

        viewModel.deleteStory("s1")
        await("删除写库") { deleted }

        coVerify(exactly = 1) { repo.deleteStory("s1") }
    }

    @Test
    fun 删除_仓库抛错_吞掉不崩且可再删() {
        every { repo.observeStoriesLite() } returns flowOf(emptyList())
        coEvery { repo.deleteStory("bad") } throws RuntimeException("disk io")
        var deleted = false
        coEvery { repo.deleteStory("ok") } answers { deleted = true }
        val viewModel = StoryArchiveAllViewModel(repo, StoryDeleter(repo))

        viewModel.deleteStory("bad")
        shadowOf(Looper.getMainLooper()).idle()
        viewModel.deleteStory("ok")
        await("二次删除写库") { deleted }

        coVerify(exactly = 1) { repo.deleteStory("bad") }
        coVerify(exactly = 1) { repo.deleteStory("ok") }
    }
}
