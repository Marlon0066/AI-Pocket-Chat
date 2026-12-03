package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.story.StoryReadyChapter
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4（故事重构卷二 §7）：琉璃阅读器流式浮标与翻旧章胶囊（`LiuliStoryNewContentPill` / `LiuliStoryLiveStatusPill` / `LiuliStoryReadyButton`）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliStoryReaderOverlaysTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(content: @Composable BoxScope.() -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
    }

    @Test
    fun o1_newContentPill_visibleClicks_hiddenAbsent() {
        var jumped = 0
        show { LiuliStoryNewContentPill(visible = true, onClick = { jumped++ }) }
        compose.onNodeWithText("↓ 新内容").assertIsDisplayed().performClick()
        assertEquals(1, jumped)
    }

    @Test
    fun o2_newContentPill_hiddenAbsent() {
        show { LiuliStoryNewContentPill(visible = false, onClick = {}) }
        compose.onNodeWithText("↓ 新内容").assertDoesNotExist()
    }

    @Test
    fun o3_liveStatusPill_watchLiveAndGoChatCallbacks() {
        var watch = 0
        var chat = 0
        show {
            LiuliStoryLiveStatusPill(
                chapterNumber = 3,
                onWatchLive = { watch++ },
                onGoToChat = { chat++ },
            )
        }
        compose.onNodeWithText("正在写第3章 · 查看直播 ›").assertIsDisplayed().performClick()
        assertEquals(1, watch)
        compose.onNodeWithContentDescription("去聊天，生成完成后通知我").performClick()
        assertEquals(1, chat)
    }

    @Test
    fun o4_readyButton_opens() {
        var opened = 0
        show { LiuliStoryReadyButton(StoryReadyChapter("c3", 3), onOpen = { opened++ }) }
        compose.onNodeWithText("第3章写好了 · 翻开 ›").performClick()
        assertEquals(1, opened)
    }
}
