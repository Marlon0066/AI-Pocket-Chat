package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.CustomStoryPrompts
import com.situ.aichat.data.model.UserStoryTemplatePayload
import com.situ.aichat.story.StoryGlobalCraftValues
import com.situ.aichat.story.StoryStatus
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.story.StoryHubSettingsCallbacks
import com.situ.aichat.ui.story.StorySettingsDraft
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 故事重构卷三 T2-2：琉璃剧组手账屏测（Tab 1 总档四件套与空态禁用 + Tab 2 80/20 折叠与展开 + 世界书联动显隐 + 退役项清零）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliStoryBookHubPageTest {

    @get:Rule
    val compose = createComposeRule()

    private var continues = 0
    private var consolidates = 0
    private var deletes = 0
    private val worldToggles = mutableListOf<Boolean>()
    private val intervalOverrides = mutableListOf<Int?>()
    private val tabs = mutableListOf<Int>()

    private val callbacks = StoryHubSettingsCallbacks(
        onOpenField = {},
        onOpenGlobalSettings = {},
        onUpdateDraft = {},
        onSaveRole = {},
        onDeleteRole = {},
        onDraftPersona = null,
        onWorldInfoChange = { worldToggles += it },
        onSaveTemplate = {},
        onArchive = {},
        onDelete = { deletes++ },
        onContinue = {},
        onRestart = {},
    )

    private fun draft() = StorySettingsDraft(
        genre = "都市",
        writingStyle = "轻松幽默",
        narrativePerson = "second",
        chapterLengthPreference = 1500,
        worldSetting = "",
        plotDirection = "",
    )

    private fun show(
        chapters: Int = 2,
        tab: Int = 0,
        consolidating: Boolean = false,
        hasWorldBooks: Boolean = false,
        templateCount: Int = 0,
        status: String = StoryStatus.SERIALIZING,
        masterArchive: String? = null,
        lastArchiveChapter: Int = 0,
        embeddedCount: Int = 0,
        customPrompts: CustomStoryPrompts? = null,
    ) {
        val story = StoryEntity(
            id = "s1",
            title = "对面楼的灯",
            status = status,
            cachedChapterCount = chapters,
            cachedLatestChapterNumber = chapters.takeIf { it > 0 },
            storyMasterArchive = masterArchive,
            lastArchiveChapter = lastArchiveChapter,
            customPromptsJson = customPrompts?.let { CustomStoryPrompts.encode(it) },
        )
        val data = LiuliHubData(
            story = story,
            draft = draft(),
            roles = emptyList(),
            globals = StoryGlobalCraftValues(null, null, null),
            hasWorldBooks = hasWorldBooks,
            templateCount = templateCount,
            consolidating = consolidating,
            isGenerating = false,
            embeddedChapterCount = embeddedCount,
        )
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliStoryBookHubPage(
                        data, tab, onTabChange = { tabs += it }, onClose = {}, onContinue = { continues++ }, onOpenField = {},
                        onConsolidate = { consolidates++ }, onSetIntervalOverride = { intervalOverrides += it },
                        settingsCallbacks = callbacks, listState = rememberLazyListState(),
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun H1_有章出继续阅读_空书不出() {
        show(chapters = 2)
        compose.onAllNodesWithText("对面楼的灯").onFirst().assertExists()
        compose.onNodeWithText("继续阅读").performClick()
        compose.waitForIdle()
        assertEquals(1, continues)
    }

    @Test fun H1_空书不出继续阅读且立即整理禁用() {
        show(chapters = 0)
        compose.onAllNodesWithText("继续阅读").assertCountEquals(0)
        compose.onNodeWithText("第 1 周期 · 尚未生成总档").assertExists()
        compose.onNodeWithText("尚未开始写章", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("立即整理").performClick()
        compose.waitForIdle()
        assertEquals(0, consolidates)
    }

    @Test fun H2_总档Tab四件套渲染_点人物与设定切Tab() {
        show(
            chapters = 14,
            tab = 0,
            masterArchive = "【剧情脉络】雨夜渡口相逢。\n【人物状态档案】- 林晚｜书坊掌柜",
            lastArchiveChapter = 10,
            embeddedCount = 10,
        )
        compose.onNodeWithText("已整理至第 10 章").assertExists()
        compose.onNodeWithText("【剧情脉络】", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("热窗缓存与本地向量", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("已索引 10 / 14 章（手机端侧离线 · 0 API 费用）", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("立即整理").performClick()
        compose.waitForIdle()
        assertEquals(1, consolidates)
        compose.onAllNodesWithText("人物与设定").onFirst().performClick()
        compose.waitForIdle()
        assertEquals(listOf(1), tabs)
    }

    @Test fun H3_整理中显示整理中且禁点() {
        show(chapters = 4, consolidating = true)
        compose.onAllNodesWithText("立即整理").assertCountEquals(0)
        compose.onNodeWithText("整理中…").assertExists()
    }

    @Test fun H4_Tab2默认折叠底层写作指令且展示计数徽章_点开展示三项() {
        show(
            tab = 1,
            customPrompts = CustomStoryPrompts(writerIdentity = "冷硬作家", writingRules = "短句优先"),
        )
        // 高频 4 项明面展示
        listOf("节奏偏好", "文字忌口", "场面节拍", "口味画像").forEach { compose.onNodeWithText(it).assertExists() }
        // 折叠头与自定义计数徽章「已自定义 2/3」
        compose.onNodeWithText("底层写作指令").assertExists()
        compose.onNodeWithText("已自定义 2/3").assertExists()
        // 折叠态下 3 项底层写作指令不在树上
        compose.onAllNodesWithText("写作身份").assertCountEquals(0)
        compose.onAllNodesWithText("类型技法").assertCountEquals(0)
        compose.onAllNodesWithText("写作规则").assertCountEquals(0)
        // 点开手风琴后展示 3 项
        compose.onNodeWithText("底层写作指令").performClick()
        compose.waitForIdle()
        listOf("写作身份", "类型技法", "写作规则").forEach { compose.onNodeWithText(it).assertExists() }
    }

    @Test fun H4_无世界书隐藏整组且清零退役开关_有世界书显示联动开关() {
        show(tab = 1, hasWorldBooks = false)
        compose.onNodeWithText("全部默认").assertExists()
        compose.onAllNodesWithText("世界书联动").assertCountEquals(0)
        compose.onAllNodesWithText("章末给选项").assertCountEquals(0)
        compose.onAllNodesWithText("场景状态快照").assertCountEquals(0)
        compose.onAllNodesWithText("追更模式").assertCountEquals(0)
        compose.onNodeWithText("删除本书").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("删除").performClick()
        compose.waitForIdle()
        assertEquals(1, deletes)
    }

    @Test fun H4_有世界书时显示联动组并可切换() {
        show(tab = 1, hasWorldBooks = true)
        compose.onNodeWithText("世界书联动").assertExists()
        compose.onNodeWithText("世界观设定参与生成", useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, worldToggles.size)
    }

    @Test fun H5_模板满额点存模板出上限提示() {
        show(tab = 1, templateCount = UserStoryTemplatePayload.MAX_USER_TEMPLATES)
        compose.onNodeWithText("存为我的模板").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("最多存 20 个模板，删掉一些再存").assertExists()
    }

    @Test fun H4_完结书_创作管理组到卡外操作钮缝24() {
        show(tab = 1, status = StoryStatus.COMPLETED)
        compose.onNodeWithText("续写这个故事").performScrollTo()
        compose.waitForIdle()
        val footer = compose.onNodeWithText("这些设定喂给 AI 写后面的章节", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("续写这个故事").getUnclippedBoundsInRoot()
        assertEquals(24f, (button.top - footer.bottom).value, 0.5f)
    }
}
