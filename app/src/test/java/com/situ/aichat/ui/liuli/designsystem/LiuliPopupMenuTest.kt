package com.situ.aichat.ui.liuli.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp

/**
 * T2-16：琉璃弹出菜单 [LiuliPopupMenu] 的行为面（图纸 2026-09-05 卷二C §7 · §4.11）。
 *
 * 钉三件：两项都渲染得出、点一项 = 回调恰一次 + 菜单自己关掉（`onDismiss` 也恰一次）、行触达 ≥48
 * 而行版位仍是 40（§3.2 锁定值）。danger 项的红字色由 T1 对比测与装机担保，此处只钉它存在且可点。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliPopupMenuTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) { content() }
            }
        }
    }

    @Test fun 两项都渲染_含danger项() {
        show {
            LiuliPopupMenu(
                expanded = true,
                onDismiss = {},
                items = listOf(
                    LiuliMenuEntry("改期") {},
                    LiuliMenuEntry("取消约定", danger = true) {},
                ),
            )
        }
        compose.onNodeWithText("改期").assertIsDisplayed()
        compose.onNodeWithText("取消约定").assertIsDisplayed()
        // 行版位恒 40（§3.2）= 触达：紧贴的兄弟行不外溢（R2 🔴-1·外溢会让后一行抢前一行底边的点击）。
        val bounds = compose.onNodeWithText("改期").getUnclippedBoundsInRoot()
        assertEquals("菜单行高", 40f, (bounds.bottom - bounds.top).value, 0.5f)
    }

    /**
     * R2 🔴-1 回归锁：点「改期」**底边 2dp 之内**必须仍是「改期」——两行若各自外溢 48 触达，后一行
     * （「取消约定」·不可撤销）会盖进前一行底边，Compose 命中测试后声明者优先 → 点改期却取消了约定。
     */
    @Test fun 点前一行底边_不会串到后一行的danger项() {
        var reschedule = 0
        var cancel = 0
        show {
            LiuliPopupMenu(
                expanded = true,
                onDismiss = {},
                items = listOf(
                    LiuliMenuEntry("改期") { reschedule++ },
                    LiuliMenuEntry("取消约定", danger = true) { cancel++ },
                ),
            )
        }
        compose.onNodeWithText("改期").performTouchInput { click(Offset(centerX, height - 2.dp.toPx())) }
        assertEquals("点的是改期底边", 1, reschedule)
        assertEquals("绝不能串到取消约定", 0, cancel)
    }

    @Test fun 点一项_回调恰一次且菜单关闭恰一次() {
        var reschedule = 0
        var cancel = 0
        var dismissed = 0
        show {
            LiuliPopupMenu(
                expanded = true,
                onDismiss = { dismissed++ },
                items = listOf(
                    LiuliMenuEntry("改期") { reschedule++ },
                    LiuliMenuEntry("取消约定", danger = true) { cancel++ },
                ),
            )
        }
        compose.onNodeWithText("取消约定").performClick()
        assertEquals(0, reschedule)
        assertEquals(1, cancel)
        assertEquals("点完必须自己收起来", 1, dismissed)
    }

    @Test fun expanded为false时一个节点都不冒() {
        show {
            LiuliPopupMenu(expanded = false, onDismiss = {}, items = listOf(LiuliMenuEntry("改期") {}))
        }
        assertEquals(
            "收起态必须整棵子树都不在（Popup 不许留空 window）",
            0,
            compose.onAllNodes(hasText("改期")).fetchSemanticsNodes().size,
        )
    }

    @Test fun 超多条目受限于最大高度320dp且支持滚动选中末项() {
        var picked = ""
        show {
            LiuliPopupMenu(
                expanded = true,
                onDismiss = {},
                items = (1..25).map { idx ->
                    LiuliMenuEntry("音色选项-$idx") { picked = "音色选项-$idx" }
                },
            )
        }
        val firstBounds = compose.onNodeWithText("音色选项-1").getUnclippedBoundsInRoot()
        compose.onNodeWithText("音色选项-25").performScrollTo().performClick()
        assertEquals("音色选项-25", picked)
        // 验证菜单容器实际高度受 320dp 限制，而非 25 * 40 = 1000dp
        val lastBounds = compose.onNodeWithText("音色选项-25").getUnclippedBoundsInRoot()
        assertTrue(
            "菜单可视底边应远小于 1000dp（实测 bottom=${lastBounds.bottom.value}, firstTop=${firstBounds.top.value}）",
            (lastBounds.bottom.value - firstBounds.top.value) <= 325f,
        )
    }

    @Test fun enabled为false的条目呈禁用态且点击不触发回调也不关闭菜单() {
        var disabledClicks = 0
        var enabledClicks = 0
        var dismissed = 0
        show {
            LiuliPopupMenu(
                expanded = true,
                onDismiss = { dismissed++ },
                items = listOf(
                    LiuliMenuEntry("重新检测能力", enabled = false) { disabledClicks++ },
                    LiuliMenuEntry("复制配置") { enabledClicks++ },
                ),
            )
        }
        compose.onNodeWithText("重新检测能力").assertIsNotEnabled().performClick()
        assertEquals(0, disabledClicks)
        assertEquals("禁用条目被点时绝不能关菜单", 0, dismissed)

        compose.onNodeWithText("复制配置").performClick()
        assertEquals(1, enabledClicks)
        assertEquals(1, dismissed)
    }
}
