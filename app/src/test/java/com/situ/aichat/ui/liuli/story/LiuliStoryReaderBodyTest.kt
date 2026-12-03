package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.story.StoryGenPhase
import com.situ.aichat.story.StoryGenerationTaskManager.GenerationProgress
import com.situ.aichat.story.StoryPlainProseParser
import com.situ.aichat.story.StoryReaderTypography
import com.situ.aichat.story.StoryStatus
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.glass.LiuliGlassHostState
import com.situ.aichat.ui.liuli.glass.LocalLiuliGlassHost
import com.situ.aichat.ui.liuli.glass.LocalLiuliWindowGlassSource
import com.situ.aichat.ui.story.StoryReadyChapter
import com.situ.aichat.ui.story.StoryReaderHaptics
import com.situ.aichat.ui.story.rememberStoryReaderSheetsState
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4（故事重构卷二 §7）：琉璃阅读器主体 [LiuliStoryReaderBody]——纯纸本、流式直出、极简推进卡（无选项/无快评/无建议卡/无锁层）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliStoryReaderBodyTest {

    @get:Rule
    val compose = createComposeRule()

    private val legacyContent = "[mood:tense]\n[text:angry]第一段是铺垫，雨是从傍晚开始下的。[/text]\n\n今晚它没有亮。"
    private val story = StoryEntity(id = "s1", title = "对面楼的灯", status = StoryStatus.SERIALIZING)
    private val c1 = StoryChapterEntity(id = "c1", storyId = "s1", chapterNumber = 1, title = "十一点零七分", content = legacyContent)
    private val c2 = StoryChapterEntity(
        id = "c2", storyId = "s1", chapterNumber = 2, title = "七楼的灯", content = legacyContent,
        hasChoice = true, choiceOptions = """["旧选项A","旧选项B"]""",
    )

    private class Spy {
        var openReady = 0
        var goChat = 0
        var jumpedTo: String? = null
        val continued = mutableListOf<String>()
    }

    private fun data(
        chapter: StoryChapterEntity? = c2,
        chapters: List<StoryChapterEntity> = listOf(c1, c2),
        story: StoryEntity? = this.story,
        ready: StoryReadyChapter? = null,
    ) = LiuliReaderData(
        story = story,
        chapters = chapters,
        currentChapter = chapter,
        currentChapterId = chapter?.id.orEmpty(),
        fontSizeIndex = 1,
        recapSummary = null,
        hasPreviousDraft = false,
        readyChapter = ready,
    )

    private fun callbacks(spy: Spy) = LiuliReaderCallbacks(
        onBack = {},
        onOpenBookHub = {},
        onGoToChat = { spy.goChat++ },
        onPrev = {},
        onNext = {},
        onContinueNext = { spy.continued += it },
        onContinueArc = {},
        onSetFontSizeIndex = {},
        onOpenReadyChapter = { spy.openReady++ },
        onJumpToChapter = { spy.jumpedTo = it },
    )

    private fun show(
        data: LiuliReaderData,
        spy: Spy = Spy(),
        generation: State<GenerationProgress?> = mutableStateOf(null),
        dialogs: @Composable () -> Unit = {},
    ) {
        val blocks = data.currentChapter?.let { StoryPlainProseParser.parse(it.content) } ?: emptyList()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    val listState = rememberLazyListState()
                    LiuliStoryReaderBody(
                        data = data,
                        generation = generation,
                        blocks = blocks,
                        typography = StoryReaderTypography.forIndex(1),
                        listState = listState,
                        sheets = rememberStoryReaderSheetsState(),
                        haptics = StoryReaderHaptics(null),
                        callbacks = callbacks(spy),
                        dialogs = dialogs,
                    )
                }
            }
        }
    }

    private fun liveProgress(n: Int, title: String? = "长夜微光", content: String = "窗台上的雨滴渐渐停了。") =
        GenerationProgress(
            progress = 0.4,
            genPhase = StoryGenPhase.WRITING,
            phase = "正在写正文",
            storyTitle = "对面楼的灯",
            chapterNumber = n,
            liveTitle = title,
            liveContent = content,
        )

    @Test
    fun b1_normalChapter_rendersPlainPaperAndMinimalContinueCardWithoutLegacyWidgets() {
        val spy = Spy()
        show(data(), spy = spy)
        compose.onNodeWithText("对面楼的灯").assertIsDisplayed()
        compose.onNodeWithText("七楼的灯").assertIsDisplayed()
        compose.onNodeWithText("第一段是铺垫，雨是从傍晚开始下的。", substring = true).assertExists()
        compose.onNodeWithText("[text:angry]", substring = true).assertDoesNotExist()
        // 彻底拆除选项、快评与开始阅读提示
        compose.onNodeWithText("旧选项A").assertDoesNotExist()
        compose.onNodeWithText("这一章怎么样？").assertDoesNotExist()
        compose.onNodeWithText("开始阅读").assertDoesNotExist()

        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("继续写第3章"))
        compose.onNodeWithText("继续写第3章").performClick()
        assertEquals(listOf(""), spy.continued)
    }

    @Test
    fun b2_latestChapterGenerating_rendersLivePaperAndHidesContinueCard() {
        val spy = Spy()
        show(data(chapter = c2), spy = spy, generation = mutableStateOf(liveProgress(3)))
        compose.onNodeWithText("正在创作第3章").assertIsDisplayed()
        compose.onNodeWithText("长夜微光").assertIsDisplayed()
        compose.onNodeWithText("窗台上的雨滴渐渐停了。", substring = true).assertIsDisplayed()
        compose.onNodeWithText("继续写第3章").assertDoesNotExist()
        // R1 回归锁：顶栏胶囊同步显示直播章号「· 第3章」（不再错显上一章「· 第2章」），且章头位于顶栏下方无遮挡
        compose.onNodeWithText("· 第3章").assertIsDisplayed()
        compose.onNodeWithText("· 第2章").assertDoesNotExist()
        val topBarBottom = compose.onNodeWithText("· 第3章").getUnclippedBoundsInRoot().bottom
        val liveBadgeTop = compose.onNodeWithText("正在创作第3章").getUnclippedBoundsInRoot().top
        assertTrue(
            "紧凑章头直播徽标顶部($liveBadgeTop)必须在顶栏底边($topBarBottom)之下，绝不被顶栏遮挡",
            liveBadgeTop >= topBarBottom,
        )
        compose.onNodeWithContentDescription("去聊天，生成完成后通知我").performClick()
        assertEquals(1, spy.goChat)
    }

    @Test
    fun b1_compactChapterNumber_clearsTopBarWithoutOcclusion() {
        show(data(chapter = c2))
        val topBarBottom = compose.onNodeWithText("· 第2章").getUnclippedBoundsInRoot().bottom
        val coverChapterTop = compose.onNodeWithText("第 二 章").getUnclippedBoundsInRoot().top
        assertTrue(
            "紧凑章头章号顶部($coverChapterTop)必须在顶栏底边($topBarBottom)之下，绝不被顶栏遮挡",
            coverChapterTop >= topBarBottom,
        )
    }

    @Test
    fun b3_readingOlderChapterWhileGenerating_showsWatchLivePillAndKeepsOldBody() {
        val spy = Spy()
        show(data(chapter = c1, chapters = listOf(c1, c2)), spy = spy, generation = mutableStateOf(liveProgress(3)))
        compose.onNodeWithText("十一点零七分").assertIsDisplayed()
        compose.onNodeWithText("正在写第3章 · 查看直播 ›").assertIsDisplayed().performClick()
        assertEquals("c2", spy.jumpedTo)
    }

    @Test
    fun b4_emptyStoryFirstChapterGenerating_showsPreparingHintNoCrash() {
        show(
            data(chapter = null, chapters = emptyList()),
            generation = mutableStateOf(liveProgress(1, title = null, content = "")),
        )
        compose.onNodeWithText("正在创作第1章").assertIsDisplayed()
        compose.onNodeWithText("正在写正文").assertIsDisplayed()
    }

    @Test
    fun b5_readyChapter_openButton() {
        val spy = Spy()
        show(data(chapter = c1, ready = StoryReadyChapter("c3", 3)), spy)
        compose.onNodeWithText("第3章写好了 · 翻开 ›").performClick()
        assertEquals(1, spy.openReady)
    }

    @Test
    fun dialogsSlot_insideHostContent_hasWindowGlassSource_notOverlayHost() {
        var windowSource: LiuliGlassHostState? = null
        var overlayHost: LiuliGlassHostState? = null
        var composed = false
        show(
            data(),
            dialogs = {
                composed = true
                windowSource = LocalLiuliWindowGlassSource.current
                overlayHost = LocalLiuliGlassHost.current
            },
        )
        compose.runOnIdle {
            assertEquals("正向证据：槽确实被组合了", true, composed)
            assertNotNull("弹层要拿到跨窗口取景源", windowSource)
            assertNull("弹层不许住 overlay", overlayHost)
        }
    }
}
