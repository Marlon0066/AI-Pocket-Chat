package com.situ.aichat.sticker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the 32-entry built-in catalog: all 32 entries use static transparent `.webp` (`isAnimated = false`).
 */
class BuiltInStickerCatalogTest {

    @Test fun `catalog has 32 entries`() {
        assertEquals(32, BuiltInStickerCatalog.all.size)
        assertEquals(32, BuiltInStickerCatalog.byId.size)
    }

    @Test fun `all 32 builtin stickers are static webp`() {
        assertTrue(
            "全部内置贴纸应为静态图",
            BuiltInStickerCatalog.all.none { it.isAnimated },
        )
        assertTrue(
            "全部内置贴纸扩展名应为 webp",
            BuiltInStickerCatalog.all.all { it.fileExtension == "webp" },
        )
        val shei = BuiltInStickerCatalog.byId["谁怕谁_1"]!!
        assertFalse(shei.isAnimated)
        assertEquals("webp", shei.fileExtension)
    }

    @Test fun `sample entry fields`() {
        val s = BuiltInStickerCatalog.byId["开心_1"]!!
        assertEquals("开心", s.name)
        assertEquals("超级开心、兴奋、调皮捣蛋、嘻嘻", s.semanticDescription)
        assertFalse(s.isAnimated)
        assertTrue(s.isBuiltIn)
        assertEquals("webp", s.fileExtension)
    }

    @Test fun `enabled equals full set when nothing disabled`() {
        assertEquals(32, BuiltInStickerCatalog.enabled(emptySet()).size)
    }

    @Test fun `enabled filters out hidden ids`() {
        val enabled = BuiltInStickerCatalog.enabled(setOf("开心_1"))
        assertEquals(31, enabled.size)
        assertFalse(enabled.any { it.id == "开心_1" })
    }

    @Test fun `enabled empty when all disabled`() {
        val allIds = BuiltInStickerCatalog.all.map { it.id }.toSet()
        assertTrue(BuiltInStickerCatalog.enabled(allIds).isEmpty())
    }

    @Test fun `every entry maps to a unique ascii asset path with matching ext`() {
        val paths = BuiltInStickerCatalog.all.map { s ->
            val p = BuiltInStickerCatalog.assetPath(s.id)
            assertTrue("缺 assetPath: ${s.id}", p != null)
            assertTrue("非 ASCII 资源名: $p", p!!.all { it.code < 128 })
            assertTrue("扩展名不符: $p", p.endsWith(".${s.fileExtension}"))
            assertTrue("前缀不符: $p", p.startsWith("stickers/"))
            p
        }
        assertEquals("资源路径应 32 个且互不重复", 32, paths.toSet().size)
    }

    @Test fun `assetPath null for unknown id`() {
        assertEquals(null, BuiltInStickerCatalog.assetPath("不存在_99"))
    }
}
