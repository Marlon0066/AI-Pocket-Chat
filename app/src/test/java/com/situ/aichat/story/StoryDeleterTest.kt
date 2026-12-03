package com.situ.aichat.story

import com.situ.aichat.data.repository.StoryRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * StoryDeleter T2-4（故事重构卷三）：追更解锁闹钟已退役，删除故事直接委托仓库级联删库并原样上抛异常。
 */
class StoryDeleterTest {

    private val repository = mockk<StoryRepository>()
    private val deleter = StoryDeleter(repository)

    @Test
    fun 删除_直接委托仓库级联删库() = runBlocking {
        coEvery { repository.deleteStory("s1") } just Runs

        deleter.delete("s1")

        coVerify(exactly = 1) { repository.deleteStory("s1") }
    }

    @Test
    fun 删库失败_异常原样上抛() = runBlocking {
        coEvery { repository.deleteStory("s1") } throws IllegalStateException("disk io")

        try {
            deleter.delete("s1")
            fail("删库异常应原样上抛（各入口 VM 各自 runCatching 出各自的失败提示）")
        } catch (e: IllegalStateException) {
            assertEquals("disk io", e.message)
        }
    }
}
