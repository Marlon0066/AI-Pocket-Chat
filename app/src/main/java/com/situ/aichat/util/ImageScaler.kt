package com.situ.aichat.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.math.max

/**
 * Shared image downscaling used by both [AvatarStore] (character avatars, 512px) and
 * [ContentImageStore] (moment/diary photos, 1024px). The algorithm is identical — a two-pass
 * `inSampleSize` decode to avoid OOM on huge gallery images, then an exact scale so the longest
 * edge equals `maxEdge` — only the cap differs, so it lives here once (CLAUDE.md §2: one copy).
 *
 * No third-party image library; pure `BitmapFactory`. [computeInSampleSize] is `internal` + pure so
 * it can be unit-tested without a device.
 */
object ImageScaler {

    /** 流式两遍解码结果：同时带出采样前的原始宽高，供长截图判定而不必第三遍解码。 */
    data class DecodedSampled(val bitmap: Bitmap, val sourceWidth: Int, val sourceHeight: Int)

    /** Two-pass decode with `inSampleSize` so a huge image never blows up memory. */
    fun decodeSampled(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /**
     * 流式两遍采样解码：不把 20–40MB 原图整包 `readBytes()` 进 JVM 堆，首遍读 bounds、次遍按
     * `inSampleSize` 解码；损坏文件（`outWidth <= 0 || outHeight <= 0`）首遍即短路返回 null。
     */
    fun decodeSampled(openStream: () -> InputStream?, maxEdge: Int): DecodedSampled? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val pass1Ok = runCatching {
            openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) } != null ||
                (bounds.outWidth > 0 && bounds.outHeight > 0)
        }.getOrDefault(false)
        if (!pass1Ok || bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        val bitmap = runCatching {
            openStream()?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return null
        return DecodedSampled(bitmap, bounds.outWidth, bounds.outHeight)
    }

    /**
     * Largest power-of-two sample factor that keeps both edges >= `maxEdge` (so the decoded bitmap
     * is at least `maxEdge` on its longest side, then [scaleToMaxEdge] trims to exact).
     */
    internal fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (max(w, h) / 2 >= maxEdge) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return sample
    }

    /**
     * 按 EXIF 方向摆正（手机竖拍的 JPEG 常把「转 90°」写在 EXIF 里而非像素里——不读它，
     * 存下来的图在别处显示就是躺倒的；发给多模态模型时更是直接影响识图结果）。
     *
     * 覆盖 8 种朝向（含三种镜像）。无 EXIF / 已正 / 解码失败 → 原样返回同一个 Bitmap 实例
     * （调用方据此判断是否需要 recycle 中间产物）。
     */
    fun normalizeByExif(src: Bitmap, bytes: ByteArray): Bitmap =
        normalizeByExif(src) { ByteArrayInputStream(bytes) }

    /** 流式读 EXIF 方向并摆正，避免大文件整包入堆；无变换或读取失败原样返回 [src]。 */
    fun normalizeByExif(src: Bitmap, openStream: () -> InputStream?): Bitmap {
        val orientation = runCatching {
            openStream()?.use { stream ->
                ExifInterface(stream)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: return src
        val matrix = matrixFor(orientation) ?: return src
        return runCatching {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        }.getOrNull() ?: src
    }

    /**
     * 透明通道（PNG / WebP）转 JPEG 前铺纯白底，避免透明区域在无 alpha 通道的 JPEG 里发黑成全黑图。
     * 不含 alpha 时直接原样返回 [src]（调用方按引用相等 `!==` 决定是否 recycle）。
     */
    fun flattenAlphaOnWhite(src: Bitmap): Bitmap {
        if (!src.hasAlpha()) return src
        val flattened = createBitmap(src.width, src.height)
        val canvas = Canvas(flattened)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        flattened.setHasAlpha(false)
        return flattened
    }

    /** null = 无需变换（NORMAL / UNDEFINED / 未知值）。`internal` 便于纯逻辑单测。 */
    internal fun matrixFor(orientation: Int): Matrix? = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { postRotate(270f); postScale(-1f, 1f) }
        else -> null
    }

    /** 该朝向是否需要真的做变换（纯谓词·与 [matrixFor] 同源，便于单测穷举 8 向）。 */
    internal fun needsExifTransform(orientation: Int): Boolean = matrixFor(orientation) != null

    /** Exact downscale so the longest edge == `maxEdge` (only when still larger after sampling). */
    fun scaleToMaxEdge(src: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxEdge) return src
        val ratio = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }
}
