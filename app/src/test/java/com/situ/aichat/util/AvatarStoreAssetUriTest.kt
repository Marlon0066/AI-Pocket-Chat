package com.situ.aichat.util

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T2-1（卷一图纸 §7 / E2, E3）：[AvatarStore] 对 `asset://` 虚拟 URI 的只读解码、缓存命中、
 * 未初始化/缺失静默返 null、以及 [AvatarStore.delete] 仅清缓存不抛异常契约。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarStoreAssetUriTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        AvatarStore.resetForTest()
    }

    @After
    fun tearDown() {
        AvatarStore.resetForTest()
    }

    @Test
    fun uninitializedReturnsNullWithoutThrowing() {
        val uri = BundledArt.nativePortraitUri("su_wan")!!
        assertNull("未调用 init 时加载 asset:// 须静默返 null", AvatarStore.loadBlocking(uri))
        assertNull(AvatarStore.peek(uri))
    }

    @Test
    fun missingAssetReturnsNullAfterInit() = runBlocking {
        AvatarStore.init(context)
        val missing = "${BundledArt.ASSET_URI_PREFIX}world_natives/does_not_exist.webp"
        assertNull(AvatarStore.loadBlocking(missing))
        assertNull(AvatarStore.load(missing))
        assertNull(AvatarStore.peek(missing))
    }

    @Test
    fun validAssetDecodesCachesAndDeletesSafely() = runBlocking {
        AvatarStore.init(context)
        val uri = BundledArt.nativePortraitUri("su_wan")!!

        val first = AvatarStore.loadBlocking(uri)
        assertNotNull("init 后有效 asset:// 须解码出位图", first)
        assertSame("二次 peek 须命中同一 Bitmap 实例", first, AvatarStore.peek(uri))
        assertSame("suspend load 须命中暖缓存", first, AvatarStore.load(uri))

        AvatarStore.delete(uri)
        assertNull("delete 后须清除内存缓存", AvatarStore.peek(uri))
        // 只读资产未被删，可再次解码
        assertNotNull("delete 仅清缓存不删 APK 资产，可再次加载", AvatarStore.loadBlocking(uri))
    }
}
