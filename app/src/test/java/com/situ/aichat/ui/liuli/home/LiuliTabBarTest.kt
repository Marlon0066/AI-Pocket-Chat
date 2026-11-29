package com.situ.aichat.ui.liuli.home

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppBottomNavItem
import com.situ.aichat.ui.designsystem.AppNavIcons
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-2..T2-6：琉璃同心轻浮底栏行为、几何、静动分离透镜、横滑拖选/边界/取消与减弱动效验证
 * （双脸底栏同心琉璃与液态透镜重构 §7 T2-2..T2-6 · E2..E10）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi")
class LiuliTabBarTest {

    @get:Rule
    val compose = createComposeRule()

    private val clicks = IntArray(4)
    private lateinit var haptics: AppHaptics
    private var selectedState by mutableIntStateOf(0)

    @After fun restoreAnimatorScale() {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    private fun buildItems(
        selected: Int,
        badges: IntArray = IntArray(4),
        labels: List<String> = listOf("聊天", "联系人", "动态", "我"),
    ): List<AppBottomNavItem> = listOf(
        AppNavIcons.Chat to AppNavIcons.ChatFilled,
        AppNavIcons.Contacts to AppNavIcons.ContactsFilled,
        AppNavIcons.Moments to AppNavIcons.MomentsFilled,
        AppNavIcons.Profile to AppNavIcons.ProfileFilled,
    ).mapIndexed { i, (icon, filled) ->
        AppBottomNavItem(
            icon = icon,
            label = labels[i],
            selected = i == selected,
            onClick = { clicks[i]++; selectedState = i },
            badgeCount = badges[i],
            selectedIcon = filled,
        )
    }

    private fun show(
        selected: Int = 0,
        badges: IntArray = IntArray(4),
        labels: List<String> = listOf("聊天", "联系人", "动态", "我"),
        fontScale: Float = 1f,
    ) {
        selectedState = selected
        haptics = mockk(relaxed = true)
        compose.setContent {
            val baseDensity = LocalDensity.current
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(
                    LocalAppHaptics provides haptics,
                    LocalDensity provides Density(baseDensity.density, fontScale = fontScale),
                ) {
                    LiuliTabBar(items = buildItems(selectedState, badges, labels))
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun 四槽语义触达高度点击恰一次与角标边界() {
        show(selected = 1, badges = intArrayOf(0, 0, 3, 100))
        listOf("聊天", "联系人", "动态", "我").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
        compose.onNodeWithText("联系人").assertIsSelected()
        compose.onNodeWithText("聊天").assertIsNotSelected()
        compose.onNodeWithText("0").assertDoesNotExist()
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.onNodeWithText("99+").assertIsDisplayed()

        compose.onNodeWithText("动态").performClick()
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 1, 0), clicks.toList())
        verify(exactly = 1) { haptics.selection() }
    }

    @Test fun 同心内囊四边等距四dp且包住标签与大字英文不破版() {
        show(selected = 1)
        val pill = compose.onNodeWithTag(LIULI_TAB_PILL_TAG).getUnclippedBoundsInRoot()
        // 411dp 屏宽 - 左右 20dp gutter - 左右 4dp 内距 = 363dp 内轨；1/4 = 90.75dp；高 = 60 - 8 = 52dp。
        assertEquals(90.75f, (pill.right - pill.left).value, 1f)
        assertEquals(52f, (pill.bottom - pill.top).value, 0.5f)
        val label = compose.onNodeWithText("联系人", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("标签底边须落于内囊内（${label.bottom} <= ${pill.bottom}）", label.bottom <= pill.bottom)
        assertEquals((pill.left + pill.right).value / 2f, (label.left + label.right).value / 2f, 1f)
    }

    @Test fun 大字体英文文案仍完整落于五十二dp内囊() {
        show(selected = 1, labels = listOf("Chats", "Contacts", "Moments", "Me"), fontScale = 1.3f)
        val pill = compose.onNodeWithTag(LIULI_TAB_PILL_TAG).getUnclippedBoundsInRoot()
        assertEquals(52f, (pill.bottom - pill.top).value, 0.5f)
        val label = compose.onNodeWithText("Contacts", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("1.3x 英文标签仍应完整落于内囊内", label.bottom <= pill.bottom)
    }

    @Test fun 静止态绝不挂载透镜叠层() {
        show(selected = 0)
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertDoesNotExist()
    }

    @Test fun 按住横滑跨三槽唤醒透镜并仅松手单次提交目标() {
        show(selected = 0)
        val slotWpx = with(compose.density) { 90.75.dp.toPx() }
        compose.onNodeWithText("聊天").performTouchInput {
            down(center)
            repeat(9) { moveBy(Offset(slotWpx / 3f, 0f), delayMillis = 16L) }
        }
        compose.mainClock.advanceTimeBy(80L)
        compose.waitForIdle()
        // 拖动中途：透镜在场、每跨槽微震、途中零提前导航。
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertExists()
        assertEquals("横滑中途绝不提前触发导航", listOf(0, 0, 0, 0), clicks.toList())
        verify(atLeast = 3) { haptics.selection() }

        compose.onNodeWithText("聊天").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals("松手仅触发目标末槽恰一次", listOf(0, 0, 0, 1), clicks.toList())
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertDoesNotExist()
    }

    @Test fun 横滑拖回原槽零导航且越界橡皮筋吸附端槽() {
        show(selected = 1)
        val slotWpx = with(compose.density) { 90.75.dp.toPx() }
        // 拖到槽 2 再回到槽 1 松手：不重复触发导航。
        compose.onNodeWithText("联系人").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(slotWpx / 4f, 0f), delayMillis = 16L) }
            repeat(4) { moveBy(Offset(-slotWpx / 4f, 0f), delayMillis = 16L) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 0, 0), clicks.toList())

        // 向右拖出轨道右界外松手：橡皮筋回弹并准确吸附末槽 3。
        compose.onNodeWithText("联系人").performTouchInput {
            down(center)
            repeat(12) { moveBy(Offset(slotWpx / 3f, 0f), delayMillis = 16L) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 0, 1), clicks.toList())

        // 向左拖出轨道左界外松手：准确吸附首槽 0。
        compose.onNodeWithText("我").performTouchInput {
            down(center)
            repeat(14) { moveBy(Offset(-slotWpx / 3f, 0f), delayMillis = 16L) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(1, 0, 0, 1), clicks.toList())
    }

    @Test fun 横滑中途取消卸载透镜零导航且垂滑不接管() {
        show(selected = 0)
        val slotWpx = with(compose.density) { 90.75.dp.toPx() }
        compose.onNodeWithText("聊天").performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(slotWpx / 3f, 0f), delayMillis = 16L) }
        }
        compose.mainClock.advanceTimeBy(80L)
        compose.waitForIdle()
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertExists()

