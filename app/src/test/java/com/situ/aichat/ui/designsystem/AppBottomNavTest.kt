package com.situ.aichat.ui.designsystem

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.data.model.AppSkin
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

/**
 * T1-2 + T2-1：双态自绘图标族、底栏字阶、暖陶同心底栏几何/语义/角标/不透明度与对比度验证
 * （双脸底栏同心琉璃与液态透镜重构 §7 T1-2 / T2-1 · E1 / E12 / E13）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi")
class AppBottomNavTest {

    @get:Rule
    val compose = createComposeRule()

    private val clicks = IntArray(4)

    private fun VectorNode.allPaths(): List<VectorPath> = when (this) {
        is VectorPath -> listOf(this)
        is VectorGroup -> (0 until size).flatMap { get(it).allPaths() }
    }

    private fun items(selected: Int, badges: IntArray = IntArray(4)): List<AppBottomNavItem> = listOf(
        Triple("聊天", AppNavIcons.Chat, AppNavIcons.ChatFilled),
        Triple("联系人", AppNavIcons.Contacts, AppNavIcons.ContactsFilled),
        Triple("动态", AppNavIcons.Moments, AppNavIcons.MomentsFilled),
        Triple("我", AppNavIcons.Profile, AppNavIcons.ProfileFilled),
    ).mapIndexed { i, (label, icon, selectedIcon) ->
        AppBottomNavItem(icon, label, i == selected, { clicks[i]++ }, badges[i], selectedIcon)
    }

    private fun show(
        selected: Int = 0,
        badges: IntArray = IntArray(4),
        darkTheme: Boolean = false,
        opacity: Float = 1f,
        customItems: List<AppBottomNavItem>? = null,
    ) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = darkTheme, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    AppBottomNav(items = customItems ?: items(selected, badges), opacity = opacity)
                }
            }
        }
        compose.waitForIdle()
    }

    // ────────────────────────── T1-2：图标族、字阶与暖陶对比度金标 ──────────────────────────

    @Test fun 双态图标族八枚齐全且视口二十四乘二十四() {
        val all: List<Pair<String, ImageVector>> = listOf(
            "Chat" to AppNavIcons.Chat,
            "Contacts" to AppNavIcons.Contacts,
            "Moments" to AppNavIcons.Moments,
            "Profile" to AppNavIcons.Profile,
            "ChatFilled" to AppNavIcons.ChatFilled,
            "ContactsFilled" to AppNavIcons.ContactsFilled,
            "MomentsFilled" to AppNavIcons.MomentsFilled,
            "ProfileFilled" to AppNavIcons.ProfileFilled,
        )
        all.forEach { (name, vector) ->
            assertEquals("$name defaultWidth", 24.dp, vector.defaultWidth)
            assertEquals("$name defaultHeight", 24.dp, vector.defaultHeight)
            assertEquals("$name viewportWidth", 24f, vector.viewportWidth, 0.001f)
            assertEquals("$name viewportHeight", 24f, vector.viewportHeight, 0.001f)
            assertTrue("$name 须至少含一条路径", vector.root.allPaths().isNotEmpty())
        }
    }

    @Test fun 实心图标具备镂空与层级分量特征() {
        val chatPaths = AppNavIcons.ChatFilled.root.allPaths()
        assertEquals("ChatFilled 单路径 EvenOdd 镂空", 1, chatPaths.size)
        assertEquals(PathFillType.EvenOdd, chatPaths.first().pathFillType)

        val contactsAlphas = AppNavIcons.ContactsFilled.root.allPaths().map { it.fillAlpha }
        assertTrue("ContactsFilled 含 0.46f 次层", contactsAlphas.any { kotlin.math.abs(it - 0.46f) < 0.001f })
        assertTrue("ContactsFilled 含 1f 前景层", contactsAlphas.any { kotlin.math.abs(it - 1f) < 0.001f })

        val momentsAlphas = AppNavIcons.MomentsFilled.root.allPaths().map { it.fillAlpha }
        assertTrue("MomentsFilled 含 1f 主星", momentsAlphas.any { kotlin.math.abs(it - 1f) < 0.001f })
        assertTrue("MomentsFilled 含 0.62f 副星", momentsAlphas.any { kotlin.math.abs(it - 0.62f) < 0.001f })

        assertEquals(AppBottomNavHeight, 84.dp)
        assertEquals(10.5.sp, AppTypography.navLabel.fontSize)
        assertEquals(13.sp, AppTypography.navLabel.lineHeight)
        assertEquals(FontWeight(520), AppTypography.navLabel.fontWeight)
        assertEquals(10.5.sp, AppTypography.navLabelSelected.fontSize)
        assertEquals(13.sp, AppTypography.navLabelSelected.lineHeight)
        assertEquals(FontWeight(640), AppTypography.navLabelSelected.fontWeight)
    }

    @Test fun 暖陶同心内囊与自绘角标昼夜对比度达标() {
        listOf(LightAppColors to "clay-light", DarkAppColors to "clay-dark").forEach { (c, name) ->
            assertContrast(c.accent.onContainer, c.accent.container, 4.5, "$name onContainer×container")
            assertContrast(c.text.secondary, c.surface.raised, 4.5, "$name text.secondary×raised")
            assertContrast(c.accent.onDeep, c.accent.deepStart, 4.5, "$name badge onDeep×deepStart")
            assertContrast(c.accent.onDeep, c.accent.deepEnd, 4.5, "$name badge onDeep×deepEnd")
        }
    }

    // ────────────────────────── T2-1：暖陶底栏行为、同心几何、自绘角标与不透明度 ──────────────────────────

    @Test fun 四槽语义触达高度与单次点击() {
        show(selected = 1)
        listOf("聊天", "联系人", "动态", "我").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
        compose.onNodeWithText("联系人").assertIsSelected()
        compose.onNodeWithText("聊天").assertIsNotSelected()

        compose.onNodeWithText("动态").performClick()
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 1, 0), clicks.toList())
    }

    @Test fun 同心内囊宽四分之一内轨高五十二且包住图标与文案() {
        show(selected = 2)
        val pill = compose.onNodeWithTag(APP_BOTTOM_NAV_PILL_TAG).getUnclippedBoundsInRoot()
        // 411dp 屏宽 - 左右 20dp gutter - 左右 4dp 同心内距 = 363dp 内轨；1/4 = 90.75dp。
        assertEquals(90.75f, (pill.right - pill.left).value, 1f)
        assertEquals(52f, (pill.bottom - pill.top).value, 0.5f)
        val slot = compose.onNodeWithText("动态").getUnclippedBoundsInRoot()
        assertEquals(52f, (slot.bottom - slot.top).value, 0.5f)
        val label = compose.onNodeWithText("动态", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("标签底边须落在同心内囊内（${label.bottom} <= ${pill.bottom}）", label.bottom <= pill.bottom)
        assertEquals((pill.left + pill.right).value / 2f, (label.left + label.right).value / 2f, 1f)
    }

    @Test fun 自绘角标零不画三显三百显九九加() {
        show(selected = 0, badges = intArrayOf(0, 0, 3, 100))
        compose.onNodeWithText("0").assertDoesNotExist()
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.onNodeWithText("99+").assertIsDisplayed()
    }

    @Test fun 半透模式正常渲染且可点击() {
        show(selected = 0, darkTheme = true, opacity = 0.5f)
        compose.onNodeWithTag(APP_BOTTOM_NAV_PILL_TAG).assertIsDisplayed()
        compose.onNodeWithText("我").performClick()
        compose.waitForIdle()
        assertEquals(listOf(0, 0, 0, 1), clicks.toList())
    }

    @Test fun 空列表安全渲染不画错位内囊() {
        show(customItems = emptyList())
        compose.onNodeWithTag(APP_BOTTOM_NAV_PILL_TAG).assertDoesNotExist()
    }
}
