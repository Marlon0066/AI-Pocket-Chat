package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiFunctionCategory
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.settings.LiuliApiFunctionAssignmentContent
import com.situ.aichat.ui.liuli.settings.LiuliApiFunctionQuickAssignCard
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3（E2 / E11）：双脸同步验证：
 * ① 3 大类快速分工卡（混合态、底部半屏模型选择弹层完整展示长 OpenRouter 模型名、回调 onSelectGroup、单一入口回调 onOpenFullTable）；
 * ② 14 项直出全表页（进入即渲染全部 14 项无需展开 + 视觉联动脚注 + 弹层选模型回调 onSelectFunction）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ApiFunctionAssignmentScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun config(uuid: String, provider: String, model: String, active: Boolean = false) = ApiConfigEntity(
        uuid = uuid,
        providerTypeRaw = "openrouter",
        providerName = provider,
        baseURL = "https://openrouter.ai/api/v1",
        modelName = model,
        apiKeyId = "k-$uuid",
        isActive = active,
        creationDate = 0L,
    )

    private val cfgMain = config("c-main", "OpenRouter", "@preset/story-claude-sonnet-4-5", active = true)
    private val cfgLight = config("c-light", "OpenRouter", "@preset/daily-companion-fast-v2")

    @Test
    fun warmQuickAssignCard_mixedState_pickerSheetShowsFullName_andOpensFullTable() {
        val groupCalls = mutableListOf<Pair<ApiFunctionGroup, String?>>()
        var openFullTableCount = 0

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiFunctionQuickAssignCard(
                        configs = listOf(cfgMain, cfgLight),
                        activeConfig = cfgMain,
                        assignments = mapOf(ApiFunction.CHAT to "c-light"),
                        chatVisionHint = FunctionVisionHint.HAS_VISION,
                        imageVisionHint = FunctionVisionHint.NO_VISION,
                        onSelectGroup = { g, id -> groupCalls += g to id },
                        onOpenFullTable = { openFullTableCount++ },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("各场景用哪个模型").assertIsDisplayed()
        compose.onNodeWithText("已按单项分别指定").assertIsDisplayed()
        compose.onNodeWithText("聊天「+」里可以发照片", substring = true).assertIsDisplayed()
        compose.onNodeWithText("只会被记成「发送了一张图片」", substring = true).assertIsDisplayed()

        // 点击混合态胶囊弹出底部选择弹层，完整展示长模型全称
        compose.onNode(hasText("已按单项分别指定") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("为「主对话与故事创作」选模型").assertIsDisplayed()
        compose.onNodeWithText("@preset/daily-companion-fast-v2").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(listOf(ApiFunctionGroup.CONVERSATION_AND_STORY to "c-light"), groupCalls)

        // 点击底部单一入口直跳 14 项全表
        compose.onNodeWithText("按单个子功能精细指定（14 项）").performClick()
        compose.waitForIdle()
        assertEquals(1, openFullTableCount)
    }

    @Test
    fun liuliQuickAssignCard_mixedState_pickerSheetShowsFullName_andOpensFullTable() {
        val groupCalls = mutableListOf<Pair<ApiFunctionGroup, String?>>()
        var openFullTableCount = 0

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiFunctionQuickAssignCard(
                        configs = listOf(cfgMain, cfgLight),
                        activeConfig = cfgMain,
                        assignments = mapOf(ApiFunction.MEMORY_SUMMARY to "c-light"),
                        chatVisionHint = FunctionVisionHint.NO_VISION,
                        imageVisionHint = FunctionVisionHint.HAS_VISION,
                        onSelectGroup = { g, id -> groupCalls += g to id },
                        onOpenFullTable = { openFullTableCount++ },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("已按单项分别指定").assertIsDisplayed()
        compose.onNodeWithText("聊天「+」里不会出现「照片」", substring = true).assertExists()
        compose.onNodeWithText("自动生成一句文字描述存进记忆", substring = true).assertExists()

        compose.onNode(hasText("已按单项分别指定") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("为「后台记忆与日常生成」选模型").assertIsDisplayed()
        compose.onNodeWithText("@preset/daily-companion-fast-v2").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ApiFunctionGroup.BACKGROUND_AND_DAILY to "c-light"), groupCalls)

        compose.onNodeWithText("按单个子功能精细指定（14 项）").performClick()
        compose.waitForIdle()
        assertEquals(1, openFullTableCount)
    }

    @Test
    fun warmFullTableScreen_rendersAll14ItemsDirectly_andPicksViaSheet() {
        val fnCalls = mutableListOf<Pair<ApiFunction, String?>>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiFunctionAssignmentContent(
                        configs = listOf(cfgMain, cfgLight),
                        activeConfig = cfgMain,
                        assignments = emptyMap(),
                        chatVisionHint = FunctionVisionHint.HAS_VISION,
                        imageVisionHint = FunctionVisionHint.NO_VISION,
                        onSelectFunction = { fn, id -> fnCalls += fn to id },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        // 无需展开，直接验证全部 3 类 14 项存在（按类别顺序滚动覆盖头尾项与两条视觉脚注）
        assertEquals(14, ApiFunctionCategory.entries.sumOf { it.functions.size })
        compose.onNodeWithText("对话").assertIsDisplayed()
        compose.onNodeWithText(ApiFunction.CHAT.displayName).assertIsDisplayed()
        compose.onNodeWithText("聊天「+」里可以发照片", substring = true).assertExists()

        // 点第一项胶囊弹层并选择 cfgLight
        compose.onAllNodesWithText("@preset/story-claude-sonnet-4-5")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("为「聊天对话」选模型").assertIsDisplayed()
        compose.onNodeWithText("@preset/daily-companion-fast-v2").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ApiFunction.CHAT to "c-light"), fnCalls)

        compose.onNode(hasScrollToKeyAction()).performScrollToKey("cat_${ApiFunctionCategory.BACKGROUND.name}")
        compose.onNodeWithText("后台任务").assertIsDisplayed()
        compose.onNodeWithText(ApiFunction.IMAGE_UNDERSTANDING.displayName).assertExists()
        compose.onNodeWithText(ApiFunction.OUR_DAYS.displayName).assertExists()
        compose.onNodeWithText("只会被记成「发送了一张图片」", substring = true).assertExists()

        compose.onNode(hasScrollToKeyAction()).performScrollToKey("cat_${ApiFunctionCategory.CONTENT.name}")
        compose.onNodeWithText("内容生成").assertIsDisplayed()
        compose.onNodeWithText(ApiFunction.WORLD.displayName).assertExists()
    }

    @Test
    fun liuliFullTableScreen_rendersAll14ItemsDirectly_andPicksViaSheet() {
        val fnCalls = mutableListOf<Pair<ApiFunction, String?>>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiFunctionAssignmentContent(
                        configs = listOf(cfgMain, cfgLight),
                        activeConfig = cfgMain,
                        assignments = emptyMap(),
                        chatVisionHint = FunctionVisionHint.NO_VISION,
                        imageVisionHint = FunctionVisionHint.HAS_VISION,
                        onSelect = { fn, id -> fnCalls += fn to id },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("对话").assertIsDisplayed()
        compose.onNodeWithText(ApiFunction.CHAT.displayName).assertIsDisplayed()
        compose.onNodeWithText("聊天「+」里不会出现「照片」", substring = true).assertExists()

        compose.onAllNodesWithText("@preset/story-claude-sonnet-4-5")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("为「聊天对话」选模型").assertIsDisplayed()
        compose.onNodeWithText("@preset/daily-companion-fast-v2").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ApiFunction.CHAT to "c-light"), fnCalls)

        compose.onNode(hasScrollToKeyAction()).performScrollToKey("cat_${ApiFunctionCategory.BACKGROUND.name}")
        compose.onNodeWithText("后台任务").assertIsDisplayed()
        compose.onNodeWithText(ApiFunction.OUR_DAYS.displayName).assertExists()
        compose.onNodeWithText("自动生成一句文字描述存进记忆", substring = true).assertExists()

        compose.onNode(hasScrollToKeyAction()).performScrollToKey("cat_${ApiFunctionCategory.CONTENT.name}")
        compose.onNodeWithText("内容生成").assertIsDisplayed()
        compose.onNodeWithText(ApiFunction.WORLD.displayName).assertExists()
    }
}
