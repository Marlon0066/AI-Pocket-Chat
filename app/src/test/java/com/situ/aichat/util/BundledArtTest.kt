package com.situ.aichat.util

import com.situ.aichat.data.worldbook.WorldBookTemplates
import com.situ.aichat.sticker.BuiltInStickerCatalog
import com.situ.aichat.world.WorldIds
import com.situ.aichat.world.atlas.WorldWonders
import com.situ.aichat.world.cast.WorldNativeRoster
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * T1-1（卷一图纸 §7 / E1）：[BundledArt] 静态路径目录、与原住民/奇观/世界书 1:1 映射、
 * 纯 ASCII 与唯一性、以及未知/越界/用户自建居民安全返 null 契约。
 */
class BundledArtTest {

    private val asciiPathRegex = Regex("^[a-z0-9_./]+$")

    @Test
    fun officialNativeSlugsMatchRosterExactly() {
        val rosterSlugs = WorldNativeRoster.OFFICIAL.map { it.slug }.toSet()
        assertEquals(20, BundledArt.OFFICIAL_NATIVE_SLUGS.size)
        assertEquals(rosterSlugs, BundledArt.OFFICIAL_NATIVE_SLUGS)

        for (slug in rosterSlugs) {
            val path = BundledArt.nativePortraitAssetPath(slug)
            assertEquals("world_natives/$slug.webp", path)
            assertEquals(
                "asset://world_natives/$slug.webp",
                BundledArt.nativePortraitUri(slug),
            )
            assertEquals(
                "asset://world_natives/$slug.webp",
                BundledArt.nativePortraitUriByNativeId(WorldIds.nativeId(slug)),
            )
        }
    }

    @Test
    fun wonderIdsMatchWorldWondersAllExactly() {
        val wonderIds = WorldWonders.ALL.map { it.id }.toSet()
        assertEquals(12, BundledArt.WONDER_IDS.size)
        assertEquals(wonderIds, BundledArt.WONDER_IDS)

        for (id in wonderIds) {
            assertEquals("art/wonders/$id.webp", BundledArt.wonderPostcardAssetPath(id))
        }
    }

    @Test
    fun worldBookTemplatesAllHaveCoverPaths() {
        val templateIds = WorldBookTemplates.all.map { it.id }
        assertEquals(3, templateIds.size)
        for (id in templateIds) {
            val path = BundledArt.worldBookCoverAssetPath(id)
            assertNotNull("模板 $id 应有封面路径", path)
            assertTrue(path!!.startsWith("${BundledArt.WORLDBOOKS_DIR}/"))
            assertTrue(path.endsWith(".webp"))
        }
    }

    @Test
    fun allCatalogPathsAreAsciiAndUnique() {
        val allPaths = buildList {
            BundledArt.OFFICIAL_NATIVE_SLUGS.forEach { add(BundledArt.nativePortraitAssetPath(it)!!) }
            BundledArt.WONDER_IDS.forEach { add(BundledArt.wonderPostcardAssetPath(it)!!) }
            WorldBookTemplates.all.forEach { add(BundledArt.worldBookCoverAssetPath(it.id)!!) }
            (0..4).forEach { add(BundledArt.onboardingAssetPath(it)!!) }
            EmptyArtKey.entries.forEach { add(BundledArt.emptyStateAssetPath(it)) }
            StampArt.entries.forEach { add(BundledArt.stampAssetPath(it)) }
        }
        assertEquals("20 + 12 + 3 + 5 + 8 + 4 = 52 张非贴纸资产", 52, allPaths.size)
        assertEquals("全部路径须互不重复", allPaths.size, allPaths.toSet().size)
        for (path in allPaths) {
            assertTrue("路径须为纯 ASCII 小写：$path", asciiPathRegex.matches(path))
            assertTrue("路径须以 .webp 结尾：$path", path.endsWith(".webp"))
        }
    }

    @Test
    fun unknownOrUserResidentOrOutOfRangeReturnsNull() {
        assertNull(BundledArt.nativePortraitAssetPath("resident_abc"))
        assertNull(BundledArt.nativePortraitUri("resident_abc"))
        assertNull(BundledArt.nativePortraitUriByNativeId("native:resident_abc"))
        assertNull(BundledArt.nativePortraitAssetPath("unknown_slug"))
        assertNull(BundledArt.nativePortraitUri(""))

        assertNull(BundledArt.wonderPostcardAssetPath("wonder_unknown"))
        assertNull(BundledArt.wonderPostcardAssetPath(""))

        assertNull(BundledArt.worldBookCoverAssetPath("custom_book"))
        assertNull(BundledArt.worldBookCoverAssetPath(""))

        assertNull(BundledArt.onboardingAssetPath(-1))
        assertNull(BundledArt.onboardingAssetPath(5))
    }

    @Test
    fun vol1BundledAssetsExistOnDisk() {
        val assetsRoot = File("src/main/assets")
        assertTrue("测试工作目录应位于 :app 下，存在 src/main/assets", assetsRoot.isDirectory)

        val expectedVol1Paths = buildList {
            BundledArt.OFFICIAL_NATIVE_SLUGS.forEach { add(BundledArt.nativePortraitAssetPath(it)!!) }
            BuiltInStickerCatalog.all.forEach { add(BuiltInStickerCatalog.assetPath(it.id)!!) }
            BundledArt.WONDER_IDS.forEach { add(BundledArt.wonderPostcardAssetPath(it)!!) }
            add(BundledArt.stampAssetPath(StampArt.POSTAGE_SKY))
        }
        assertEquals("卷一应恰有 20 + 32 + 12 + 1 = 65 张资产", 65, expectedVol1Paths.size)
        for (rel in expectedVol1Paths) {
            val file = File(assetsRoot, rel)
            assertTrue("缺少卷一打包资产：$rel", file.isFile && file.length() > 0L)
        }
    }
}
