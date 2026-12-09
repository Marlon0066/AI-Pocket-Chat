package com.situ.aichat.ui.contextlog.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * T1-7（状态与日志重构·卷一 §4.4·E13；故事重构卷二销账 D-3 新增 `slog_src_story_archive` 升至 217）：
 * 两份 strings.xml 的 `slog_` 键均为精确 217 个、中英键集 1:1 相等、占位符序号与类型一致、无落单 `%`。
 */
class SlogStringsParityTest {

    private fun resFile(dir: String): File =
        listOf(File("src/main/res/$dir/strings.xml"), File("app/src/main/res/$dir/strings.xml")).first { it.exists() }

    private fun stringsByPrefix(dir: String, prefix: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(resFile(dir))
        val nodes = doc.getElementsByTagName("string")
        val out = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            val name = e.getAttribute("name")
            if (name.startsWith(prefix)) out[name] = e.textContent
        }
        return out
    }

    private val placeholder = Regex("""%(\d+)\$([sd])""")

    private fun placeholders(value: String): List<String> =
        placeholder.findAll(value).map { it.value }.sorted().toList()

    @Test
    fun sameKeysBothLocales_exact220() {
        val en = stringsByPrefix("values", "slog_")
        val zh = stringsByPrefix("values-zh-rCN", "slog_")
        assertEquals("slog_* 键数应为 220（含卷三 search_past_chat / view_image / get_life_context）", 220, zh.size)
        assertEquals("英文 slog_* 键数应为 220", 220, en.size)
        assertEquals(zh.keys, en.keys)
    }

    @Test
    fun placeholdersMatch_noStrayPercent() {
        val en = stringsByPrefix("values", "slog_")
        val zh = stringsByPrefix("values-zh-rCN", "slog_")
        for ((key, zhValue) in zh) {
            val enValue = en.getValue(key)
            assertEquals("$key 占位符不一致", placeholders(zhValue), placeholders(enValue))
            for (v in listOf(zhValue, enValue)) {
                val rest = v.replace("%%", "").replace(placeholder, "")
                assertTrue("$key 有落单的 %：$v", !rest.contains('%'))
            }
        }
    }

    @Test
    fun clogStringsUntouched_still257() {
        val en = stringsByPrefix("values", "clog_")
        val zh = stringsByPrefix("values-zh-rCN", "clog_")
        assertEquals(257, zh.size)
        assertEquals(zh.keys, en.keys)
    }

    @Test
    fun logv2StringsParity_andNoStrayPercent() {
        val en = stringsByPrefix("values", "logv2_")
        val zh = stringsByPrefix("values-zh-rCN", "logv2_")
        assertTrue("logv2_* 键集非空", zh.isNotEmpty())
        assertEquals("logv2_* 中英键集必须 1:1 相等", zh.keys, en.keys)
        for ((key, zhValue) in zh) {
            val enValue = en.getValue(key)
            assertEquals("$key 占位符不一致", placeholders(zhValue), placeholders(enValue))
            for (v in listOf(zhValue, enValue)) {
                val rest = v.replace("%%", "").replace(placeholder, "")
                assertTrue("$key 有落单的 %：$v", !rest.contains('%'))
            }
        }
    }
}
