package com.situ.aichat.prompt.memory

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.content.res.AssetManager
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-1：[OnnxModelFileCache] 64 KB 流式原子解压、二次命中零读资产、损坏自愈、旧文件清理与无缓存目录安全回退测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnnxModelFileCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun firstExtract_streamsToCache_andSecondCallReusesWithoutOpeningAsset() {
        val cacheRoot = tempFolder.newFolder("cache1")
        // 大于 64 KB 缓冲区，验证多块流式拷贝无丢失
        val payload = ByteArray(150_000) { idx -> (idx * 31 and 0xFF).toByte() }
        val openCount = AtomicInteger(0)
        val context = mockAssetContext(cacheRoot, payload, openCount, fdLength = payload.size.toLong())

        val first = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")
        assertNotNull(first)
        assertEquals(1, openCount.get())
        assertEquals(File(cacheRoot, "${OnnxModelFileCache.CACHE_SUBDIR}/sig-v1.onnx"), first)
        assertArrayEquals(payload, first!!.readBytes())
        val meta = File(cacheRoot, "${OnnxModelFileCache.CACHE_SUBDIR}/sig-v1.meta")
        assertEquals("sig-v1:${payload.size}", meta.readText())

        // 二次调用：命中快路径，0 次打开资产流
        val second = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")
        assertEquals(first, second)
        assertEquals("缓存有效时绝不应再次打开资产流", 1, openCount.get())
    }

    @Test
    fun corruptedOrTruncatedCache_reExtractsCleanly() {
        val cacheRoot = tempFolder.newFolder("cache2")
        val payload = ByteArray(80_000) { idx -> (idx and 0x7F).toByte() }
        val openCount = AtomicInteger(0)
        val context = mockAssetContext(cacheRoot, payload, openCount, fdLength = payload.size.toLong())

        val file = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")!!
        assertEquals(1, openCount.get())

        // 截断 .onnx 文件
        file.writeBytes(payload.copyOf(1024))
        val repaired1 = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")!!
        assertEquals(2, openCount.get())
        assertArrayEquals(payload, repaired1.readBytes())

        // 篡改 .meta 文件
        File(file.parentFile, "sig-v1.meta").writeText("wrong-meta")
        val repaired2 = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")!!
        assertEquals(3, openCount.get())
        assertArrayEquals(payload, repaired2.readBytes())
    }

    @Test
    fun signatureUpgrade_cleansStaleModelMetaAndTmpFiles() {
        val cacheRoot = tempFolder.newFolder("cache3")
        val dir = File(cacheRoot, OnnxModelFileCache.CACHE_SUBDIR).apply { mkdirs() }
        val oldModel = File(dir, "sig-old.onnx").apply { writeText("old-model") }
        val oldMeta = File(dir, "sig-old.meta").apply { writeText("sig-old:9") }
        val leftoverTmp = File(dir, "sig-v2.onnx.tmp.1.999").apply { writeText("partial") }

        val payload = "new-onnx-model-bytes".toByteArray()
        val openCount = AtomicInteger(0)
        val context = mockAssetContext(cacheRoot, payload, openCount, fdLength = payload.size.toLong())

        val extracted = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v2")
        assertNotNull(extracted)
        assertArrayEquals(payload, extracted!!.readBytes())
        assertFalse("旧签名模型文件应被清理", oldModel.exists())
        assertFalse("旧签名 meta 应被清理", oldMeta.exists())
        assertFalse("残余 .tmp 文件应被清理", leftoverTmp.exists())
    }

    @Test
    fun unavailableCacheDirOrUnwritableTargetDir_fallsBackToNullWithoutLeavingTmp() {
        // 1. context.cacheDir 抛异常（模拟 TextEmbedderLoadPolicyTest 非 relaxed mock）
        val throwingCtx = mockk<Context>()
        every { throwingCtx.cacheDir } throws RuntimeException("not mocked")
        assertNull(OnnxModelFileCache.resolveOrExtract(throwingCtx, "models/test.onnx", "sig-v1"))

        // 2. cacheDir/onnx_models 被普通文件占据，mkdirs 失败 → 返回 null 且无残留 .tmp
        val cacheRoot = tempFolder.newFolder("cache4")
        File(cacheRoot, OnnxModelFileCache.CACHE_SUBDIR).writeText("blocker-file")
        val payload = "onnx-bytes".toByteArray()
        val openCount = AtomicInteger(0)
        val blockedCtx = mockAssetContext(cacheRoot, payload, openCount, fdLength = payload.size.toLong())
        assertNull(OnnxModelFileCache.resolveOrExtract(blockedCtx, "models/test.onnx", "sig-v1"))
        assertTrue(cacheRoot.listFiles().orEmpty().none { it.name.contains(".tmp") })
    }

    @Test
    fun assetOpenFailure_propagatesDirectlyWithoutSwallowing() {
        val cacheRoot = tempFolder.newFolder("cache5")
        val assets = mockk<AssetManager>()
        every { assets.openFd(any()) } throws IOException("compressed")
        every { assets.open(any()) } throws OutOfMemoryError("transient oom")
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheRoot
        every { context.assets } returns assets

        var caught: Throwable? = null
        try {
            OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")
        } catch (t: Throwable) {
            caught = t
        }
        assertTrue("assets.open 的 OOM 必须直接重抛", caught is OutOfMemoryError)
    }

    @Test
    fun invalidate_removesCachedModelAndMetaForCleanReExtract() {
        val cacheRoot = tempFolder.newFolder("cache6")
        val payload = ByteArray(70_000) { idx -> (idx * 17 and 0xFF).toByte() }
        val openCount = AtomicInteger(0)
        val context = mockAssetContext(cacheRoot, payload, openCount, fdLength = payload.size.toLong())

        val first = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")!!
        val meta = File(first.parentFile, "sig-v1.meta")
        assertTrue(first.isFile && meta.isFile)
        assertEquals(1, openCount.get())

        OnnxModelFileCache.invalidate(context, "sig-v1")
        assertFalse("invalidate 后模型缓存文件应删除", first.exists())
        assertFalse("invalidate 后 meta 校验文件应删除", meta.exists())

        val second = OnnxModelFileCache.resolveOrExtract(context, "models/test.onnx", "sig-v1")!!
        assertEquals("失效后应干净重提", 2, openCount.get())
        assertArrayEquals(payload, second.readBytes())
    }

    private fun mockAssetContext(
        cacheDir: File,
        payload: ByteArray,
        openCount: AtomicInteger,
        fdLength: Long?,
    ): Context {
        val assets = mockk<AssetManager>()
        if (fdLength != null) {
            every { assets.openFd(any()) } answers {
                mockk<AssetFileDescriptor>(relaxed = true).also {
                    every { it.length } returns fdLength
                }
            }
        } else {
            every { assets.openFd(any()) } throws IOException("no fd")
        }
        every { assets.open(any()) } answers {
            openCount.incrementAndGet()
            ByteArrayInputStream(payload)
        }
        return mockk<Context>().also {
            every { it.cacheDir } returns cacheDir
            every { it.assets } returns assets
        }
    }
}
