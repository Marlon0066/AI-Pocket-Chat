package com.situ.aichat.ui.liuli.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.ui.chat.CHAT_PLUS_POPOVER_CARD_TAG
import com.situ.aichat.ui.chat.ChatPlusMenuState
import com.situ.aichat.ui.chat.ChatSheetsState
import com.situ.aichat.ui.chat.QuoteTextOnlyHintState
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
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
 * T2-1 琉璃「+」悬浮玻璃小窗测试（图纸 2026-11-29 §4.2 / §4.3 / §7）：
 * 验证 6 项严格自上而下顺序、48dp 行高、208dp 宽、离线/无视觉显隐、送礼清焦、引用态保焦点及英文双语键。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliPlusPanelTest {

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
    ) {
        plusMenu.open()
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                Box(Modifier.fillMaxSize()) {
                    LiuliPlusPopoverContent(
                        sheets = sheets,
                        plusMenu = plusMenu,
                        replyTarget = replyTarget,
                        quoteHint = quoteHint,
                        isOfflineMode = isOfflineMode,
                        chatModelHasVision = chatModelHasVision,
                        reduceMotion = true,
                        anchorBottomPadding = 64.dp,
                        topChromeClearancePx = 120,
                        imeAboveNavPx = { 0 },
                        onClearFocus = { clearFocusCalls++ },
                        onLaunchPhotoPicker = { photoPickerCalls++ },
                    )
                }
            }
        }
    }

    @Test
    fun onlineWithVision_showsSixItemsInStrictTopToBottomOrder_withLockedSize() {
        setPopover()
        val expected = listOf("约见面", "见面", "送礼", "红包", "表情", "照片")
        val cardBounds = compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).getUnclippedBoundsInRoot()
        assertEquals(208f, (cardBounds.right - cardBounds.left).value, 0.5f)

        val rowBounds = expected.map { label ->
            compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        rowBounds.forEachIndexed { idx, bounds ->
            assertEquals("行 ${expected[idx]} 高度应为 48dp", 48f, (bounds.bottom - bounds.top).value, 0.5f)
            if (idx > 0) {
                assertTrue(
                    "${expected[idx - 1]} (${rowBounds[idx - 1].top}) 必须严格在 ${expected[idx]} (${bounds.top}) 之上",
                    rowBounds[idx - 1].top < bounds.top,
                )
            }
        }
    }

    @Test
    fun withoutVision_hidesPhoto_keepsFiveInOrder() {
        setPopover(chatModelHasVision = false)
        compose.onNodeWithText("照片").assertDoesNotExist()
        val expected = listOf("约见面", "见面", "送礼", "红包", "表情")
        val tops = expected.map { compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot().top }
        for (i in 1 until tops.size) {
            assertTrue(tops[i - 1] < tops[i])
        }
    }

    @Test
    fun offlineMode_keepsOnlyStickerAbovePhoto() {
        setPopover(isOfflineMode = true, chatModelHasVision = true)
        listOf("约见面", "见面", "送礼", "红包").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        val stickerTop = compose.onNodeWithText("表情").assertIsDisplayed().getUnclippedBoundsInRoot().top
        val photoTop = compose.onNodeWithText("照片").assertIsDisplayed().getUnclippedBoundsInRoot().top
        assertTrue(stickerTop < photoTop)
    }

    @Test
    fun tappingGift_dismissesPopover_opensGiftSheet_andClearsFocus() {
        setPopover()
        compose.onNodeWithText("送礼").performClick()
        compose.waitForIdle()
        assertFalse(plusMenu.open)
        assertTrue(sheets.showGiftSheet)
        assertFalse(sheets.showRedPacketSheet)
        assertFalse(sheets.showPicker)
        assertEquals(1, clearFocusCalls)
    }

    @Test
    fun tappingStickerWithQuote_dismissesPopover_showsHint_andPreservesFocus() {
        val reply = MessageEntity(
            messageUUID = "q-1",
            conversationUuid = "c-1",
            roleRaw = "assistant",
            content = "在",
            timestamp = 1L,
        )
        setPopover(replyTarget = reply)
        compose.onNodeWithText("表情").performClick()
        compose.waitForIdle()
        assertFalse(plusMenu.open)
        assertFalse(sheets.showPicker)
        assertTrue(quoteHint.visible)
        assertEquals("引用态拦下表情不得清除输入框焦点", 0, clearFocusCalls)
    }

    @Test
    fun tappingPhotoWithQuote_dismissesPopover_showsHint_andPreservesFocus() {
        val reply = MessageEntity(
            messageUUID = "q-2",
            conversationUuid = "c-1",
            roleRaw = "assistant",
            content = "在",
            timestamp = 2L,
        )
        setPopover(replyTarget = reply)
        compose.onNodeWithText("照片").performClick()
        compose.waitForIdle()
        assertFalse(plusMenu.open)
        assertEquals(0, photoPickerCalls)
        assertTrue(quoteHint.visible)
        assertEquals(0, clearFocusCalls)
    }

    @Test
    @Config(sdk = [34], qualifiers = "en-rUS-w411dp-h891dp")
    fun englishLocale_displaysPairedSixLabelsWithin208dp() {
        setPopover()
        val expected = listOf("Schedule Meet", "Meet Now", "Gift", "Red Packet", "Stickers", "Photos")
        val cardBounds = compose.onNodeWithTag(CHAT_PLUS_POPOVER_CARD_TAG).getUnclippedBoundsInRoot()
        assertEquals(208f, (cardBounds.right - cardBounds.left).value, 0.5f)
        val tops = expected.map { label ->
            val bounds = compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertEquals(48f, (bounds.bottom - bounds.top).value, 0.5f)
            bounds.top
        }
        for (i in 1 until tops.size) {
            assertTrue(tops[i - 1] < tops[i])
        }
    }
}
