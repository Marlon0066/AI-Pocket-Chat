package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.repository.StoryRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/**
 * T1-9（故事重构卷一 §7 · E9）：[StoryChapterMaterializer.materializePureProseChapter] 纯正文落库行为测试。
 */
class StoryChapterMaterializerV2Test {

    private lateinit var storyRepository: StoryRepository
    private lateinit var materializer: StoryChapterMaterializer

    @Before
    fun setUp() {
        storyRepository = mockk(relaxed = true)
        coEvery { storyRepository.insertChapter(any()) } just Runs
        coEvery { storyRepository.clearPendingRewriteDraft(any()) } just Runs
        coEvery {
            storyRepository.updateNarrativeState(
                any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
            )
        } just Runs
        coEvery { storyRepository.refreshChapterCaches(any(), any()) } just Runs
        materializer = StoryChapterMaterializer(storyRepository)
    }

    @Test
    fun regularChapter_savesSentUserPrompt_forcesNoChoiceNoUnlock_andTemp80CharSummary() = runBlocking {
        val story = StoryEntity(id = "s1", title = "雾港", genre = "悬疑", updateMode = StoryUpdateMode.CHASE)
        val longBody = "雨点落进旧渡口的青石板。".repeat(12)
        val chapterSlot = slot<StoryChapterEntity>()
        coEvery { storyRepository.insertChapter(capture(chapterSlot)) } just Runs

        val result = materializer.materializePureProseChapter(
            rawTitle = "雨夜渡口",
            rawBody = "<think>构思</think>[text:whisper]$longBody[/text]",
            sentUserPrompt = "请自然承接上一章结尾的场景与情绪，继续创作第 2 章。",
            chapterNumber = 2,
            story = story,
            nowMillis = 5_000L,
        )

        val saved = chapterSlot.captured
        assertEquals(result, saved)
        assertEquals("雨夜渡口", saved.title)
        assertEquals(longBody, saved.content)
        assertEquals("请自然承接上一章结尾的场景与情绪，继续创作第 2 章。", saved.sentUserPrompt)
        assertFalse(saved.hasChoice)
        assertNull(saved.choicePrompt)
        assertNull(saved.choiceOptions)
        assertFalse(saved.aiSuggestedEnding)
        assertNull("v2 落库恒 unlockAt = null", saved.unlockAt)
        assertNull(saved.embedding)
        assertEquals(longBody.take(80), saved.chapterSummary)

        coVerify(exactly = 1) {
            storyRepository.updateNarrativeState(
                id = "s1",
                storySummary = any(),
                currentArc = any(),
                characterStates = any(),
                openThreads = any(),
                pendingChapterBeats = null,
                storyBible = any(),
                status = StoryStatus.SERIALIZING,
                maxChapters = any(),
                autoExtendCount = any(),
                requestedEndingType = null,
                requestedEndingDetail = null,
                rewriteInstruction = null,
                finalEndingType = null,
                intimacyLedger = any(),
                sceneState = any(),
                sceneLedger = any(),
                updatedAt = 5_000L,
            )
        }
    }

    @Test
    fun rewriteAndEnding_carriesDraftBatonAndCompletesWithFinalEndingType() = runBlocking {
        val story = StoryEntity(
            id = "s2",
            title = "雾港",
            status = StoryStatus.GENERATING,
            requestedEndingType = StoryEndingType.OPEN,
            requestedEndingDetail = null,
            rewriteInstruction = "增强余韵",
            pendingRewriteDraftJson = """{"title":"旧版"}""",
        )

        val saved = materializer.materializePureProseChapter(
            rawTitle = "",
            rawBody = "雾气散去，远方汽笛长鸣。",
            sentUserPrompt = "大结局尾针",
            chapterNumber = 12,
            story = story,
            nowMillis = 9_000L,
        )

        assertEquals("第12章", saved.title)
        assertEquals("""{"title":"旧版"}""", saved.previousDraftJson)
        coVerify(exactly = 1) { storyRepository.clearPendingRewriteDraft("s2") }
        coVerify(exactly = 1) {
            storyRepository.updateNarrativeState(
                id = "s2",
                storySummary = any(),
                currentArc = any(),
                characterStates = any(),
                openThreads = any(),
                pendingChapterBeats = null,
                storyBible = any(),
                status = StoryStatus.COMPLETED,
                maxChapters = any(),
                autoExtendCount = any(),
                requestedEndingType = null,
                requestedEndingDetail = null,
                rewriteInstruction = null,
                finalEndingType = StoryEndingType.OPEN,
                intimacyLedger = any(),
                sceneState = any(),
                sceneLedger = any(),
                updatedAt = 9_000L,
            )
        }
    }

    @Test
    fun blankBodyAfterThinkStrip_throwsEmptyResponseWithoutInserting() {
        val story = StoryEntity(id = "s3", title = "雾港")
        assertThrows(StoryGenerationError.EmptyResponse::class.java) {
            runBlocking {
                materializer.materializePureProseChapter(
                    rawTitle = "标题",
                    rawBody = "<think>只有思考</think>",
                    sentUserPrompt = "尾针",
                    chapterNumber = 1,
                    story = story,
                    nowMillis = 1_000L,
                )
            }
        }
        coVerify(exactly = 0) { storyRepository.insertChapter(any()) }
    }
}
