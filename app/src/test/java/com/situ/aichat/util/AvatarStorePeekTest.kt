package com.situ.aichat.util

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T1-5（图纸 §7 / E12）：[AvatarStore.peek] 暖缓存同步命中契约。
 * 未缓存 / null / 空串返 null；经 [AvatarStore.load] 入缓存后同步命中同实例；[AvatarStore.delete] 后返 null。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarStorePeekTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun peekReturnsNullForMissingOrUncachedAndHitsAfterLoad() = runBlocking {
        assertNull("null 路径须返 null", AvatarStore.peek(null))
        assertNull("空路径须返 null", AvatarStore.peek(""))
        assertNull("未缓存路径须返 null", AvatarStore.peek("/nonexistent/avatar.jpg"))

        val src = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val savedPath = AvatarStore.save(context, src)
        assertNotNull("测试头像须落盘成功", savedPath)
        val path = savedPath!!

        assertNull("仅落盘未解码前 peek 须返 null", AvatarStore.peek(path))

        val loaded = AvatarStore.load(path)
        assertNotNull("load 后须返回位图", loaded)
        assertSame("已缓存后 peek 须同步命中同一 Bitmap 实例", loaded, AvatarStore.peek(path))

        AvatarStore.delete(path)
        assertNull("delete 清缓存后 peek 须返 null", AvatarStore.peek(path))
    }
}
