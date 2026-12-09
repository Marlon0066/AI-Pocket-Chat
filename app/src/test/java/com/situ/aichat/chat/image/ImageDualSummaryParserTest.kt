package com.situ.aichat.chat.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-2：双层识图解析器（【简述】/【细节】）、永久短编号 `#img_<6位>` 与 `ImageDetailCache` LRU 行为测试。
 */
class ImageDualSummaryParserTest {

    @Test
    fun `标准两段格式精准拆出简述与细节`() {
        val raw = """
            【简述】一只橘猫正趴在阳光洒满的木质窗台上打盹。
            【细节】画面中心是一只毛色橘白相间的短毛猫，蜷缩在浅棕色实木窗台上眯着眼睛睡觉，左侧放着一只白色陶瓷马克杯，窗外透进午后暖黄色斜阳。
        """.trimIndent()

        val parsed = ImageDualSummaryParser.parse(raw)
        assertEquals("一只橘猫正趴在阳光洒满的木质窗台上打盹。", parsed.brief)
        assertTrue(parsed.detail.startsWith("画面中心是一只毛色橘白相间的短毛猫"))
        assertTrue(parsed.brief.length >= 8)
    }

    @Test
    fun `含思考标签时先剥离再解析`() {
        val raw = "<think>让我仔细看看这张菜单照片</think>\n【简述】一张手写咖啡馆菜单的特写照片。\n【细节】黑底粉笔手写菜单，写着美式28元、拿铁32元、桂花燕麦拿铁36元。"
        val parsed = ImageDualSummaryParser.parse(raw)
        assertFalse(parsed.brief.contains("think"))
        assertEquals("一张手写咖啡馆菜单的特写照片。", parsed.brief)
        assertTrue(parsed.detail.contains("拿铁32元"))
    }

    @Test
    fun `模型未按两段格式输出时宽容降级`() {
        val raw = "深夜书桌上亮着一盏暖色台灯，摊开一本写满笔记的横线本，旁边放着一只黑色钢笔和半杯冰美式。"
        val parsed = ImageDualSummaryParser.parse(raw)
        assertTrue(parsed.brief.length >= 8)
        assertEquals(raw, parsed.detail)
    }

    @Test
    fun `简述过短不足8字时从细节补足过向量门槛`() {
        val raw = "【简述】一只猫\n【细节】一只戴着红色蝴蝶结项圈的白色布偶猫坐在浅灰色沙发上直视镜头。"
        val parsed = ImageDualSummaryParser.parse(raw)
        assertTrue("简述应被补足至至少 8 字以通过向量门槛", parsed.brief.length >= 8)
        assertTrue(parsed.brief.contains("布偶猫"))
    }

    @Test
    fun `空白或纯思考输出返回双空`() {
        val parsed = ImageDualSummaryParser.parse("<think>只有思考没有正文</think>")
        assertEquals("", parsed.brief)
        assertEquals("", parsed.detail)
    }

    @Test
    fun `永久短编号恒为小写6位十六进制且支持带或不带前缀匹配`() {
        val uuid = "A3F8-B219-4C5D-8E01-998877665544"
        assertEquals("#img_a3f8b2", ImageShortId.of(uuid))
        assertTrue(ImageShortId.matches(uuid, "#img_a3f8b2"))
        assertTrue(ImageShortId.matches(uuid, "a3f8b2"))
        assertTrue(ImageShortId.matches(uuid, "IMG_A3F8B2"))
        assertFalse(ImageShortId.matches(uuid, "#img_ffffff"))
    }

    @Test
    fun `退场与失败图格式化不含系统记录或XML标签`() {
        val degraded = ImageDualSummaryParser.formatDegradedImageText(
            content = "[图片]",
            mediaMemorySummary = "黄昏的海面",
            messageUuid = "a3f8b299-0000",
            failed = false,
        )
        assertEquals("发送了一张图片 [#img_a3f8b2]：黄昏的海面", degraded)
        assertFalse(degraded.contains("[系统记录"))
        assertFalse(degraded.contains("<"))

        val failed = ImageDualSummaryParser.formatDegradedImageText(
            content = "[图片]",
            mediaMemorySummary = "",
            messageUuid = "a3f8b299-0000",
            failed = true,
        )
        assertEquals("发送了一张图片（图片加载失败，暂时看不到画面）", failed)
    }

    @Test
    fun `ImageDetailCache 严格保持30张LRU容量与淘汰`() {
        val cache = ImageDetailCache()
        assertEquals(30, ImageDetailCache.IMAGE_DETAIL_CACHE_MAX)
        for (i in 1..30) {
            cache.putSuccess("u$i", "细节描述_$i", width = 1000, height = 800)
        }
        // 访问 u1 使其变为最近使用
        assertEquals("细节描述_1", cache.get("u1")?.detail)
        // 再塞入第 31 张应淘汰最久未用的 u2，而不是 u1
        cache.putSuccess("u31", "细节描述_31")
        assertNull(cache.get("u2"))
        assertEquals("细节描述_1", cache.get("u1")?.detail)
        assertEquals("细节描述_31", cache.get("u31")?.detail)

        cache.putFailed("u_fail")
        assertTrue(cache.get("u_fail")?.failed == true)
        cache.evict("u_fail")
        assertNull(cache.get("u_fail"))
    }
}
