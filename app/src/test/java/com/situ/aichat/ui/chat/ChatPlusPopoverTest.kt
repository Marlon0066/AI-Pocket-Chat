package com.situ.aichat.ui.chat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.GlassFrame
import com.situ.aichat.ui.theme.AIPocketChatTheme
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
 * T2-2 暖陶「+」悬浮玻璃小窗测试（图纸 2026-11-29 §4.2 / §4.4 / §7）：
 * 验证 6 项严格顺序、48dp 行高、208dp 宽、有/无壁纸双材质渲染、离线/无视觉显隐、引用拦截保焦点与正常清焦。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ChatPlusPopoverTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)
    private val sheets = ChatSheetsState()
    private val quoteHint = QuoteTextOnlyHintState()
    private val plusMenu = ChatPlusMenuState()
    private var clearFocusCalls = 0
    private var photoPickerCalls = 0

    private fun setPopover(
        isOfflineMode: Boolean = false,
        chatModelHasVision: Boolean = true,
        replyTarget: MessageEntity? = null,
        wpFrosted: ImageBitmap? = null,
        wpBottomDark: Boolean = false,
        darkTheme: Boolean = false,
    ) {
        plusMenu.open()
        compose.setContent {
            AIPocketChatTheme(darkTheme = darkTheme) {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    GlassFrame(Modifier.fillMaxSize()) {
                        ChatPlusPopoverContent(
                            plusMenu = plusMenu,
                            sheets = sheets,
                            replyTarget = replyTarget,
                            quoteHint = quoteHint,
                            isOfflineMode = isOfflineMode,
                            chatModelHasVision = chatModelHasVision,
                            wpFrosted = wpFrosted,
                            wpBottomDark = wpBottomDark,
                            reduceMotion = true,
                            bottomBarHeightPx = { 64 },
                            imeAboveNavPx = { 0 },
                            topChromeClearancePx = 100,
                            onClearFocus = { clearFocusCalls++ },
                            onLaunchPhotoPicker = { photoPickerCalls++ },
                        )
                    }
                }
            }
        }
    }

    @Test
    fun noWallpaperLight_showsSixItemsInOrder_with208dpWidthAnd48dpRowHeight() {
        setPopover(wpFrosted = null, darkTheme = false)
        val expected = listOf("约见面", "见面", "送礼", "红包", "表情", "照片")
        val cardBounds = compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).getUnclippedBoundsInRoot()
        assertEquals(208f, (cardBounds.right - cardBounds.left).value, 0.5f)

        val rows = expected.map { compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
        rows.forEachIndexed { i, b ->
            assertEquals(48f, (b.bottom - b.top).value, 0.5f)
            if (i > 0) assertTrue(rows[i - 1].top < b.top)
        }
    }

    @Test
    fun noWallpaperDark_rendersCleanly() {
        setPopover(wpFrosted = null, darkTheme = true)
        compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).assertIsDisplayed()
        compose.onNodeWithText("约见面").assertIsDisplayed()
        compose.onNodeWithText("照片").assertIsDisplayed()
    }

    @Test
    fun withWallpaperBackdrop_lightAndDark_renderCleanly() {
        val frosted = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).asImageBitmap()
        setPopover(wpFrosted = frosted, wpBottomDark = true, darkTheme = true)
        val cardBounds = compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals(208f, (cardBounds.right - cardBounds.left).value, 0.5f)
        compose.onNodeWithText("送礼").assertIsDisplayed()
    }

    @Test
    fun withWallpaperBackdropLight_rendersCleanly() {
        val frosted = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).asImageBitmap()
        setPopover(wpFrosted = frosted, wpBottomDark = false, darkTheme = false)
        compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).assertIsDisplayed()
        compose.onNodeWithText("红包").assertIsDisplayed()
    }

    @Test
    fun withoutVisionAndOffline_hideExpectedEntries() {
        setPopover(isOfflineMode = true, chatModelHasVision = false)
        listOf("约见面", "见面", "送礼", "红包", "照片").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        compose.onNodeWithText("表情").assertIsDisplayed()
    }

    @Test
    fun tappingNormalPhoto_dismissesClearsFocusLaunchesPicker() {
        setPopover()
        compose.onNodeWithText("照片").performClick()
        compose.waitForIdle()
        assertFalse(plusMenu.open)
        assertEquals(1, clearFocusCalls)
        assertEquals(1, photoPickerCalls)
    }

    @Test
    fun tappingStickerWithQuote_dismissesShowsHintPreservesFocus() {
        val reply = MessageEntity(
            messageUUID = "q-clay",
            conversationUuid = "c-1",
            roleRaw = "assistant",
            content = "嗯",
            timestamp = 10L,
        )
        setPopover(replyTarget = reply)
        compose.onNodeWithText("表情").performClick()
        compose.waitForIdle()
        assertFalse(plusMenu.open)
        assertFalse(sheets.showPicker)
        assertTrue(quoteHint.visible)
        assertEquals(0, clearFocusCalls)
    }

    @Test
    @Config(sdk = [34], qualifiers = "en-rUS-w411dp-h891dp")
    fun englishLocale_displaysAllSixLabelsInOrder() {
        setPopover()
        val expected = listOf("Schedule Meet", "Meet Now", "Gift", "Red Packet", "Stickers", "Photos")
        val tops = expected.map { compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot().top }
        for (i in 1 until tops.size) assertTrue(tops[i - 1] < tops[i])
    }
}
