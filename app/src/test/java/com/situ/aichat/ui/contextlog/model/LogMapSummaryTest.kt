package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.diagnostics.CacheBreakKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogMapSummaryTest {

    private fun block(
        zone: LogMapZone = LogMapZone.PREFIX,
        names: List<String> = emptyList(),
        label: LogMapLabel? = null,
        tokens: Int = 100,
        variable: Boolean = false,
        savedBlock: Boolean = false,
    ) = LogMapBlock(zone, names, 0, label, tokens, variable, savedBlock, heightDp = 24)

    private fun history(
        messages: Int = 1,
        tokens: Int = 407,
        markers: List<LogMarkerLine> = emptyList(),
        moreMarkers: Int = 0,
    ) = LogMapHistory(messages, tokens, heightDp = 40, ticks = emptyList(), markers = markers, moreMarkers = moreMarkers)

    @Test
    fun simpleTwoBlockBackgroundCall_entersSimpleModeAndHidesNoPreviousNote() {
        val map = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                block(label = LogMapLabel.SYSTEM_PROMPT, tokens = 489),
                LogMapZoneLabel(LogMapZone.HISTORY),
                history(messages = 1, tokens = 407),
            ),
            note = CacheBreakKind.NO_PREVIOUS,
            segmentsPurged = false,
            totalTokens = 900,
        )
        val pres = buildMapPresentation(map, buildMiniMap(map), isTurn = false)
        assertEquals(896, pres.partsTotal)
        assertEquals(896, pres.displayTotalTokens)
        assertEquals(2, pres.entryCount)
        assertTrue(pres.isSimpleMode)
        assertEquals(LogMapCacheStatus.NONE, pres.cacheStatus)
        assertEquals(emptyList<LogMiniStyle>(), pres.legendStyles)
        assertFalse(pres.showNote)
    }

    @Test
    fun singleSystemBlock_entersSimpleModeAndHidesLegend() {
        val map = LogContextMap(
            items = listOf(LogMapZoneLabel(LogMapZone.PREFIX), block(label = LogMapLabel.SYSTEM_PROMPT, tokens = 300)),
            note = null,
            segmentsPurged = false,
            totalTokens = 300,
        )
        val pres = buildMapPresentation(map, buildMiniMap(map), isTurn = false)
        assertTrue(pres.isSimpleMode)
        assertEquals(1, pres.entryCount)
        assertEquals(emptyList<LogMiniStyle>(), pres.legendStyles)
        assertEquals("100%", formatMapPercent(300, pres.partsTotal))
    }

    @Test
    fun namedPrefixOrLeadingNotes_exitSimpleModeAndKeepOrderedLegend() {
        val namedMap = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                block(names = listOf("人设"), tokens = 200),
                LogMapZoneLabel(LogMapZone.HISTORY),
                history(messages = 2, tokens = 300),
            ),
            note = null,
            segmentsPurged = false,
            totalTokens = 500,
        )
        val namedPres = buildMapPresentation(namedMap, buildMiniMap(namedMap), isTurn = true)
        assertFalse(namedPres.isSimpleMode)
        assertEquals(listOf(LogMiniStyle.PREFIX, LogMiniStyle.HISTORY), namedPres.legendStyles)

        val leadingMap = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                block(label = LogMapLabel.LEADING_NOTES, tokens = 120),
                LogMapZoneLabel(LogMapZone.HISTORY),
                history(messages = 2, tokens = 300),
            ),
            note = null,
            segmentsPurged = false,
            totalTokens = 420,
        )
        assertFalse(buildMapPresentation(leadingMap, buildMiniMap(leadingMap), isTurn = false).isSimpleMode)
    }

    @Test
    fun normalTailAndSavedBlockCuts_classifyAsNormalTailAndDeduplicateLegendInOrder() {
        val map = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                block(names = listOf("人设"), tokens = 500),
                block(names = listOf("时间"), tokens = 100, variable = true),
                block(names = listOf("关系"), tokens = 200),
                LogMapZoneLabel(LogMapZone.HISTORY),
                history(messages = 8, tokens = 1000),
                LogMapCut(CacheBreakKind.TAIL, null, 1_000L, 120),
                LogMapZoneLabel(LogMapZone.TAIL),
                block(zone = LogMapZone.TAIL, names = listOf("末尾指令"), tokens = 120),
            ),
            note = null,
            segmentsPurged = false,
            totalTokens = 1920,
        )
        val pres = buildMapPresentation(map, buildMiniMap(map), isTurn = true)
        assertFalse(pres.isSimpleMode)
        assertEquals(LogMapCacheStatus.NORMAL_TAIL, pres.cacheStatus)
        assertEquals(
            listOf(LogMiniStyle.PREFIX, LogMiniStyle.VARIABLE, LogMiniStyle.HISTORY, LogMiniStyle.TAIL),
            pres.legendStyles,
        )

        val savedCutMap = map.copy(
            items = map.items.map {
                if (it is LogMapCut) it.copy(kind = CacheBreakKind.SAVED_BLOCK) else it
            },
        )
        assertEquals(LogMapCacheStatus.NORMAL_TAIL, buildMapPresentation(savedCutMap, buildMiniMap(savedCutMap), true).cacheStatus)
    }

    @Test
    fun abnormalCutAndPurgedSegments_classifyCorrectly() {
        val brokenMap = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                block(names = listOf("人设"), tokens = 400),
                LogMapCut(CacheBreakKind.SYSTEM_PROMPT, "人设", 1_000L, 400),
            ),
            note = null,
            segmentsPurged = false,
            totalTokens = 400,
        )
        val brokenPres = buildMapPresentation(brokenMap, buildMiniMap(brokenMap), isTurn = true)
        assertEquals(LogMapCacheStatus.ABNORMAL_BREAK, brokenPres.cacheStatus)
        assertEquals(emptyList<LogMiniStyle>(), brokenPres.legendStyles)

        val purgedMap = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                block(label = LogMapLabel.SYSTEM_PROMPT, tokens = 200),
                LogMapZoneLabel(LogMapZone.HISTORY),
                history(messages = 1, tokens = 200),
            ),
            note = null,
            segmentsPurged = true,
            totalTokens = 400,
        )
        assertFalse(buildMapPresentation(purgedMap, buildMiniMap(purgedMap), isTurn = false).isSimpleMode)
    }

    @Test
    fun notesAndEmptyShape_followTurnAndFallbackRules() {
        val empty = LogContextMap(items = emptyList(), note = CacheBreakKind.NO_DATA, segmentsPurged = false, totalTokens = 55)
        val emptyPres = buildMapPresentation(empty, buildMiniMap(empty), isTurn = false)
        assertEquals(0, emptyPres.entryCount)
        assertEquals(0, emptyPres.partsTotal)
        assertEquals(55, emptyPres.displayTotalTokens)
        assertFalse(emptyPres.isSimpleMode)
        assertTrue(emptyPres.showNote)
        assertFalse(hasMapEntries(null))
        assertFalse(hasMapEntries(empty))
        assertFalse(hasMapEntries(LogContextMap(listOf(LogMapCut(CacheBreakKind.SYSTEM_PROMPT, null, null, 10)), null, false, 10)))

        val firstTurn = LogContextMap(
            items = listOf(block(label = LogMapLabel.SYSTEM_PROMPT, tokens = 100)),
            note = CacheBreakKind.NO_PREVIOUS,
            segmentsPurged = false,
            totalTokens = 100,
        )
        assertTrue(hasMapEntries(firstTurn))
        assertTrue(buildMapPresentation(firstTurn, buildMiniMap(firstTurn), isTurn = true).showNote)
        assertFalse(buildMapPresentation(firstTurn, buildMiniMap(firstTurn), isTurn = false).showNote)
    }

    @Test
    fun formatPercent_markerCount_andIsNormalCutKindExhaustive() {
        assertEquals("0%", formatMapPercent(0, 0))
        assertEquals("0%", formatMapPercent(10, 0))
        assertEquals("0%", formatMapPercent(0, 100))
        assertEquals("<1%", formatMapPercent(5, 20_000))
        assertEquals("55%", formatMapPercent(489, 896))
        assertEquals("45%", formatMapPercent(407, 896))
        assertEquals("100%", formatMapPercent(500, 500))

        val h = history(
            markers = List(6) { LogMarkerLine("10:0$it", null, LogMarkerKind.TICK) },
            moreMarkers = 3,
        )
        assertEquals(9, totalMarkerCount(h))

        val expectedNormal = setOf(CacheBreakKind.TAIL, CacheBreakKind.SAVED_BLOCK)
        for (kind in CacheBreakKind.entries) {
            assertEquals("kind=$kind", kind in expectedNormal, isNormalCutKind(kind))
        }
    }
}
