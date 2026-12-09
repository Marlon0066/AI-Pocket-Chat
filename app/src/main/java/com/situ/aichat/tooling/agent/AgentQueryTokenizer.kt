package com.situ.aichat.tooling.agent

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 中英文混合检索分词、日期区间解析与相关性打分器（图纸 §2.1 / §3.3 / §9）。
 * 全纯逻辑、零外部依赖，不使用 Android ICU 易崩正则属性（纯码点扫描）。
 */
internal object AgentQueryTokenizer {

    const val VECTOR_SCORE_WEIGHT = 0.55
    const val KEYWORD_SCORE_WEIGHT = 0.45
    const val MIN_HYBRID_SCORE = 0.22
    const val MIN_KEYWORD_ONLY_SCORE = 0.25

    data class TokenSet(
        val normalizedText: String,
        val latinTokens: Set<String>,
        val cjkNgrams: Set<String>,
    ) {
        val isEmpty: Boolean get() = latinTokens.isEmpty() && cjkNgrams.isEmpty()
    }

    /** 将输入拆分为英文/数字词元与中文 2–3 字 n-gram（单字中文保留 1-gram）。 */
    fun tokenize(text: String): TokenSet {
        val normalized = text.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return TokenSet("", emptySet(), emptySet())

        val latin = LinkedHashSet<String>()
        val cjk = LinkedHashSet<String>()
        val latinBuf = StringBuilder()
        val cjkBuf = StringBuilder()

        fun flushLatin() {
            if (latinBuf.isNotEmpty()) { latin.add(latinBuf.toString()); latinBuf.clear() }
        }
        fun flushCjk() {
            if (cjkBuf.isEmpty()) return
            val run = cjkBuf.toString(); cjkBuf.clear()
            if (run.length <= 2) {
                cjk.add(run)
            } else {
                for (i in 0..run.length - 2) cjk.add(run.substring(i, i + 2))
                for (i in 0..run.length - 3) cjk.add(run.substring(i, i + 3))
            }
        }

        for (ch in normalized) {
            when {
                ch.isAsciiAlnum() -> { flushCjk(); latinBuf.append(ch) }
                ch.isCjkIdeograph() -> { flushLatin(); cjkBuf.append(ch) }
                else -> { flushLatin(); flushCjk() }
            }
        }
        flushLatin(); flushCjk()
        return TokenSet(normalized, latin, cjk)
    }

    /** 计算查询与文档的关键词匹配分 `[0.0, 1.0]`（完整短语精确命中 ≥ 0.90）。 */
    fun keywordScore(query: String, document: String): Double {
        val q = tokenize(query)
        if (q.isEmpty) return 0.0
        val d = tokenize(document)
        if (d.normalizedText.isEmpty()) return 0.0

        val exactPhraseHit = q.normalizedText.length >= 2 && d.normalizedText.contains(q.normalizedText)
        var totalWeight = 0.0
        var matchedWeight = 0.0

        for (token in q.latinTokens) {
            val weight = if (token.length >= 3) 1.5 else 1.0
            totalWeight += weight
            when {
                token in d.latinTokens -> matchedWeight += weight
                token.length >= 3 && d.normalizedText.contains(token) -> matchedWeight += weight * 0.7
            }
        }
        for (ngram in q.cjkNgrams) {
            val weight = if (ngram.length == 3) 1.3 else 1.0
            totalWeight += weight
            if (d.normalizedText.contains(ngram)) matchedWeight += weight
        }

        val overlap = if (totalWeight > 0.0) (matchedWeight / totalWeight).coerceIn(0.0, 1.0) else 0.0
        return if (exactPhraseHit) maxOf(overlap, 0.90) else overlap
    }

    /** 融合向量余弦相似度与关键词分；向量不可用时无缝退化为纯关键词分。 */
    fun hybridScore(keywordScore: Double, vectorSimilarity: Double?): Double {
        val kw = keywordScore.coerceIn(0.0, 1.0)
        if (vectorSimilarity == null) return kw
        val vec = vectorSimilarity.coerceIn(0.0, 1.0)
        return (VECTOR_SCORE_WEIGHT * vec + KEYWORD_SCORE_WEIGHT * kw).coerceIn(0.0, 1.0)
    }

    fun passesThreshold(score: Double, hasVector: Boolean): Boolean =
        score >= if (hasVector) MIN_HYBRID_SCORE else MIN_KEYWORD_ONLY_SCORE

    /**
     * 严格解析 `yyyy-MM-dd` 闭区间日期，按设备时区转为半开毫秒区间 `[startMillis, endMillisExclusive)`。
     * 两侧均为空或非法时返回 null（表示不做日期硬过滤）。
     */
    fun parseDateRange(
        dateFrom: String?,
        dateTo: String?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Pair<Long, Long>? {
        val fromDate = parseIsoDate(dateFrom)
        val toDate = parseIsoDate(dateTo)
        if (fromDate == null && toDate == null) return null

        val startMillis = fromDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L
        val endMillis = toDate?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE
        return if (endMillis <= startMillis) startMillis to startMillis else startMillis to endMillis
    }

    fun parseIsoDate(raw: String?): LocalDate? {
        val s = raw?.trim()?.takeIf { it.length == 10 } ?: return null
        return runCatching { LocalDate.parse(s, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
    }

    private fun Char.isAsciiAlnum(): Boolean = (this in 'a'..'z') || (this in '0'..'9')
    private fun Char.isCjkIdeograph(): Boolean = (this in '\u4E00'..'\u9FFF') || (this in '\u3400'..'\u4DBF')
}
