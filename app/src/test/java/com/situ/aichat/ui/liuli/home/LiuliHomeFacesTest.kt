package com.situ.aichat.ui.liuli.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.APP_BOTTOM_NAV_PILL_TAG
import com.situ.aichat.ui.designsystem.AppBottomNavItem
import com.situ.aichat.ui.designsystem.AppNavIcons
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-7：底栏选脸分派（双脸底栏同心琉璃与液态透镜重构 §7 T2-7）。
 * 通过两张脸独有的同心内囊 testTag（[APP_BOTTOM_NAV_PILL_TAG] vs [LIULI_TAB_PILL_TAG]）区分双脸底栏。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliHomeFacesTest {

    @get:Rule
    val compose = createComposeRule()

    private val labels = listOf("聊天", "联系人", "动态", "我")

    private fun show(skin: AppSkin) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = skin) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    SkinnedBottomNav(
                        items = labels.zip(
                            listOf(AppNavIcons.Chat, AppNavIcons.Contacts, AppNavIcons.Moments, AppNavIcons.Profile),
                        ).mapIndexed { i, (label, icon) ->
                            AppBottomNavItem(icon = icon, label = label, selected = i == 0, onClick = {})
                        },
                        opacity = 1f,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun 暖陶下渲染暖陶同心底栏() {
        show(AppSkin.CLAY)
        labels.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithTag(APP_BOTTOM_NAV_PILL_TAG).assertIsDisplayed()
        compose.onNodeWithTag(LIULI_TAB_PILL_TAG).assertDoesNotExist()
    }

    @Test fun 琉璃下渲染琉璃同心玻璃底栏() {
        show(AppSkin.LIULI)
        labels.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithTag(LIULI_TAB_PILL_TAG).assertIsDisplayed()
        compose.onNodeWithTag(APP_BOTTOM_NAV_PILL_TAG).assertDoesNotExist()
    }
}
