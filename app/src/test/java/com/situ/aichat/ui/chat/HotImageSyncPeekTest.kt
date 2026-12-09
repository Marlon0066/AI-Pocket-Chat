package com.situ.aichat.ui.chat

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Color as AColor
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.situ.aichat.sticker.BuiltInStickerCatalog
import com.situ.aichat.sticker.StickerRenderCache
import com.situ.aichat.sticker.StickerService
import com.situ.aichat.ui.theme.AIPocketChatTheme
import com.situ.aichat.ui.gift.GiftImage
import com.situ.aichat.ui.gift.GiftImageStore
import com.situ.aichat.ui.liuli.page.LiuliHeroHeader
import com.situ.aichat.ui.pet.PetAnimationView
import com.situ.aichat.ui.pet.PetSpriteLoader
import com.situ.aichat.ui.pet.PetSpriteManager
import com.situ.aichat.util.ContentImageStore
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T2-2（卷一 §3.1 / E3）：断言 5 处热路径图组件在内存缓存已命中时，
 * `mainClock.autoAdvance = false` 首帧（零协程/IO 推进）直接渲染目标真图，不闪灰框/首字/爪印。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class HotImageSyncPeekTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    @Suppress("DEPRECATION")
    fun tearDown() {
        GiftImageStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        ContentImageStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        StickerRenderCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        PetSpriteLoader.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
    }

    private fun solidBitmap(color: Int, size: Int = 64): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun assertCenterColorCloseTo(tag: String, expected: Color) {
        val pixels = composeRule.onNodeWithTag(tag).captureToImage().toPixelMap()
        val c = pixels[pixels.width / 2, pixels.height / 2]
        assertTrue(
            "[$tag] 首帧中心像素应命中暖缓存目标色 $expected，实得 $c",
            kotlin.math.abs(c.red - expected.red) < 0.08f &&
                kotlin.math.abs(c.green - expected.green) < 0.08f &&
                kotlin.math.abs(c.blue - expected.blue) < 0.08f,
        )
    }

    @Test
    fun giftImage_warmCache_rendersImageOnFrameZeroWithoutAdvancingClock() {
        val sizePx = (64 * composeRule.density.density).toInt()
        GiftImageStore.putForTest("gift_warm_peek_test", sizePx, solidBitmap(AColor.MAGENTA))

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AIPocketChatTheme {
                GiftImage(
                    giftItemId = "gift_warm_peek_test",
                    fallbackSymbol = "gift.fill",
                    size = 64.dp,
                    modifier = Modifier.testTag("warm_gift"),
                    showsShadow = false,
                )
            }
        }
        assertCenterColorCloseTo("warm_gift", Color.Magenta)
    }

    @Test
    fun chatImageBubble_warmCache_rendersImageOnFrameZeroWithoutCrossfade() {
        val thumbPath = "/fake/warm_chat_thumb.jpg"
        ContentImageStore.putForTest(thumbPath, ContentImageStore.THUMBNAIL_EDGE, solidBitmap(AColor.CYAN, 80))

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AIPocketChatTheme {
                androidx.compose.foundation.layout.Box(Modifier.testTag("warm_chat_image")) {
                    ChatImageBubble(
                        imagePath = "/fake/warm_chat_orig.jpg",
                        thumbnailPath = thumbPath,
                        shape = RoundedCornerShape(12.dp),
                        maxWidth = 120.dp,
                        onClick = {},
                        onLongClick = {},
                    )
                }
            }
        }
        assertCenterColorCloseTo("warm_chat_image", Color.Cyan)
    }

    @Test
    fun stickerImage_warmCache_rendersImageOnFrameZeroWithoutPlaceholder() {
        val builtIn = BuiltInStickerCatalog.all.first()
        val source = StickerService.resolveSource(builtIn.id, emptyList())!!
        StickerRenderCache.put(source.cacheKey, solidBitmap(AColor.GREEN, 80))

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AIPocketChatTheme {
                androidx.compose.foundation.layout.Box(Modifier.testTag("warm_sticker")) {
                    StickerImage(stickerId = builtIn.id, customStickers = emptyList(), size = 80.dp)
                }
            }
        }
        assertCenterColorCloseTo("warm_sticker", Color.Green)
    }

    @Test
    fun liuliHeroHeader_warmPeekAvatar_rendersOnFrameZeroWithoutMonogramOrIo() {
        val warmImg = solidBitmap(AColor.RED, 96).asImageBitmap()
        val neverFinishes = CompletableDeferred<androidx.compose.ui.graphics.ImageBitmap?>()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AIPocketChatTheme {
                LiuliHeroHeader(
                    name = "林栀",
                    avatarPath = "/fake/hero_avatar.jpg",
                    relationshipLabel = "朋友",
                    subtitle = "在线",
                    modifier = Modifier.testTag("warm_hero"),
                    loadAvatar = { neverFinishes.await() },
                    peekAvatar = { warmImg },
                )
            }
        }
        composeRule.onNodeWithText("林").assertDoesNotExist()
        // 验证头像已就绪且真图已落笔（中心偏上头像区域含纯红像素）
        val pixels = composeRule.onNodeWithTag("warm_hero").captureToImage().toPixelMap()
        var foundRed = false
        for (y in 0 until pixels.height step 4) {
            for (x in 0 until pixels.width step 4) {
                val c = pixels[x, y]
                if (c.red > 0.9f && c.green < 0.1f && c.blue < 0.1f) {
                    foundRed = true
                    break
                }
            }
            if (foundRed) break
        }
        assertTrue("LiuliHeroHeader 首帧须直接渲染 peekAvatar 红图", foundRed)
    }

    @Test
    fun petAnimationView_warmSpriteCache_rendersOnFrameZeroWithoutPawFallback() {
        val context = RuntimeEnvironment.getApplication()
        val state = PetSpriteManager.AnimationState.IDLE
        for (f in 1..state.frameCount) {
            val path = PetSpriteManager.assetPath("cat", "adult", state.raw, f)
            PetSpriteLoader.load(context, path)
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AIPocketChatTheme {
                PetAnimationView(
                    speciesRaw = "cat",
                    stageRaw = "adult",
                    animationState = state,
                    size = 64.dp,
                    isAnimating = false,
                )
            }
        }
        composeRule.onNodeWithText("🐾").assertDoesNotExist()
    }
}
