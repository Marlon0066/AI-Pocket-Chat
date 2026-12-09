package com.situ.aichat.ui.liuli.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.math.abs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3 琉璃顶栏行为（图纸 2026-09-05 卷二A §7·Robolectric·范式照 `AppFormBarTest`）。
 *
 * 钉的是**行为面**（长相属像素域，由 §4.2 落值 + C4 装机担保）：副标回退链（日程优先→心情）、
 * 见面态换「结束见面」且藏通话钮（E13）、`canStartCall=false` 无通话钮、加载态不显假名、
 * 名片点击带 uuid 回调。屏尺寸钉真机档——太小会把右侧钮推出可视区致 `performClick` 静默不命中（PITFALLS §1e）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliChatTopBarTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    private fun topBar(
        characterName: String = "云野",
        loading: Boolean = false,
        innerStateLine: String? = null,
        scheduleStatus: String? = null,
        moodEmoji: String = "",
        moodText: String = "",
        isInOfflineMode: Boolean = false,
        characterUuid: String? = "uuid-1",
        canStartCall: Boolean = true,
        onOpenProfile: (String) -> Unit = {},
        onEndMeeting: () -> Unit = {},
    ) {
        setContent {
            LiuliChatTopBar(
                characterName = characterName,
                loading = loading,
                avatarPath = null,
                innerStateLine = innerStateLine,
                scheduleStatus = scheduleStatus,
                moodEmoji = moodEmoji,
                moodText = moodText,
                isInOfflineMode = isInOfflineMode,
                characterUuid = characterUuid,
                onBack = {},
                onOpenProfile = onOpenProfile,
                onEndMeeting = onEndMeeting,
                canStartCall = canStartCall,
                onStartCall = {},
            )
        }
    }

    private fun setContent(block: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) { block() }
        }
    }

    @Test fun subtitle_prefersScheduleStatus_overMood() {
        topBar(scheduleStatus = "在写稿", moodEmoji = "😊", moodText = "很开心")
        compose.onNodeWithText("在写稿").assertIsDisplayed()
        compose.onNodeWithText("😊 很开心").assertDoesNotExist()
    }

    @Test fun subtitle_fallsBackToMoodRow_whenNoSchedule() {
        topBar(scheduleStatus = null, moodEmoji = "😊", moodText = "很开心")
        compose.onNodeWithText("😊 很开心").assertIsDisplayed()
    }

    @Test fun offlineMode_showsEndMeeting_andHidesCallButton() {
        var ended = 0
        topBar(isInOfflineMode = true, canStartCall = true, onEndMeeting = { ended++ })
        compose.onNodeWithText("结束见面").assertIsDisplayed()
        compose.onNodeWithContentDescription("语音通话").assertDoesNotExist()
        compose.onNodeWithText("结束见面").performClick()
        assertEquals(1, ended)
    }

    @Test fun callButton_absent_whenCannotStartCall() {
        topBar(canStartCall = false)
        compose.onNodeWithContentDescription("语音通话").assertDoesNotExist()
        // 正向证据：同一组合里返回钮在场 —— 证明「找不到通话钮」不是整棵树没渲染。
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
    }

    @Test fun callButton_present_whenCanStartCall_andNotOffline() {
        topBar(canStartCall = true, isInOfflineMode = false)
        compose.onNodeWithContentDescription("语音通话").assertIsDisplayed()
        compose.onNodeWithText("结束见面").assertDoesNotExist()
    }

    @Test fun loading_showsNoFakeName() {
        topBar(characterName = "云野", loading = true)
        compose.onNodeWithText("云野").assertDoesNotExist()
        compose.onNodeWithText("聊天").assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
    }

    @Test fun nameCard_click_opensProfileWithUuid() {
        var opened: String? = null
        topBar(onOpenProfile = { opened = it })
        compose.onNodeWithText("云野").performClick()
        assertEquals("uuid-1", opened)
    }

    @Test fun nameCard_notClickable_whenUuidMissing() {
        var opened: String? = null
        topBar(characterUuid = null, onOpenProfile = { opened = it })
        compose.onNodeWithText("云野").performClick()
        assertEquals(null, opened)
    }

    // ── 副标链：日程 → 「此刻」→ 心情（卷二B 接上「此刻」·2026-09-29 用户拍板改日程优先） ──────────

    @Test fun schedule_winsOverInnerStateLine() {
        topBar(innerStateLine = "有点想你。", scheduleStatus = "在写稿", moodText = "还行")
        compose.onNodeWithText("在写稿").assertIsDisplayed()
        compose.onNodeWithText("有点想你。").assertDoesNotExist()
        compose.onNodeWithText("还行").assertDoesNotExist()
    }

    @Test fun noInnerStateLine_fallsBackToSchedule() {
        topBar(innerStateLine = null, scheduleStatus = "在写稿", moodText = "还行")
        compose.onNodeWithText("在写稿").assertIsDisplayed()
        compose.onNodeWithText("还行").assertDoesNotExist()
    }

    @Test fun noSchedule_showsInnerStateLine_overMood() {
        topBar(innerStateLine = "有点想你。", scheduleStatus = null, moodEmoji = "😊", moodText = "还行")
        compose.onNodeWithText("有点想你。").assertIsDisplayed()
        compose.onNodeWithText("😊 还行").assertDoesNotExist()
    }

    /** 日程那档截 8 字素簇加「…」；「此刻」那句原样（截断只属于日程串）。 */
    @Test fun longSchedule_truncated_innerLineShownWhole() {
        topBar(innerStateLine = "今天心情很好，说话都带笑。", scheduleStatus = "在咖啡店窗边看一本旧书 📖")
        compose.onNodeWithText("在咖啡店窗边看一…").assertIsDisplayed()
        compose.onNodeWithText("今天心情很好，说话都带笑。").assertDoesNotExist()
    }

    /** 日程结束（→ null）时交叉淡化到「此刻」那句且原样不截；日程再出现时切回日程（走 Crossfade 真路径）。 */
    @Test fun scheduleEnds_crossfadesToInnerLine_andBack() {
        val schedule = mutableStateOf<String?>("在写稿")
        val inner = "今天心情很好，说话都带笑。"
        setContent {
            LiuliChatTopBar(
                characterName = "云野", loading = false, avatarPath = null,
                innerStateLine = inner, scheduleStatus = schedule.value,
                moodEmoji = "", moodText = "", isInOfflineMode = false, characterUuid = "uuid-1",
                onBack = {}, onOpenProfile = {}, onEndMeeting = {}, canStartCall = true, onStartCall = {},
            )
        }
        compose.onNodeWithText("在写稿").assertIsDisplayed()
        schedule.value = null
        compose.waitForIdle()
        compose.onNodeWithText(inner).assertIsDisplayed()
        compose.onNodeWithText("在写稿").assertDoesNotExist()
        schedule.value = "在散步"
        compose.waitForIdle()
        compose.onNodeWithText("在散步").assertIsDisplayed()
        compose.onNodeWithText(inner).assertDoesNotExist()
    }

    // ── T1：合流纯函数 ──────────────────────────────────────────────────────

    @Test fun subtitleTop_order_and_truncation() {
        assertEquals("在写稿", liuliSubtitleTop("在写稿", "有点想你。"))
        assertEquals("在咖啡店窗边看一…", liuliSubtitleTop("在咖啡店窗边看一本旧书 📖", "有点想你。"))
        assertEquals("今天心情很好，说话都带笑。", liuliSubtitleTop(null, "今天心情很好，说话都带笑。"))
        assertNull(liuliSubtitleTop(null, null))
    }

    // ── T2-7 冷进稳框 + 首次副标题直出（用户拍板 #4A）────────────────────────────

    @Test fun coldLoading_reservesRightSpacer_matchingReadyCallButtonWidth() {
        val loadingState = mutableStateOf(true)
        val canCallState = mutableStateOf(false)
        setContent {
            LiuliChatTopBar(
                characterName = "云野",
                loading = loadingState.value,
                avatarPath = null,
                innerStateLine = null,
                scheduleStatus = null,
                moodEmoji = "",
                moodText = "",
                isInOfflineMode = false,
                characterUuid = "uuid-1",
                onBack = {},
                onOpenProfile = {},
                onEndMeeting = {},
                canStartCall = canCallState.value,
                onStartCall = {},
            )
        }
        val headingMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        val loadingRight = compose.onNode(headingMatcher).getUnclippedBoundsInRoot().right.value
        compose.onNodeWithContentDescription("语音通话").assertDoesNotExist()

        loadingState.value = false
        canCallState.value = true
        compose.waitForIdle()
        val readyRight = compose.onNode(headingMatcher).getUnclippedBoundsInRoot().right.value

        assertTrue(
            "冷进占位期名片右缘($loadingRight)应与就绪态($readyRight)一致，消除 50dp 宽窄跳动",
            abs(loadingRight - readyRight) < 1f,
        )

        // 反向对照：loading=false 且 canStartCall=false 时不占位，名片应向右侧扩宽约 50dp（40+10）
        canCallState.value = false
        compose.waitForIdle()
        val noCallRight = compose.onNode(headingMatcher).getUnclippedBoundsInRoot().right.value
        assertTrue(
            "非加载无通话态名片($noCallRight)应比有通话态($readyRight)更宽",
            noCallRight > readyRight + 40f,
        )
    }

    @Test fun firstNonEmptySubtitle_snapsImmediately_subsequentChangeCrossfades() {
        val schedule = mutableStateOf<String?>(null)
        setContent {
            LiuliChatTopBar(
                characterName = "云野",
                loading = false,
                avatarPath = null,
                innerStateLine = null,
                scheduleStatus = schedule.value,
                moodEmoji = "",
                moodText = "",
                isInOfflineMode = false,
                characterUuid = "uuid-1",
                onBack = {},
                onOpenProfile = {},
                onEndMeeting = {},
                canStartCall = true,
                onStartCall = {},
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("在写稿").assertDoesNotExist()

        // 切手动时钟后首次收到非空副标题：直出呈现，1 帧即显示，无需等 300ms
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            schedule.value = "在写稿"
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("在写稿").assertIsDisplayed()

        // 后续切换：走正常 300ms Crossfade，100ms 时旧/新两节点并存
        compose.runOnUiThread {
            schedule.value = "在散步"
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(100L)
        compose.onNodeWithText("在写稿").assertExists()
        compose.onNodeWithText("在散步").assertExists()

        compose.mainClock.advanceTimeBy(400L)
        compose.onNodeWithText("在散步").assertIsDisplayed()
        compose.onNodeWithText("在写稿").assertDoesNotExist()
    }
}
