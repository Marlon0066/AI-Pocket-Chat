package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.settings.LiuliApiFunctionAssignmentContent
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 卷二 T2-2（E6）：暖陶与琉璃双脸 AI 功能 3 大类快速分工 + 折叠 15 项精细表与视觉联动脚注测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ApiFunctionAssignmentScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun config(uuid: String, provider: String, model: String, active: Boolean = false) = ApiConfigEntity(
        uuid = uuid,
        providerTypeRaw = "openaiCompatible",
        providerName = provider,
        baseURL = "https://example.com/v1",
        modelName = model,
        apiKeyId = "k-$uuid",
        isActive = active,
        creationDate = 0L,
    )

    private val cfgMain = config("c-main", "DeepSeek", "deepseek-chat", active = true)
    private val cfgLight = config("c-light", "Gemini", "gemini-2.5-flash")

    @Test
    fun warmFace_rendersThreeGroups_visionFootnotes_andCollapsed15Items() {
        val groupCalls = mutableListOf<Pair<ApiFunctionGroup, String?>>()
        val fnCalls = mutableListOf<Pair<ApiFunction, String?>>()

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiFunctionAssignmentContent(
                        configs = listOf(cfgMain, cfgLight),
                        activeName = "DeepSeek deepseek-chat",
                        assignments = mapOf(ApiFunction.CHAT to "c-light"),
                        chatVisionHint = FunctionVisionHint.HAS_VISION,
                        imageVisionHint = FunctionVisionHint.NO_VISION,
                        onSelectGroup = { g, id -> groupCalls += g to id },
                        onSelectFunction = { f, id -> fnCalls += f to id },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        // 3 大类全部在场 + 第 1 组混合态显示 + 视觉联动脚注均在场
        compose.onNodeWithText("各场景用哪个模型").assertIsDisplayed()
        compose.onNodeWithText("主对话与故事创作").assertIsDisplayed()
        compose.onNodeWithText("后台记忆与日常生成").assertIsDisplayed()
        compose.onNodeWithText("照片看图理解").assertIsDisplayed()
        compose.onNodeWithText("已按单项分别指定").assertIsDisplayed()
        compose.onNodeWithText("聊天「+」里可以发照片", substring = true).assertIsDisplayed()
        compose.onNodeWithText("只会被记成「发送了一张图片」", substring = true).assertIsDisplayed()

        // 15 项精细表默认收起
        compose.onNodeWithText("人设编译").assertDoesNotExist()

        // 点击「已按单项分别指定」给主对话与故事创作批量指定 Gemini
        compose.onNodeWithText("已按单项分别指定").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Gemini gemini-2.5-flash")[0].performClick()
        compose.waitForIdle()
        assertEquals(listOf(ApiFunctionGroup.CONVERSATION_AND_STORY to "c-light"), groupCalls)

        // 展开 14 项精细指定后可见子功能项
        compose.onNodeWithText("按单个子功能精细指定（14 项）").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("人设编译").assertExists()
        compose.onNodeWithText("我们的日子").assertExists()
        assertEquals(emptyList<Pair<ApiFunction, String?>>(), fnCalls)
    }

    @Test
    fun liuliFace_rendersThreeGroups_selectsGroup_andExpandsFineList() {
        val groupCalls = mutableListOf<Pair<ApiFunctionGroup, String?>>()
        val fnCalls = mutableListOf<Pair<ApiFunction, String?>>()

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiFunctionAssignmentContent(
                        configs = listOf(cfgMain, cfgLight),
                        activeName = "DeepSeek deepseek-chat",
                        assignments = mapOf(ApiFunction.MEMORY_SUMMARY to "c-light"),
                        chatVisionHint = FunctionVisionHint.NO_VISION,
                        imageVisionHint = FunctionVisionHint.HAS_VISION,
                        onSelectGroup = { g, id -> groupCalls += g to id },
                        onSelect = { f, id -> fnCalls += f to id },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("各场景用哪个模型").assertIsDisplayed()
        compose.onNodeWithText("主对话与故事创作").assertIsDisplayed()
        compose.onNodeWithText("后台记忆与日常生成").assertIsDisplayed()
        compose.onNodeWithText("照片看图理解").assertIsDisplayed()
        compose.onNodeWithText("已按单项分别指定").assertIsDisplayed()
        compose.onNodeWithText("聊天「+」里不会出现「照片」", substring = true).assertExists()
        compose.onNodeWithText("自动生成一句文字描述存进记忆", substring = true).assertExists()

        // 精细表默认收起
        compose.onNodeWithText("通知文案").assertDoesNotExist()

        // 点第 2 大类整行弹菜单并选 Gemini
        compose.onNodeWithText("后台记忆与日常生成").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Gemini gemini-2.5-flash")[0].performClick()
        compose.waitForIdle()
        assertEquals(listOf(ApiFunctionGroup.BACKGROUND_AND_DAILY to "c-light"), groupCalls)

        // 展开精细表并确认子功能出现（故事结构化已随故事重构卷一移除）
        compose.onNodeWithText("按单个子功能精细指定（14 项）").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("故事结构化").assertDoesNotExist()
        compose.onNodeWithText("通知文案").assertExists()
        assertEquals(emptyList<Pair<ApiFunction, String?>>(), fnCalls)
    }
}
