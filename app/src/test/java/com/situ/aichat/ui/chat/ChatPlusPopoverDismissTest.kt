package com.situ.aichat.ui.chat

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.GlassFrame
import com.situ.aichat.ui.theme.AIPocketChatTheme
import com.situ.aichat.ui.liuli.chat.LiuliInputBar
import com.situ.aichat.ui.liuli.chat.LiuliPlusPopoverContent
import com.situ.aichat.ui.liuli.chat.LiuliPlusPopoverScrim
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3 双脸「+」悬浮玻璃小窗关闭路径与矮屏高度钳位测试（图纸 2026-11-29 §5 E6/E7 / §7，取代 LiuliPanelDismissOnTapTest）：
 * 1. 外部透明遮罩点击收小窗且不误触背后气泡；
 * 2. 点「×」收小窗；
 * 3. 点输入框一击同时收小窗并触发输入框聚焦；
 * 4. 系统返回键（BackHandler）收小窗；
 * 5. `h=480dp` 矮屏 + 键盘态下小窗高被安全钳位在顶栏下方且可滚动点击到底部项。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ChatPlusPopoverDismissTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    @Test
    fun liuliScrimTap_dismissesPopoverWithoutHittingBehindBubble() {
        val plusMenu = ChatPlusMenuState().apply { open() }
        var bubbleClicks = 0

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .testTag("behind_bubble")
                            .clickable { bubbleClicks++ },
                    )
                    LiuliPlusPopoverScrim(plusMenu = plusMenu)
                    LiuliPlusPopoverContent(
                        sheets = ChatSheetsState(),
                        plusMenu = plusMenu,
                        replyTarget = null,
                        quoteHint = QuoteTextOnlyHintState(),
                        isOfflineMode = false,
                        chatModelHasVision = true,
                        reduceMotion = true,
                        anchorBottomPadding = 64.dp,
                        topChromeClearancePx = 100,
                        imeAboveNavPx = { 0 },
                        onClearFocus = {},
                        onLaunchPhotoPicker = {},
                    )
                }
            }
        }

        assertTrue(plusMenu.open)
        compose.onNodeWithTag(CHAT_PLUS_POPOVER_SCRIM_TAG).performClick()
        compose.waitForIdle()

        assertFalse("点击遮罩必须收起小窗", plusMenu.open)
        assertEquals("遮罩点击不得穿透到背后气泡", 0, bubbleClicks)
    }

    @Test
    fun clayScrimTap_dismissesPopoverWithoutHittingBehindContent_andLeavesBottomBarUncovered() {
        val plusMenu = ChatPlusMenuState().apply { open() }
        var behindClicks = 0

        compose.setContent {
            val density = LocalDensity.current
            val barPx = with(density) { 64.dp.roundToPx() }
            val imePx = with(density) { 200.dp.roundToPx() }
            AIPocketChatTheme {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    GlassFrame(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clickable { behindClicks++ },
                        )
                        ChatPlusPopoverContent(
                            plusMenu = plusMenu,
                            sheets = ChatSheetsState(),
                            replyTarget = null,
                            quoteHint = QuoteTextOnlyHintState(),
                            isOfflineMode = false,
                            chatModelHasVision = true,
                            wpFrosted = null,
                            wpBottomDark = false,
                            reduceMotion = true,
                            bottomBarHeightPx = { barPx },
                            imeAboveNavPx = { imePx },
                            topChromeClearancePx = 100,
                            onClearFocus = {},
                            onLaunchPhotoPicker = {},
                        )
                    }
                }
            }
        }

        // 遮罩必须紧贴顶部 y=0、底缘停在 891 - 64 - 200 = 627dp，绝不下移盖住输入栏！
        val scrimBounds = compose.onNodeWithTag(CHAT_PLUS_POPOVER_SCRIM_TAG).getUnclippedBoundsInRoot()
        assertEquals(0f, scrimBounds.top.value, 0.5f)
        assertEquals(891f - 64f - 200f, scrimBounds.bottom.value, 0.5f)

        compose.onNodeWithTag(CHAT_PLUS_POPOVER_SCRIM_TAG).performClick()
        compose.waitForIdle()

        assertFalse(plusMenu.open)
        assertEquals(0, behindClicks)
    }

    @Test
    fun tappingCloseButton_andTappingInputField_oneTapDismissesAndFocuses() {
        val plusMenu = ChatPlusMenuState().apply { open() }
        var input by mutableStateOf("")
        var inputFocused by mutableStateOf(false)

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                Box(Modifier.fillMaxSize()) {
                    LiuliPlusPopoverScrim(plusMenu = plusMenu)
                    LiuliInputBar(
                        input = input,
                        onInputChange = { input = it },
                        onSend = { true },
                        panelOpen = plusMenu.open,
                        onTogglePanel = { plusMenu.toggle() },
                        onDismissPlusMenu = { plusMenu.dismiss() },
                        inputFieldModifier = Modifier.onFocusChanged { inputFocused = it.isFocused },
                        characterName = "林微",
                        replyTarget = null,
                        onClearReply = {},
                        quoteHint = QuoteTextOnlyHintState(),
                        pendingCalendarAction = null,
                        onConfirmCalendar = {},
                        onCancelCalendar = {},
                        voiceDraft = null,
                        draftPlaying = false,
                        onPlayDraft = {},
                        onCancelDraft = {},
                        onSendDraft = {},
                        onRetryTranscription = {},
                        micPermissionGranted = true,
                        onRequestMicPermission = {},
                        onStartRecording = {},
                        onRecordingDrag = {},
                        onFinishRecording = {},
                        voiceRecording = false,
                        voiceRecordingLevel = 0f,
                        voiceRecordingDurationMs = 0L,
                        voiceRecordingCancelling = false,
                        offlineImmersiveInput = false,
                        offlineThemeColor = Color.Blue,
                        reduceMotion = true,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    LiuliPlusPopoverContent(
                        sheets = ChatSheetsState(),
                        plusMenu = plusMenu,
                        replyTarget = null,
                        quoteHint = QuoteTextOnlyHintState(),
                        isOfflineMode = false,
                        chatModelHasVision = true,
                        reduceMotion = true,
                        anchorBottomPadding = 64.dp,
                        topChromeClearancePx = 100,
                        imeAboveNavPx = { 0 },
                        onClearFocus = {},
                        onLaunchPhotoPicker = {},
                    )
                }
            }
        }

        // 1) 点「×」直接收起小窗
        compose.onNodeWithContentDescription("关闭功能面板").performClick()
        compose.waitForIdle()
        assertFalse("点 × 应收起小窗", plusMenu.open)

        // 2) 重开小窗后一击点输入框 → 同一击内收小窗且聚焦
        compose.onNodeWithContentDescription("打开功能面板").performClick()
        compose.waitForIdle()
        assertTrue(plusMenu.open)

        compose.onNodeWithText("说点什么…").performClick()
        compose.waitForIdle()
        assertFalse("点输入框一击必须收起小窗", plusMenu.open)
        assertTrue("点输入框一击必须同时聚焦输入框", inputFocused)
    }

    @Test
    fun systemBackKey_dismissesPopover() {
        val plusMenu = ChatPlusMenuState().apply { open() }
        var backDispatcher: OnBackPressedDispatcher? = null

        compose.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                Box(Modifier.fillMaxSize()) {
                    BackHandler(enabled = plusMenu.open) { plusMenu.dismiss() }
                    LiuliPlusPopoverContent(
                        sheets = ChatSheetsState(),
                        plusMenu = plusMenu,
                        replyTarget = null,
                        quoteHint = QuoteTextOnlyHintState(),
                        isOfflineMode = false,
                        chatModelHasVision = true,
                        reduceMotion = true,
                        anchorBottomPadding = 64.dp,
                        topChromeClearancePx = 100,
                        imeAboveNavPx = { 0 },
                        onClearFocus = {},
                        onLaunchPhotoPicker = {},
                    )
                }
            }
        }

        assertTrue(plusMenu.open)
        compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).assertIsDisplayed()
        compose.runOnUiThread { checkNotNull(backDispatcher).onBackPressed() }
        compose.waitForIdle()
        assertFalse("系统返回键应收起小窗", plusMenu.open)
        compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h480dp")
    fun shortScreenWithIme_clampsLiuliPopoverBelowTopChrome_andRemainsScrollable() {
        val plusMenu = ChatPlusMenuState().apply { open() }
        val sheets = ChatSheetsState()
        var photoClicks = 0

        compose.setContent {
            val density = LocalDensity.current
            val topChromePx = with(density) { 80.dp.roundToPx() }
            val imePx = with(density) { 160.dp.roundToPx() }
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                Box(Modifier.fillMaxSize()) {
                    LiuliPlusPopoverContent(
                        sheets = sheets,
                        plusMenu = plusMenu,
                        replyTarget = null,
                        quoteHint = QuoteTextOnlyHintState(),
                        isOfflineMode = false,
                        chatModelHasVision = true,
                        reduceMotion = true,
                        anchorBottomPadding = 64.dp,
                        topChromeClearancePx = topChromePx,
                        imeAboveNavPx = { imePx },
                        onClearFocus = {},
                        onLaunchPhotoPicker = { photoClicks++ },
                    )
                }
            }
        }

        val card = compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val cardHeight = (card.bottom - card.top).value
        // 480 - 80(topChrome) - 64(bottomAnchor) - 160(ime) - 8(topBreath) = 168dp，严格小于 6 项自然高 304dp
        assertTrue("矮屏小窗高 $cardHeight 必须被钳位（< 304dp 且 ≤ 170dp）", cardHeight <= 170f)
        assertTrue("矮屏小窗顶缘 ${card.top.value} 不得顶进 80dp 顶栏", card.top.value >= 79.5f)

        // 可内部滚动至最底部的「照片」并点击生效
        compose.onNodeWithText("照片").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, photoClicks)
        assertFalse(plusMenu.open)
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h480dp")
    fun shortScreenWithIme_clampsClayPopoverBelowTopChrome_andRemainsScrollable() {
        val plusMenu = ChatPlusMenuState().apply { open() }
        var photoClicks = 0

        compose.setContent {
            val density = LocalDensity.current
            val topChromePx = with(density) { 80.dp.roundToPx() }
            val barPx = with(density) { 64.dp.roundToPx() }
            val imePx = with(density) { 160.dp.roundToPx() }
            AIPocketChatTheme {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    GlassFrame(Modifier.fillMaxSize()) {
                        ChatPlusPopoverContent(
                            plusMenu = plusMenu,
                            sheets = ChatSheetsState(),
                            replyTarget = null,
                            quoteHint = QuoteTextOnlyHintState(),
                            isOfflineMode = false,
                            chatModelHasVision = true,
                            wpFrosted = null,
                            wpBottomDark = false,
                            reduceMotion = true,
                            bottomBarHeightPx = { barPx },
                            imeAboveNavPx = { imePx },
                            topChromeClearancePx = topChromePx,
                            onClearFocus = {},
                            onLaunchPhotoPicker = { photoClicks++ },
                        )
                    }
                }
            }
        }

        val card = compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val cardHeight = (card.bottom - card.top).value
        // 480 - 80(topChrome) - 64(bar) - 160(ime) - 16(上下 8dp×2) = 160dp
        assertTrue("暖陶矮屏小窗高 $cardHeight 必须被钳位（≤ 162dp）", cardHeight <= 162f)
        assertTrue("暖陶矮屏小窗顶缘 ${card.top.value} 不得顶进 80dp 顶栏", card.top.value >= 79.5f)

        compose.onNodeWithText("照片").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, photoClicks)
        assertFalse(plusMenu.open)
    }
}
