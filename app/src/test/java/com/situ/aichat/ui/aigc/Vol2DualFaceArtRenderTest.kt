package com.situ.aichat.ui.aigc

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.PeopleAlt
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.worldbook.WorldBookTemplates
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.BundledEmptyArt
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.WorldBookCoverThumb
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.diary.DiaryDetailBody
import com.situ.aichat.ui.diary.DiaryEmptyState
import com.situ.aichat.ui.liuli.home.LiuliHomeEmpty
import com.situ.aichat.ui.liuli.onboarding.LiuliOnboardingScreen
import com.situ.aichat.ui.moments.MomentsEmptyState
import com.situ.aichat.ui.onboarding.OnboardingScreen
import com.situ.aichat.ui.ourdays.OurDayStampBadge
import com.situ.aichat.ui.ourdays.OurDaysEmptyState
import com.situ.aichat.ui.promise.PromiseLedgerEmptyState
import com.situ.aichat.ui.schedule.ScheduleEmptyState
import com.situ.aichat.ui.story.StoryEmptyState
import com.situ.aichat.ui.theme.AIPocketChatTheme
import com.situ.aichat.util.BundledArt
import com.situ.aichat.util.EmptyArtKey
import com.situ.aichat.util.StampArt
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * T2-1（卷二图纸 §7 / E1, E2, E4, E5, E7）：双脸水彩资产打包完整性、首启 5 页引导首屏无裁切、
 * 世界书封面双脸渲染、8 大空态浅深渲染与 CTA 可点、日记来信邮票/压花印渲染冒烟。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class Vol2DualFaceArtRenderTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    private fun render(skin: AppSkin, dark: Boolean, content: @Composable () -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = dark, skin = skin) {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    content()
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun vol2Assets_all20WebpFilesExistAndNonEmpty() {
        val assetsRoot = File("src/main/assets")
        assertTrue("src/main/assets 应存在", assetsRoot.isDirectory)
        val paths = buildList {
            (0..4).forEach { add(BundledArt.onboardingAssetPath(it)!!) }
            WorldBookTemplates.all.forEach { add(BundledArt.worldBookCoverAssetPath(it.id)!!) }
            EmptyArtKey.entries.forEach { add(BundledArt.emptyStateAssetPath(it)) }
            StampArt.entries.forEach { add(BundledArt.stampAssetPath(it)) }
        }
        assertEquals("卷二全集应恰有 5 + 3 + 8 + 4 = 20 张 WebP", 20, paths.size)
        for (rel in paths) {
            val f = File(assetsRoot, rel)
            assertTrue("缺少或为空资产：$rel", f.isFile && f.length() > 0L)
        }
    }

    @Test
    fun clayOnboarding_pages4And5ButtonsDisplayedWithoutScroll() {
        var completed = 0
        render(AppSkin.CLAY, dark = false) { OnboardingScreen(onComplete = { completed++ }) }
        compose.onNodeWithText("你的 AI 虚拟伴侣").assertIsDisplayed()
        repeat(3) {
            compose.onRoot().performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        compose.onNodeWithText("开始体验").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("去设置").assertIsDisplayed()
        compose.onNodeWithText("稍后再说").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, completed)
    }

    @Test
    fun liuliOnboarding_darkModeButtonsDisplayedWithoutScroll() {
        var completed = 0
        render(AppSkin.LIULI, dark = true) { LiuliOnboardingScreen(onComplete = { completed++ }) }
        compose.onNodeWithText("你的 AI 虚拟伴侣").assertIsDisplayed()
        repeat(3) {
            compose.onRoot().performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        compose.onNodeWithText("开始体验").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("去设置").assertIsDisplayed()
        compose.onNodeWithText("稍后再说").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, completed)
    }

    @Test
    fun worldBookCoverThumb_rendersKnownAndUnknownIds() {
        render(AppSkin.LIULI, dark = false) {
            Row {
                WorldBookCoverThumb("xianzhou")
                WorldBookCoverThumb("shanghai")
                WorldBookCoverThumb("wasteland")
                WorldBookCoverThumb("unknown_custom_id")
            }
        }
    }

    @Test
    fun emptyStates_liuliDarkRenderAndCtaClickable() {
        var clicks = 0
        render(AppSkin.LIULI, dark = true) {
            LiuliHomeEmpty(
                icon = Icons.AutoMirrored.Filled.Chat,
                title = "空聊",
                subtitle = "发第一句",
                ctaText = "开始聊天",
                onCta = { clicks++ },
                artKey = EmptyArtKey.CHAT,
            )
        }
        compose.onNodeWithText("开始聊天").assertIsDisplayed().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun emptyStates_clayAndSharedRenderAndCtaClickable() {
        var clicks = 0
        render(AppSkin.CLAY, dark = true) {
            Column {
                MomentsEmptyState { TextButton(onClick = { clicks++ }) { Text("发一条动态") } }
                DiaryEmptyState { TextButton(onClick = { clicks++ }) { Text("写第一篇") } }
                PromiseLedgerEmptyState()
                StoryEmptyState { TextButton(onClick = { clicks++ }) { Text("开启故事") } }
                OurDaysEmptyState(title = "空日子", body = "一起走过")
                ScheduleEmptyState(icon = Icons.AutoMirrored.Filled.EventNote, text = "今日无日程")
                LiuliHomeEmpty(
                    icon = Icons.Filled.PeopleAlt,
                    title = "空联系人",
                    subtitle = "新建角色",
                    ctaText = "去新建",
                    onCta = { clicks++ },
                    artKey = EmptyArtKey.CONTACTS,
                )
                BundledEmptyArt(key = EmptyArtKey.CHAT, fallback = {})
                OurDayStampBadge(emphasized = true, hasMeeting = false)
                OurDayStampBadge(emphasized = false, hasMeeting = true)
                OurDayStampBadge(emphasized = false, hasMeeting = false)
            }
        }
        compose.onNodeWithText("发一条动态").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun diaryDetailBody_letterModeRendersContentWithStamps() {
        val letterText = "亲爱的，今天风很软，路过街角花店时替你买了束洋甘菊。\n\n晚上记得早点休息。"
        render(AppSkin.CLAY, dark = false) {
            DiaryDetailBody(
                content = letterText,
                style = AppTheme.typography.kaiBody,
                isLetter = true,
            )
        }
        compose.onNodeWithText("晚上记得早点休息。").assertIsDisplayed()
    }
}
