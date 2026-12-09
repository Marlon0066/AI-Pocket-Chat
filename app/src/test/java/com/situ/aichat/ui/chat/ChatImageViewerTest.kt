package com.situ.aichat.ui.chat

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.util.ContentImageStore
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-8：全屏图片查看器 `ChatImageViewer`（关闭钮 / 保存胶囊钮 / 失效兜底态 / 独立轻提示条 / 时长常量锁定）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ChatImageViewerTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    @Before
    fun setUp() {
        mockkObject(ContentImageStore)
    }

    @After
    fun tearDown() {
        unmockkObject(ContentImageStore)
    }

    @Test
    fun `锁定轻提示时长常量为2200ms`() {
        assertEquals(2_200L, VIEWER_TOAST_DURATION_MS)
    }

    @Test
    fun `原图就绪时显示关闭钮与保存胶囊并可点击保存与关闭`() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        coEvery { ContentImageStore.load("/ok/photo.jpg", any()) } returns bmp

        var dismissed = 0
        val saved = mutableListOf<String>()

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                ChatImageViewer(
                    imagePath = "/ok/photo.jpg",
                    onDismiss = { dismissed++ },
                    onSaveImage = { saved += it },
                    viewerToast = "已保存到相册",
                )
            }
        }

        compose.waitUntil(5_000) { compose.onAllNodesWithText("保存").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("保存").assertIsDisplayed().performClick()
        assertEquals(listOf("/ok/photo.jpg"), saved)

        compose.onNodeWithText("已保存到相册").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭").assertIsDisplayed().performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun `原图缺失时显示失效占位且隐藏保存按钮_关闭钮仍可用`() {
        coEvery { ContentImageStore.load("/missing/photo.jpg", any()) } returns null
        var dismissed = 0

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                ChatImageViewer(
                    imagePath = "/missing/photo.jpg",
                    onDismiss = { dismissed++ },
                    onSaveImage = {},
                )
            }
        }

        compose.waitUntil(5_000) { compose.onAllNodesWithText("图片已失效").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("图片已失效").assertIsDisplayed()
        compose.onNodeWithText("原图文件已被移除或无法读取").assertIsDisplayed()
        compose.onNodeWithText("保存").assertDoesNotExist()
        compose.onNodeWithContentDescription("关闭").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun `保存进行中点击保存按钮既不重复触发保存也不穿透误关查看器`() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        coEvery { ContentImageStore.load("/ok/saving.jpg", any()) } returns bmp
        var dismissed = 0
        var saveClicks = 0

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                ChatImageViewer(
                    imagePath = "/ok/saving.jpg",
                    onDismiss = { dismissed++ },
                    onSaveImage = { saveClicks++ },
                    saving = true,
                )
            }
        }

        compose.waitUntil(5_000) { compose.onAllNodesWithText("保存").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("保存").performClick()
        assertEquals("saving=true 时不能重复触发保存", 0, saveClicks)
        assertEquals("saving=true 时点击不能穿透关掉全屏查看器", 0, dismissed)
    }
}
