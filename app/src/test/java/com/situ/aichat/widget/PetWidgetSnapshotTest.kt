package com.situ.aichat.widget

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.pet.toPetWidgetData
import com.situ.aichat.ui.pet.PetSnapshotStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/**
 * T2-2：验证 toPetWidgetData 填入单源 appearanceHash，且 loadPetWidgetBitmap 优先读 3D 证件照、缺失时无缝回退精灵图。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PetWidgetSnapshotTest {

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
    fun `toPetWidgetData populates petUuid and single-source appearanceHash`() {
        val pet = CharacterPetEntity(
            uuid = "pet-widget-1",
            characterUuid = "char-1",
            name = "麻薯",
            speciesRaw = "cat",
            growthStageRaw = "adult",
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(coatId = "calico", finishId = "vinyl")),
        )
        val data = pet.toPetWidgetData(now = 1_700_000_000_000L)
        val expectedHash = PetAppearanceCatalog.appearanceHash(PetAppearanceCatalog.resolve(pet))

        assertEquals("pet-widget-1", data.petUuid)
        assertEquals(expectedHash, data.appearanceHash)
    }

    @Test
    fun `loadPetWidgetBitmap prefers 3d snapshot and falls back to sprite when absent`() = runBlocking {
        val pet = CharacterPetEntity(
            uuid = "pet-widget-2",
            characterUuid = "char-2",
            name = "橘子",
            speciesRaw = "cat",
            growthStageRaw = "baby",
        )
        val data = pet.toPetWidgetData()

        // No 3D snapshot yet -> falls back to existing sprite bitmap (64x64 from assets/petsprites/)
        val fallbackBmp = loadPetWidgetBitmap(context, data)
        assertNotNull("sprite fallback should load from assets/petsprites", fallbackBmp)
        assertEquals(64, fallbackBmp!!.width)

        // Save 256x256 3D portrait snapshot -> loadPetWidgetBitmap now returns the 3D snapshot
        val saved = PetSnapshotStore.saveSnapshots(
            context = context,
            petUuid = data.petUuid,
            appearanceHash = data.appearanceHash,
            portraitBase64 = pngBase64(256, Color.MAGENTA),
            fullBase64 = pngBase64(512, Color.MAGENTA),
        )
        assertTrue(saved)

        val snapshotBmp = loadPetWidgetBitmap(context, data)
        assertNotNull(snapshotBmp)
        assertEquals(256, snapshotBmp!!.width)
        assertEquals(256, snapshotBmp.height)
        assertEquals(Color.MAGENTA, snapshotBmp.getPixel(16, 16))
    }

    @Test
    fun `loadPetWidgetBitmap returns null when both snapshot and sprite asset are missing`() {
        val data = CharacterPetEntity(
            uuid = "pet-missing",
            characterUuid = "char-missing",
            name = "未知",
            speciesRaw = "nonexistent_species",
            growthStageRaw = "baby",
        ).toPetWidgetData()

        assertNull(loadPetWidgetBitmap(context, data))
    }
}
