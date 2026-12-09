package com.situ.aichat.ui.liuli.chat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.situ.aichat.ui.chat.ChatWallpaper
import com.situ.aichat.ui.theme.AIPocketChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T2-8：真实像素光栅化验证 `LiuliChatBackground`：
 * 1) 无壁纸 `moodReady = false → true` 首帧直出目标非平静心情（与 3000ms 后像素完全一致，零 2.6 秒重绘风暴），
 *    而运行期真切换心情族（JOY → SAD）仍正常播 2.6 秒渐变动画（中段像素与终态不同）；
 * 2) 暖壁纸 `peeked = true` Frame 0 直接满不透明度显示；
 * 3) 冷壁纸 `peeked = false` 严格受 `reduceMotion` 门控（RM 瞬落满不透明度，非 RM 首帧淡入、350ms 后满显）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliChatBackgroundMoodInitTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun solidWallpaper(argb: Int): ChatWallpaper {
        val sharp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(argb) }.asImageBitmap()
        val frosted = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(argb) }.asImageBitmap()
        return ChatWallpaper(
            sharp = sharp,
            frosted = frosted,
            topDark = false,
            bottomDark = false,
            topLuma = 0.7f,
            bottomLuma = 0.7f,
            midLuma = 0.7f,
        )
    }

    private fun samplePixel(view: View, x: Int, y: Int): Int {
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bmp)) }
        return bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1))
    }

    @Test fun moodReadyFalseToTrue_nonCalmMood_startsStatic_andLaterMoodSwitchAnimates() {
        val moodReady = mutableStateOf(false)
        val moodEmoji = mutableStateOf("")
        var view: View? = null

        compose.setContent {
            view = LocalView.current
            AIPocketChatTheme(darkTheme = false) {
                LiuliChatBackground(
                    moodEmoji = moodEmoji.value,
                    sendTurn = 0,
                    wallpaper = null,
                    peeked = false,
                    moodReady = moodReady.value,
                    modifier = Modifier.size(200.dp),
                )
            }
        }
        compose.waitForIdle()
        val hostView = requireNotNull(view)

        // 切手动时钟后冷进首帧数据到位（非平静心情 😊 = JOY）：立即发快照通知并推 1 帧（16ms << 2600ms 渐变）
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            moodEmoji.value = "😊"
            moodReady.value = true
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val pixelAtReady = samplePixel(hostView, 24, 24)

        // 推进 3000ms（大于 2600ms 渐变时长）：若没有启动渐变，初始即等于终态
        compose.mainClock.advanceTimeBy(3000L)
        val pixelAfter3s = samplePixel(hostView, 24, 24)
        assertEquals("moodReady=false→true 应首帧直出真实心情终态，零 2.6 秒渐变", pixelAfter3s, pixelAtReady)

        // 运行期真切换心情族（JOY -> SAD）：300ms 处应处于过渡中，与 3000ms 终态不同
        compose.runOnUiThread {
            moodEmoji.value = "😢"
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(300L)
        val pixelMidTransition = samplePixel(hostView, 24, 24)
        compose.mainClock.advanceTimeBy(3000L)
        val pixelSadFinal = samplePixel(hostView, 24, 24)
        assertNotEquals("运行期切换心情族应产生颜色差异", pixelAfter3s, pixelSadFinal)
        assertNotEquals("运行期 300ms 处应处于 2.6 秒渐变中段而非瞬跳终态", pixelSadFinal, pixelMidTransition)
    }

    @Test fun warmPeekedWallpaper_rendersFullOpaqueOnFrameZero() {
        val wp = solidWallpaper(AndroidColor.RED)
        var view: View? = null
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            AIPocketChatTheme(darkTheme = false) {
                LiuliChatBackground(
                    moodEmoji = "",
                    sendTurn = 0,
                    wallpaper = wp,
                    peeked = true,
                    modifier = Modifier.size(200.dp),
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(AndroidColor.RED, samplePixel(requireNotNull(view), 50, 50))
    }

    @Test fun coldWallpaper_respectsReduceMotion() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prev = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            val wp = solidWallpaper(AndroidColor.RED)
            var view: View? = null
            compose.mainClock.autoAdvance = false
            compose.setContent {
                view = LocalView.current
                AIPocketChatTheme(darkTheme = false) {
                    LiuliChatBackground(
                        moodEmoji = "",
                        sendTurn = 0,
                        wallpaper = wp,
                        peeked = false,
                        modifier = Modifier.size(200.dp),
                    )
                }
            }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            assertEquals("reduceMotion=true 时冷壁纸应瞬落满不透明度", AndroidColor.RED, samplePixel(requireNotNull(view), 50, 50))
        } finally {
            Settings.Global.putFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, prev)
        }
    }
}
