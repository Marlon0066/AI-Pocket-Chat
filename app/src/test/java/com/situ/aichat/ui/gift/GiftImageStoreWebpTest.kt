package com.situ.aichat.ui.gift

import com.situ.aichat.gift.GiftCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * T2-3（卷一图纸 §7 / E7）：[GiftImageStore] 加载全部 46 件 WebP 目录礼物图与 DIY 礼物返 null 契约，
 * 同时验证 `assets/giftimages/` 下无残留 `.jpg`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GiftImageStoreWebpTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun allCatalogGiftsDecodeFromWebpAndNoLegacyJpgRemains() = runBlocking {
        assertEquals(46, GiftCatalog.allItems.size)
        val giftDir = File("src/main/assets/giftimages")
        assertTrue("giftimages 目录须存在", giftDir.isDirectory)
        val legacyJpgs = giftDir.listFiles { f -> f.extension.equals("jpg", ignoreCase = true) }.orEmpty()
        assertEquals("assets/giftimages/ 下不应残留旧 .jpg", 0, legacyJpgs.size)

        for (item in GiftCatalog.allItems) {
            val bmp = GiftImageStore.load(context, item.id, targetPx = 160)
            assertNotNull("礼物 ${item.id} 须能从 WebP 解出非空位图", bmp)
            assertTrue("礼物 ${item.id} 尺寸须正数", bmp!!.width > 0 && bmp.height > 0)
        }
    }

    @Test
    fun diyGiftReturnsNull() = runBlocking {
        assertNull(GiftImageStore.load(context, "diy_test", targetPx = 160))
    }
}
