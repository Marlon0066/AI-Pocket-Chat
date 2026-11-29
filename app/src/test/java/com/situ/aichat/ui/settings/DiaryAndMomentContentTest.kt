package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.diary.DiaryCharacterChoice
import com.situ.aichat.ui.diary.DiarySettingsState
import com.situ.aichat.ui.liuli.settings.LiuliDiaryAndMomentSettingsContent
import com.situ.aichat.ui.moments.MomentSettingsState
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4：「日记与朋友圈」二合一设置页双脸行为测试（卷二 §4.7）：
 * 断言已移除两处评论延迟滑杆与自动点赞开关，保留日记自动生成/笔友/角色评论/写作规则与朋友圈两滑杆。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class DiaryAndMomentContentTest {

    @get:Rule
    val compose = createComposeRule()

    private val sampleDiary = DiarySettingsState(
        autoGenerateEnabled = true,
        autoGenerateTime = "21:30",
        autoPublishEnabled = false,
        exchangePartnerUuid = "",
        commentEnabled = true,
        characters = listOf(DiaryCharacterChoice("c1", "小满", selected = true)),
    )

    @Test fun 暖陶二合一页_无延迟滑杆与自动点赞_写作规则可点() {
        var openedRules = 0
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    DiaryAndMomentSettingsContent(
                        diaryState = sampleDiary,
                        momentState = MomentSettingsState(autoPostFrequency = 2, autoCommentFrequency = 1),
                        onSetDiaryAutoGenerate = {},
                        onSetDiaryAutoTime = {},
                        onSetDiaryAutoPublish = {},
                        onSetExchangePartner = {},
                        onSetDiaryCommentEnabled = {},
                        onToggleDiaryCharacter = {},
                        onOpenWritingRules = { openedRules++ },
                        onSetMomentAutoPost = {},
                        onSetMomentAutoComment = {},
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("日记与交换信").assertExists()
        compose.onNodeWithText("21:30").assertExists()
        compose.onNodeWithText("朋友圈动态").performScrollTo().assertExists()
        compose.onNodeWithText("自动点赞").assertDoesNotExist()
        compose.onNodeWithText("评论延迟").assertDoesNotExist()
        compose.onNodeWithText("日记写作规则").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, openedRules)
    }

    @Test fun 琉璃二合一页_无延迟滑杆与自动点赞_角色勾选回调() {
        val toggled = mutableListOf<String>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliDiaryAndMomentSettingsContent(
                        diaryState = sampleDiary,
                        momentState = MomentSettingsState(autoPostFrequency = 2, autoCommentFrequency = 1),
                        onSetDiaryAutoGenerate = {},
                        onSetDiaryAutoTime = {},
                        onSetDiaryAutoPublish = {},
                        onSetExchangePartner = {},
                        onSetDiaryCommentEnabled = {},
                        onToggleDiaryCharacter = { toggled += it },
                        onOpenWritingRules = {},
                        onSetMomentAutoPost = {},
                        onSetMomentAutoComment = {},
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("小满").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("c1"), toggled)
        compose.onNodeWithText("自动点赞").assertDoesNotExist()
        compose.onNodeWithText("评论延迟").assertDoesNotExist()
        compose.onNodeWithText("自动点赞与日记/朋友圈评论延迟已按 1–2 分钟拟真节奏自动调优。")
            .performScrollTo().assertExists()
    }
}
