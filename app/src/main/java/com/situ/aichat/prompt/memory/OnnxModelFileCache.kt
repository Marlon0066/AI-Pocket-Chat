package com.situ.aichat.prompt.memory

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

/** 将 APK 内 ONNX 资产按 64 KB 流式原子解压至应用缓存目录，免 24 MB JVM 堆峰值。 */
internal object OnnxModelFileCache {
    private const val TAG = "OnnxModelFileCache"
    internal const val CACHE_SUBDIR = "onnx_models"
    internal const val COPY_BUFFER_BYTES = 64 * 1024
    private val tmpSeq = AtomicLong(0L)

    internal fun expectedMetaContent(signature: String, byteLength: Long): String = "$signature:$byteLength"

    internal fun resolveOrExtract(context: Context, assetPath: String, signature: String): File? {
        val baseCacheDir = try { context.cacheDir } catch (_: Throwable) { null } ?: return null
        val expectedAssetLength = runCatching { context.assets.openFd(assetPath).use { it.length.takeIf { l -> l > 0L } } }.getOrNull()
        val dir = File(baseCacheDir, CACHE_SUBDIR)
        val target = File(dir, "$signature.onnx")
        val meta = File(dir, "$signature.meta")
        if (isCacheValid(target, meta, signature, expectedAssetLength)) return target

        // 先开资产流再写盘：资产缺失或 OOM 直接向 TextEmbedder 抛出，保留原有失败分流语义。
        return context.assets.open(assetPath).use { input ->
            if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) { Log.w(TAG, "cannot create onnx cache dir"); return@use null }
            val tmp = File(dir, "$signature.onnx.tmp.${tmpSeq.incrementAndGet()}.${System.nanoTime()}")
            try {
                val written = copyStreaming(input, tmp)
                if (written <= 0L || (expectedAssetLength != null && written != expectedAssetLength)) {
                    throw IOException("ONNX asset length mismatch: written=$written expected=$expectedAssetLength")
                }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) throw IOException("ONNX atomic rename failed")
                }
                meta.writeText(expectedMetaContent(signature, written))
                cleanupStaleFiles(dir, target.name, meta.name)
                Log.i(TAG, "extracted onnx model to cache (${written}B)")
                target
            } catch (e: IOException) {
                Log.w(TAG, "onnx file cache fallback to memory: ${e.message}"); null
            } finally { if (tmp.exists()) tmp.delete() }
        }
    }

    internal fun invalidate(context: Context, signature: String) {
        val baseCacheDir = try { context.cacheDir } catch (_: Throwable) { null } ?: return
        val dir = File(baseCacheDir, CACHE_SUBDIR)
        runCatching { File(dir, "$signature.onnx").delete(); File(dir, "$signature.meta").delete() }
    }

    private fun isCacheValid(target: File, meta: File, signature: String, expectedLength: Long?): Boolean {
        if (!target.isFile || !meta.isFile) return false
        val actualLength = target.length()
        if (actualLength <= 0L || (expectedLength != null && actualLength != expectedLength)) return false
        val savedMeta = runCatching { meta.readText().trim() }.getOrNull() ?: return false
        return savedMeta == expectedMetaContent(signature, actualLength)
    }

    private fun copyStreaming(input: InputStream, dest: File): Long {
        val buf = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L
        FileOutputStream(dest).use { output ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                if (read > 0) { output.write(buf, 0, read); total += read }
            }
            output.flush()
        }
        return total
    }

    private fun cleanupStaleFiles(dir: File, keepModelName: String, keepMetaName: String) {
        dir.listFiles()?.forEach { f ->
            val n = f.name
            if (n != keepModelName && n != keepMetaName && (n.endsWith(".onnx") || n.endsWith(".meta") || n.contains(".tmp"))) f.delete()
        }
    }
}