        compose.onNodeWithText("聊天").performTouchInput { cancel() }
        compose.waitForIdle()
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertDoesNotExist()
        assertEquals("手势取消绝不触发导航", listOf(0, 0, 0, 0), clicks.toList())

        // 垂向滑过底栏：立即让出，不唤醒透镜、不触发导航。
        compose.onNodeWithText("联系人").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, -40f), delayMillis = 16L) }
            repeat(4) { moveBy(Offset(slotWpx / 2f, 0f), delayMillis = 16L) }
        }
        compose.mainClock.advanceTimeBy(80L)
        compose.waitForIdle()
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertDoesNotExist()
        compose.onNodeWithText("联系人").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 0, 0), clicks.toList())
    }

    @Test fun 减弱动效下拖动不挂载透镜但松手仍切槽() {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        show(selected = 0)
        val slotWpx = with(compose.density) { 90.75.dp.toPx() }
        compose.onNodeWithText("聊天").performTouchInput {
            down(center)
            repeat(9) { moveBy(Offset(slotWpx / 3f, 0f), delayMillis = 16L) }
        }
        compose.mainClock.advanceTimeBy(80L)
        compose.waitForIdle()
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertDoesNotExist()

        compose.onNodeWithText("聊天").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 0, 1), clicks.toList())
    }

    @Test fun 横滑松手首帧与延迟路由更新期间内囊绝不回跳旧槽() {
        // 独立复核回归：模拟真实 NavHost 路由晚 2 帧才更新 selectedIndex；
        // 松手后的每一帧内囊左沿都必须留在目标槽附近，绝不出现 1 帧回跳旧槽（槽 0）的闪屏。
        var deferredTarget = -1
        selectedState = 0
        haptics = mockk(relaxed = true)
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    val items = listOf(
                        AppNavIcons.Chat to AppNavIcons.ChatFilled,
                        AppNavIcons.Contacts to AppNavIcons.ContactsFilled,
                        AppNavIcons.Moments to AppNavIcons.MomentsFilled,
                        AppNavIcons.Profile to AppNavIcons.ProfileFilled,
                    ).mapIndexed { i, (icon, filled) ->
                        AppBottomNavItem(
                            icon = icon,
                            label = listOf("聊天", "联系人", "动态", "我")[i],
                            selected = i == selectedState,
                            onClick = { clicks[i]++; deferredTarget = i },
                            selectedIcon = filled,
                        )
                    }
                    LiuliTabBar(items = items)
                }
            }
        }
        compose.waitForIdle()
        val slotWdp = 90.75f
        val slotWpx = with(compose.density) { slotWdp.dp.toPx() }
        val startLeft = compose.onNodeWithTag(LIULI_TAB_PILL_TAG).getUnclippedBoundsInRoot().left.value

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("聊天").performTouchInput {
            down(center)
            repeat(9) { moveBy(Offset(slotWpx / 3f, 0f), delayMillis = 16L) }
        }
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        val beforeReleaseLeft = compose.onNodeWithTag(LIULI_TAB_PILL_TAG).getUnclippedBoundsInRoot().left.value
        assertTrue("拖动到位时内囊应位于末槽附近（$beforeReleaseLeft > ${startLeft + slotWdp * 2.5f}）", beforeReleaseLeft > startLeft + slotWdp * 2.5f)

        // 松手：此时 NavHost 尚未回写 selectedState（仍为 0）
        compose.onNodeWithText("聊天").performTouchInput { up() }
        assertEquals(3, deferredTarget)
        for (frame in 1..12) {
            if (frame == 3) selectedState = deferredTarget
            compose.mainClock.advanceTimeByFrame()
            val left = compose.onNodeWithTag(LIULI_TAB_PILL_TAG).getUnclippedBoundsInRoot().left.value
            assertTrue("松手后第 $frame 帧内囊左沿不得回跳旧槽（实得 $left，须 > ${startLeft + slotWdp * 2.4f}）", left > startLeft + slotWdp * 2.4f)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 0, 1), clicks.toList())
        compose.onNodeWithTag(LIULI_TAB_LENS_TAG).assertDoesNotExist()
    }
}
