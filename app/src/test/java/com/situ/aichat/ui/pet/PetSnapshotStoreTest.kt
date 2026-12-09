package com.situ.aichat.ui.pet

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
 * T2-1：验证 PetSnapshotStore 原子落盘、LruCache 命中、旧哈希清理保留别宠、路径穿越清洗、
 * 异常报文拦截（空串/超2MB/非法Base64/非PNG/过小或过大尺寸）、revision 递增与 onTrimMemory 重读。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PetSnapshotStoreTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun pngBase64(width: Int, height: Int, color: Int = Color.CYAN, withPrefix: Boolean = true): String {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return if (withPrefix) "data:image/png;base64,$b64" else b64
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
    fun `valid png saves atomically, caches in LruCache, increments revision, and survives trim reload`() = runBlocking {
        val portrait = pngBase64(256, 256, Color.RED, withPrefix = true)
        val full = pngBase64(512, 512, Color.BLUE, withPrefix = false)
        val revBefore = PetSnapshotStore.revision.value

        val ok = PetSnapshotStore.saveSnapshots(context, "pet-a", "aabbcc112233", portrait, full)
        assertTrue(ok)
        assertEquals(revBefore + 1, PetSnapshotStore.revision.value)
        assertTrue(PetSnapshotStore.hasSnapshot(context, "pet-a", "aabbcc112233"))

        val first = PetSnapshotStore.loadPortrait(context, "pet-a", "aabbcc112233")
        val second = PetSnapshotStore.loadPortrait(context, "pet-a", "aabbcc112233")
        assertNotNull(first)
        assertEquals(256, first!!.width)
        assertSame(first, second)

        // UI_HIDDEN(20) 保持温热不清空；MODERATE(60) 才全清重读（卷一 §3.1）。
        PetSnapshotStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertSame(first, PetSnapshotStore.peekPortrait("pet-a", "aabbcc112233"))
        @Suppress("DEPRECATION")
        PetSnapshotStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        assertNull(PetSnapshotStore.peekPortrait("pet-a", "aabbcc112233"))
        val reloaded = PetSnapshotStore.loadPortrait(context, "pet-a", "aabbcc112233")
        assertNotNull(reloaded)
        assertEquals(256, reloaded!!.width)
        assertNotSame(first, reloaded)
    }

    @Test
    fun `changing appearance cleans stale hashes for same pet while keeping other pets and tmp files`() = runBlocking {
        val p1 = pngBase64(128, 128, Color.GREEN)
        val f1 = pngBase64(256, 256, Color.YELLOW)
        assertTrue(PetSnapshotStore.saveSnapshots(context, "pet-1", "111111111111", p1, f1))
        assertTrue(PetSnapshotStore.saveSnapshots(context, "pet-2", "222222222222", p1, f1))

        val inFlightTmp = File(PetSnapshotStore.snapshotDir(context), "pet-1_portrait_old.png.123.tmp")
        inFlightTmp.writeText("inflight")

        assertTrue(PetSnapshotStore.saveSnapshots(context, "pet-1", "333333333333", p1, f1))

        assertFalse(PetSnapshotStore.hasSnapshot(context, "pet-1", "111111111111"))
        assertTrue(PetSnapshotStore.hasSnapshot(context, "pet-1", "333333333333"))
        assertTrue(PetSnapshotStore.hasSnapshot(context, "pet-2", "222222222222"))
        assertTrue("in-flight .tmp file must not be deleted", inFlightTmp.exists())
    }

    @Test
    fun `path traversal in petUuid is sanitized inside snapshot directory`() = runBlocking {
        assertEquals("x", PetSnapshotStore.safeUuid("../x"))
        assertEquals("pet", PetSnapshotStore.safeUuid("../..//"))

        val target = PetSnapshotStore.fileFor(context, "../x", PetSnapshotStore.SnapshotKind.PORTRAIT, "abcdef012345")
        assertEquals(PetSnapshotStore.snapshotDir(context).canonicalFile, target.canonicalFile.parentFile)
        assertEquals("x_portrait_abcdef012345.png", target.name)

        // Unsafe hash is rejected
        val ok = PetSnapshotStore.saveSnapshots(context, "pet-1", "../escape", pngBase64(128, 128), pngBase64(128, 128))
        assertFalse(ok)
    }

    @Test
    fun `invalid payloads are rejected without writing disk or bumping revision`() = runBlocking {
        val good = pngBase64(128, 128)
        val rev0 = PetSnapshotStore.revision.value

        // Blank inputs
        assertFalse(PetSnapshotStore.saveSnapshots(context, "", "aabbccddeeff", good, good))
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "", good, good))
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "aabbccddeeff", "", good))
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "aabbccddeeff", good, ""))

        // Over 2MB string limit
        val huge = "A".repeat(PetSnapshotStore.MAX_BASE64_CHARS + 1)
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "aabbccddeeff", huge, good))

        // Invalid Base64
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "aabbccddeeff", "@@@not-base64@@@", good))

        // Valid Base64 but not PNG bytes (e.g. plain text / JPEG)
        val nonPng = Base64.encodeToString("NOT_A_PNG_FILE_CONTENT".toByteArray(), Base64.NO_WRAP)
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "aabbccddeeff", nonPng, good))

        // Dimensions < 64 and > 1024
        val tooSmall = pngBase64(32, 32)
        val tooLarge = pngBase64(1080, 1080)
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "aabbccddeeff", tooSmall, good))
        assertFalse(PetSnapshotStore.saveSnapshots(context, "pet-1", "aabbccddeeff", good, tooLarge))

        assertEquals(rev0, PetSnapshotStore.revision.value)
        assertFalse(PetSnapshotStore.hasSnapshot(context, "pet-1", "aabbccddeeff"))
    }

    @Test
    fun `deleteForPet removes disk files including tmp and memory cache for target pet only`() = runBlocking {
        val p1 = pngBase64(128, 128, Color.MAGENTA)
        val f1 = pngBase64(256, 256, Color.CYAN)
        assertTrue(PetSnapshotStore.saveSnapshots(context, "pet-del", "112233445566", p1, f1))
        assertTrue(PetSnapshotStore.saveSnapshots(context, "pet-keep", "665544332211", p1, f1))
        val orphanTmp = File(PetSnapshotStore.snapshotDir(context), "pet-del_portrait_old.png.999.tmp").apply {
            writeText("orphan")
        }
        assertNotNull(PetSnapshotStore.loadPortrait(context, "pet-del", "112233445566"))
        assertNotNull(PetSnapshotStore.loadPortrait(context, "pet-keep", "665544332211"))

        val revBefore = PetSnapshotStore.revision.value
        PetSnapshotStore.deleteForPet(context, "pet-del")

        assertFalse(PetSnapshotStore.hasSnapshot(context, "pet-del", "112233445566"))
        assertFalse("orphan tmp file for deleted pet must be removed", orphanTmp.exists())
        assertNull(PetSnapshotStore.peekPortrait("pet-del", "112233445566"))
        assertEquals(revBefore + 1, PetSnapshotStore.revision.value)

        // 别宠文件与内存缓存丝毫不受影响
        assertTrue(PetSnapshotStore.hasSnapshot(context, "pet-keep", "665544332211"))
        assertNotNull(PetSnapshotStore.peekPortrait("pet-keep", "665544332211"))
    }
}
