package com.situ.aichat.ui.sticker

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.situ.aichat.data.repository.StickerRepository
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * T2-7（卷二 §3.3 / E9）：验证 [StickerImportViewModel.pickImage] 采样解码预览图（不按全尺寸 OOM 解码），
 * 同时完整保留原始 `bytes` 供落盘与动图判定。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickerImportViewModelTest {

    @Test
    fun pickImage_downsamplesHugeImageForPreview_whilePreservingOriginalBytes() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.cacheDir, "huge_sticker_test.png")
        val src = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.RED)
        FileOutputStream(file).use { src.compress(Bitmap.CompressFormat.PNG, 100, it) }
        src.recycle()
        val expectedBytes = file.readBytes()

        try {
            val vm = StickerImportViewModel(context, mockk<StickerRepository>(relaxed = true))
            vm.pickImage(Uri.fromFile(file))

            withTimeout(5_000) {
                while (vm.state.value.bytes == null) {
                    ShadowLooper.idleMainLooper()
                    delay(10)
                }
            }
            val state = vm.state.value
            assertArrayEquals("必须完整保留原始字节用于保存/动图判定", expectedBytes, state.bytes)
            val preview = state.preview
            assertNotNull(preview)
            assertTrue(
                "1200x1200 预览应经 ImageScaler.decodeSampled(512) 降采样而非原尺寸解码，实际=${preview!!.width}x${preview.height}",
                maxOf(preview.width, preview.height) < 1200,
            )
        } finally {
            file.delete()
        }
    }
}
