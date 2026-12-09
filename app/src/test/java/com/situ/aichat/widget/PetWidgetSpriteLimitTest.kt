package com.situ.aichat.widget

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.toPetWidgetData
import com.situ.aichat.ui.pet.PetSnapshotStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * T2-2（覆盖 E7）：验证宠物小组件位图安全降采样上限（`[256, 384]` 钳位）、
 * 1024×1024 大图安全压缩到 ≤ 384px、256×256 原尺寸不变与损坏文件静默回退。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PetWidgetSpriteLimitTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun pngBase64(size: Int, color: Int): String {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    @Before
    @Suppress("DEPRECATION")
    fun setUp() {
        PetSnapshotStore.snapshotDir(context).deleteRecursively()
        PetSnapshotStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
    }

    @After
    @Suppress("DEPRECATION")
    fun tearDown() {
        PetSnapshotStore.snapshotDir(context).deleteRecursively()
        PetSnapshotStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
    }

    @Test
    fun petWidgetMaxEdgePx_clampedTo256To384AcrossDensities() {
        assertEquals(74f, PET_WIDGET_FRAME_MAX_DP, 0.001f)
        assertEquals(256, PET_WIDGET_MIN_EDGE_PX)
        assertEquals(384, PET_WIDGET_MAX_EDGE_PX)

        // 1x: 74 -> 钳至下限 256
        assertEquals(256, petWidgetMaxEdgePx(1.0f))
        // 高密度机 2.875x: ceil(212.75) = 213 -> 钳至下限 256
        assertEquals(256, petWidgetMaxEdgePx(2.875f))
        // 4x: ceil(296) = 296 -> 落在区间内原值保留
        assertEquals(296, petWidgetMaxEdgePx(4.0f))
        // 6x: ceil(444) = 444 -> 钳至上限硬顶 384
        assertEquals(384, petWidgetMaxEdgePx(6.0f))
    }

    @Test
    fun oversized1024Portrait_downscaledWithinLimit_while256Preserved() = runBlocking {
        val bigPet = CharacterPetEntity(
            uuid = "pet-big-1024",
            characterUuid = "char-1",
            name = "大橘",
            speciesRaw = "cat",
            growthStageRaw = "adult",
        )
        val bigData = bigPet.toPetWidgetData()
        assertTrue(
            PetSnapshotStore.saveSnapshots(
                context = context,
                petUuid = bigData.petUuid,
                appearanceHash = bigData.appearanceHash,
                portraitBase64 = pngBase64(1024, Color.CYAN),
                fullBase64 = pngBase64(512, Color.CYAN),
            ),
        )
        val decodedBig = loadPetWidgetBitmap(context, bigData)
        assertNotNull(decodedBig)
        assertTrue("超大 1024 证件照宽度应 ≤ 384，实际=${decodedBig!!.width}", decodedBig.width <= PET_WIDGET_MAX_EDGE_PX)
        assertTrue("超大 1024 证件照高度应 ≤ 384，实际=${decodedBig.height}", decodedBig.height <= PET_WIDGET_MAX_EDGE_PX)
        assertEquals(Color.CYAN, decodedBig.getPixel(16, 16))

        // 正常 256×256 保持原尺寸不压糊
        val normalPet = CharacterPetEntity(
            uuid = "pet-normal-256",
            characterUuid = "char-2",
            name = "小花",
            speciesRaw = "cat",
            growthStageRaw = "adult",
        )
        val normalData = normalPet.toPetWidgetData()
        assertTrue(
            PetSnapshotStore.saveSnapshots(
                context = context,
                petUuid = normalData.petUuid,
                appearanceHash = normalData.appearanceHash,
                portraitBase64 = pngBase64(256, Color.YELLOW),
                fullBase64 = pngBase64(512, Color.YELLOW),
            ),
        )
        val decodedNormal = loadPetWidgetBitmap(context, normalData)
        assertNotNull(decodedNormal)
        assertEquals(256, decodedNormal!!.width)
        assertEquals(256, decodedNormal.height)
    }

    @Test
    fun corruptPortraitFile_fallsBackToSpriteWithoutCrashing() {
        val pet = CharacterPetEntity(
            uuid = "pet-corrupt",
            characterUuid = "char-3",
            name = "团子",
            speciesRaw = "cat",
            growthStageRaw = "baby",
        )
        val data = pet.toPetWidgetData()
        val dir = PetSnapshotStore.snapshotDir(context).apply { mkdirs() }
        File(dir, "${data.petUuid}_portrait_${data.appearanceHash}.png").writeBytes(byteArrayOf(0x00, 0x01, 0x02))

        val bmp = loadPetWidgetBitmap(context, data)
        assertNotNull("损坏证件照文件应静默回退至精灵图", bmp)
        assertEquals(64, bmp!!.width)
    }
}
