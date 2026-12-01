package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.entity.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1 聊天「+」悬浮小窗单源纯函数与瞬态状态机测试（图纸 2026-11-29 §3.1 / §5 E1-E5 / §7）。
 * 断言均从图纸规格独立反推：6 项自上而下严格顺序为 约见面 → 见面 → 送礼 → 红包 → 表情 → 照片。
 */
class ChatPlusMenuTest {

    @Test
    fun buildActions_onlineWithVision_returnsAllSixInLockedOrder() {
        assertEquals(
            listOf(
                ChatPlusMenuAction.FUTURE_MEET,
                ChatPlusMenuAction.MEET,
                ChatPlusMenuAction.GIFT,
                ChatPlusMenuAction.RED_PACKET,
                ChatPlusMenuAction.STICKER,
                ChatPlusMenuAction.PHOTO,
            ),
            buildChatPlusMenuActions(isOfflineMode = false, chatModelHasVision = true),
        )
    }

    @Test
    fun buildActions_onlineWithoutVision_hidesPhotoPreservesOrder() {
        assertEquals(
            listOf(
                ChatPlusMenuAction.FUTURE_MEET,
                ChatPlusMenuAction.MEET,
                ChatPlusMenuAction.GIFT,
                ChatPlusMenuAction.RED_PACKET,
                ChatPlusMenuAction.STICKER,
            ),
            buildChatPlusMenuActions(isOfflineMode = false, chatModelHasVision = false),
        )
    }

    @Test
    fun buildActions_offlineWithVision_keepsStickerThenPhoto() {
        assertEquals(
            listOf(ChatPlusMenuAction.STICKER, ChatPlusMenuAction.PHOTO),
            buildChatPlusMenuActions(isOfflineMode = true, chatModelHasVision = true),
        )
    }

    @Test
    fun buildActions_offlineWithoutVision_keepsStickerOnly() {
        assertEquals(
            listOf(ChatPlusMenuAction.STICKER),
            buildChatPlusMenuActions(isOfflineMode = true, chatModelHasVision = false),
        )
    }

    @Test
    fun state_toggleOpenDismiss_areIdempotentAndPredictable() {
        val state = ChatPlusMenuState()
        assertFalse(state.open)

        state.dismiss()
        assertFalse(state.open)

        state.open()
        assertTrue(state.open)
        state.open()
        assertTrue(state.open)

        state.toggle()
        assertFalse(state.open)
        state.toggle()
        assertTrue(state.open)

        state.dismiss()
        assertFalse(state.open)
        state.dismiss()
        assertFalse(state.open)
    }

    @Test
    fun executeAction_normalGift_dismissesClearsFocusOpensGiftSheet() {
        val plusMenu = ChatPlusMenuState().apply { open() }
        val sheets = ChatSheetsState()
        val quoteHint = QuoteTextOnlyHintState()
        var clearFocusCalls = 0
        var photoCalls = 0

        executeChatPlusMenuAction(
            action = ChatPlusMenuAction.GIFT,
            plusMenu = plusMenu,
            sheets = sheets,
            replyTarget = null,
            quoteHint = quoteHint,
            onClearFocus = { clearFocusCalls++ },
            onLaunchPhotoPicker = { photoCalls++ },
        )

        assertFalse(plusMenu.open)
        assertEquals(1, clearFocusCalls)
        assertEquals(0, photoCalls)
        assertTrue(sheets.showGiftSheet)
        assertFalse(quoteHint.visible)
    }

    @Test
    fun executeAction_quoteActive_blocksStickerAndPhotoWithoutClearingFocus() {
        val reply = MessageEntity(
            messageUUID = "m-1",
            conversationUuid = "c-1",
            roleRaw = "assistant",
            content = "你好",
            timestamp = 1L,
        )
        listOf(ChatPlusMenuAction.STICKER, ChatPlusMenuAction.PHOTO).forEach { blockedAction ->
            val plusMenu = ChatPlusMenuState().apply { open() }
            val sheets = ChatSheetsState()
            val quoteHint = QuoteTextOnlyHintState()
            var clearFocusCalls = 0
            var photoCalls = 0

            executeChatPlusMenuAction(
                action = blockedAction,
                plusMenu = plusMenu,
                sheets = sheets,
                replyTarget = reply,
                quoteHint = quoteHint,
                onClearFocus = { clearFocusCalls++ },
                onLaunchPhotoPicker = { photoCalls++ },
            )

            assertFalse("动作 $blockedAction 仍须收起小窗", plusMenu.open)
            assertEquals("引用态拦下 $blockedAction 绝不清除焦点", 0, clearFocusCalls)
            assertEquals(0, photoCalls)
            assertFalse(sheets.showPicker)
            assertTrue("引用态须点亮提示", quoteHint.visible)
        }
    }

    @Test
    fun executeAction_allSixNormalActions_dispatchToDistinctTargets() {
        val sheets = ChatSheetsState()
        val quoteHint = QuoteTextOnlyHintState()
        var clearFocusCalls = 0
        var photoCalls = 0

        ChatPlusMenuAction.entries.forEach { action ->
            val plusMenu = ChatPlusMenuState().apply { open() }
            executeChatPlusMenuAction(
                action = action,
                plusMenu = plusMenu,
                sheets = sheets,
                replyTarget = null,
                quoteHint = quoteHint,
                onClearFocus = { clearFocusCalls++ },
                onLaunchPhotoPicker = { photoCalls++ },
            )
            assertFalse(plusMenu.open)
        }

        assertEquals(6, clearFocusCalls)
        assertEquals(1, photoCalls)
        assertTrue(sheets.showFutureMeetingSheet)
        assertTrue(sheets.showManualMeetingSheet)
        assertTrue(sheets.showGiftSheet)
        assertTrue(sheets.showRedPacketSheet)
        assertTrue(sheets.showPicker)
    }
}
