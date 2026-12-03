package com.situ.aichat.story

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1（故事重构卷二 §7）：极简纯纸本解析单源 [StoryPlainProseParser] 独立规格测试。
 */
class StoryPlainProseParserTest {

    @Test
    fun blankInputReturnsEmpty() {
        assertEquals(emptyList<StoryProseBlock>(), StoryPlainProseParser.parse(""))
        assertEquals(emptyList<StoryProseBlock>(), StoryPlainProseParser.parse("   \n\r\n\t  "))
    }

    @Test
    fun multiParagraphSplitsByNonEmptyLinesAndMarksOnlyFirstParagraph() {
        val raw = "第一段开篇。\r\n\r\n第二段承接。\n第三段收尾。"
        val blocks = StoryPlainProseParser.parse(raw)

        assertEquals(3, blocks.size)
        assertEquals(0, blocks[0].id)
        assertEquals(StoryProseBlock.Kind.Paragraph("第一段开篇。"), blocks[0].kind)
        assertTrue(blocks[0].isFirstParagraph)

        assertEquals(1, blocks[1].id)
        assertEquals(StoryProseBlock.Kind.Paragraph("第二段承接。"), blocks[1].kind)
        assertFalse(blocks[1].isFirstParagraph)

        assertEquals(2, blocks[2].id)
        assertEquals(StoryProseBlock.Kind.Paragraph("第三段收尾。"), blocks[2].kind)
        assertFalse(blocks[2].isFirstParagraph)
    }

    @Test
    fun legacyTagsAndTrailingMetadataAreSilentlyStripped() {
        val raw = buildString {
            appendLine("[mood:tense]")
            appendLine("[text:angry]她猛地拍了下桌子。[/text]")
            appendLine("[text:thought]心里却早已有数。[/text]")
            appendLine("［text:whisper］窗外雨声渐密。［/text］")
            appendLine("[chapter_end]")
            appendLine("---METADATA---")
            appendLine("title: 旧标题")
            appendLine("mood: tense")
            appendLine("summary: 残渣摘要")
        }

        val blocks = StoryPlainProseParser.parse(raw)

        assertEquals(3, blocks.size)
        assertEquals(StoryProseBlock.Kind.Paragraph("她猛地拍了下桌子。"), blocks[0].kind)
        assertTrue(blocks[0].isFirstParagraph)
        assertEquals(StoryProseBlock.Kind.Paragraph("心里却早已有数。"), blocks[1].kind)
        assertEquals(StoryProseBlock.Kind.Paragraph("窗外雨声渐密。"), blocks[2].kind)
        blocks.forEach { block ->
            val text = (block.kind as StoryProseBlock.Kind.Paragraph).text
            assertFalse("不应残留旧标签: $text", text.contains("[") || text.contains("［"))
            assertFalse("不应残留元数据: $text", text.contains("METADATA") || text.contains("残渣摘要"))
        }
    }

    @Test
    fun dividerLinesCollapseAndIgnoreLeadingOrTrailingOrConsecutiveDividers() {
        val raw = listOf(
            "***",
            "[scene:雨夜]",
            "开篇第一段。",
            "---",
            "───",
            "•••",
            "✦ ✦ ✦",
            "中段正文。",
            "[scene:次日清晨]",
            "尾段正文。",
            "— — —",
            "———",
            "[chapter_end]",
        ).joinToString("\n")

        val blocks = StoryPlainProseParser.parse(raw)

        assertEquals(
            listOf(
                StoryProseBlock(0, StoryProseBlock.Kind.Paragraph("开篇第一段。"), isFirstParagraph = true),
                StoryProseBlock(1, StoryProseBlock.Kind.Divider, isFirstParagraph = false),
                StoryProseBlock(2, StoryProseBlock.Kind.Paragraph("中段正文。"), isFirstParagraph = false),
                StoryProseBlock(3, StoryProseBlock.Kind.Divider, isFirstParagraph = false),
                StoryProseBlock(4, StoryProseBlock.Kind.Paragraph("尾段正文。"), isFirstParagraph = false),
                StoryProseBlock(5, StoryProseBlock.Kind.Paragraph("— — —"), isFirstParagraph = false),
            ),
            blocks,
        )
    }

    @Test
    fun long8000CharChapterPreservesAllParagraphsWithoutTruncation() {
        val paraCount = 80
        val paraText = "夜风穿过回廊，书页在台灯下轻轻翻动，远处的钟声回荡在寂静的街巷里。".repeat(4)
        assertTrue("8000字测试样本需达到至少 8000 字", paraCount * paraText.length >= 8000)
        val raw = (1..paraCount).joinToString("\n\n") { idx -> "第${idx}段：$paraText" }

        val blocks = StoryPlainProseParser.parse(raw)

        assertEquals(paraCount, blocks.size)
        assertTrue(blocks.first().isFirstParagraph)
        assertTrue(blocks.drop(1).none { it.isFirstParagraph })
        assertEquals(0, blocks.first().id)
        assertEquals(paraCount - 1, blocks.last().id)
        val totalChars = blocks.sumOf { (it.kind as StoryProseBlock.Kind.Paragraph).text.length }
        assertTrue(totalChars >= 8000)
    }
}
