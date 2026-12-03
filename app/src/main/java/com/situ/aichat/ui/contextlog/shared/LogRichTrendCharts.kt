package com.situ.aichat.ui.contextlog.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.contextlog.model.LogFormat
import com.situ.aichat.ui.contextlog.model.LogRichTrendDay
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

private val RICH_AXIS = 32.dp
private val RICH_BAR_TOP = 20.dp
private val RICH_BAR_TOP_WITH_FAIL = 28.dp
private val RICH_CURVE_TOP = 24.dp
private val RICH_BOTTOM = 18.dp
private val RICH_TICK_GAP = 5.dp

/** 三次贝塞尔曲线段（用于单调保形平滑曲线与单测验证）。 */
internal data class CubicBezierSegment(
    val start: Pair<Float, Float>,
    val cp1: Pair<Float, Float>,
    val cp2: Pair<Float, Float>,
    val end: Pair<Float, Float>,
)

/** 纵轴上限：3 / 6 / 15 × 10ᵏ（三等分恒为整数）。 */
internal fun niceCeilRich(max: Long): Long {
    if (max <= 3L) return 3L
    var p = 1L
    while (true) {
        for (m in longArrayOf(3L, 6L, 15L)) {
            if (m * p >= max) return m * p
        }
        p *= 10L
    }
}

/** 纵轴刻度标签：小数值（中文 < 3,000）用精确数避免万字四舍五入出现多个重复 `0`。 */
internal fun richAxisLabel(v: Long, yMax: Long, chineseUnits: Boolean): String =
    if (chineseUnits && yMax < 3_000L) LogFormat.bigTokens(v, chineseUnits = true)
    else LogFormat.axisTokens(v, chineseUnits)

/** 将点击横坐标反推为柱图/曲线的列下标；落在左轴或越界返回 `null`。 */
internal fun columnIndexAtX(x: Float, totalWidth: Float, axisWidth: Float, count: Int): Int? {
    if (count <= 0 || totalWidth <= axisWidth || x < axisWidth || x > totalWidth) return null
    val cw = (totalWidth - axisWidth) / count
    return ((x - axisWidth) / cw).toInt().coerceIn(0, count - 1)
}

/**
 * Fritsch-Carlson 单调分段三次贝塞尔控制点计算（卷一 §4.3 锁定）：
 * 切线单调保形且所有控制点 `y` 严格钳位在 `[minY, maxY]` 内，杜绝 0%/100% 穿底冲顶。
 */
internal fun monotonicCubicSegments(
    points: List<Pair<Float, Float>>,
    minY: Float,
    maxY: Float,
): List<CubicBezierSegment> {
    val n = points.size
    if (n < 2) return emptyList()
    val slopes = FloatArray(n - 1) { k ->
        val dx = points[k + 1].first - points[k].first
        if (dx == 0f) 0f else (points[k + 1].second - points[k].second) / dx
    }
    val tangents = FloatArray(n) { k ->
        when (k) {
            0 -> slopes[0]
            n - 1 -> slopes[n - 2]
            else -> if (slopes[k - 1] * slopes[k] <= 0f) 0f else (slopes[k - 1] + slopes[k]) / 2f
        }
    }
    return List(n - 1) { k ->
        val p0 = points[k]
        val p1 = points[k + 1]
        val dx = p1.first - p0.first
        val cp1x = p0.first + dx / 3f
        val cp1y = (p0.second + tangents[k] * dx / 3f).coerceIn(minY, maxY)
        val cp2x = p1.first - dx / 3f
        val cp2y = (p1.second - tangents[k + 1] * dx / 3f).coerceIn(minY, maxY)
        CubicBezierSegment(start = p0, cp1 = cp1x to cp1y, cp2 = cp2x to cp2y, end = p1)
    }
}

internal fun richIsolatedPoint(days: List<LogRichTrendDay>, k: Int): Boolean =
    days[k].chatHitRatePercent != null &&
        days.getOrNull(k - 1)?.chatHitRatePercent == null &&
        days.getOrNull(k + 1)?.chatHitRatePercent == null

/**
 * 交互式每日用量堆叠柱图（卷一 §4.2 锁定·暖陶/琉璃双脸共用）：
 * 下段缓存命中、上段常规用量、柱顶失败红点 + 点击选日高亮背板。
 */
@Composable
fun LogInteractiveUsageBarChart(
    days: List<LogRichTrendDay>,
    selectedIndex: Int,
    chineseUnits: Boolean,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val measurer = rememberTextMeasurer()
    val axisPx = with(LocalDensity.current) { RICH_AXIS.toPx() }
    val latestOnSelect by rememberUpdatedState(onSelectDay)
    val style = AppTypography.settingsRowSubtitle.copy(color = colors.text.secondary)
    val dayLabels = days.map { stringResource(R.string.clog_day_short, it.dayOfMonth) }
    val maxTotal = days.maxOfOrNull { it.totalTokens } ?: 0L
    val selectedDayNum = days.getOrNull(selectedIndex)?.dayOfMonth ?: days.lastOrNull()?.dayOfMonth ?: 0
    val a11y = stringResource(
        R.string.slog_trend_usage_a11y,
        days.size,
        LogFormat.bigTokens(maxTotal, chineseUnits),
        selectedDayNum,
    )

    Canvas(
        modifier = Modifier
            .heightIn(min = 148.dp)
            .then(modifier)
            .fillMaxWidth()
            .height(164.dp)
            .pointerInput(days.size) {
                detectTapGestures { offset ->
                    columnIndexAtX(offset.x, size.width.toFloat(), axisPx, days.size)?.let { idx ->
                        haptics.selection()
                        latestOnSelect(idx)
                    }
                }
            }
            .clearAndSetSemantics { contentDescription = a11y },
    ) {
        val axis = RICH_AXIS.toPx()
        val week = days.size <= 7
        val top = (if (week && days.any { it.failures > 0 }) RICH_BAR_TOP_WITH_FAIL else RICH_BAR_TOP).toPx()
        val plotH = size.height - RICH_BOTTOM.toPx() - top
        val yMax = niceCeilRich(maxTotal)
        fun y(v: Long) = top + plotH * (1f - v.toFloat() / yMax)

        for (i in 0..3) {
            val v = yMax * i / 3
            richGridLine(axis, y(v), colors.surface.stroke)
            if (maxTotal > 0L || i == 0) {
                richTickLabel(measurer, axis, richAxisLabel(v, yMax, chineseUnits), y(v), style)
            }
        }
        if (days.isEmpty()) return@Canvas

        val cw = (size.width - axis) / days.size
        if (selectedIndex in days.indices) {
            drawRoundRect(
                color = colors.accent.container.copy(alpha = 0.45f),
                topLeft = Offset(axis + selectedIndex * cw, top),
                size = Size(cw, plotH),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
        }

        val barW = cw * (if (week) 0.56f else 0.68f)
        val radius = CornerRadius(if (week) 4.dp.toPx() else 2.dp.toPx())
        val hitColor = colors.status.onSuccess
        val restColor = colors.accent.primary.copy(alpha = 0.42f)
        val errorDotColor = colors.status.onError

        days.forEachIndexed { i, d ->
            val left = axis + i * cw + (cw - barW) / 2f
            val cx = left + barW / 2f
            val topY = y(d.totalTokens)
            if (d.totalTokens > 0L) {
                val bar = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = left,
                            top = topY,
                            right = left + barW,
                            bottom = y(0),
                            topLeftCornerRadius = radius,
                            topRightCornerRadius = radius,
                        ),
                    )
                }
                clipPath(bar) {
                    drawRect(restColor, Offset(left, topY), Size(barW, y(0) - topY))
                    drawRect(hitColor, Offset(left, y(d.hitTokens)), Size(barW, y(0) - y(d.hitTokens)))
                }
            }
            if (d.failures > 0) {
                drawCircle(color = errorDotColor, radius = 3.dp.toPx(), center = Offset(cx, topY - 4.dp.toPx()))
            }
            if (week) {
                barTopLabel(d.totalTokens, chineseUnits)?.let { label ->
                    val t = measurer.measure(label, style)
                    val extraLift = if (d.failures > 0) 7.dp.toPx() else 0f
                    val labelY = (topY - 3.dp.toPx() - extraLift - t.size.height).coerceAtLeast(0f)
                    drawText(t, topLeft = Offset(cx - t.size.width / 2f, labelY))
                }
            }
        }
        richDayLabels(measurer, axis, dayLabels, cw, style)
    }
}

/**
 * 单调三次贝塞尔对话缓存命中曲线（卷一 §4.3 锁定·暖陶/琉璃双脸共用）：
 * 含 40% 虚线参考线、平滑渐变填充、选中日竖向引导线与双层圆节点。
 */
@Composable
fun LogSmoothHitRateChart(
    days: List<LogRichTrendDay>,
    selectedIndex: Int,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val measurer = rememberTextMeasurer()
    val axisPx = with(LocalDensity.current) { RICH_AXIS.toPx() }
    val latestOnSelect by rememberUpdatedState(onSelectDay)
    val style = AppTypography.settingsRowSubtitle.copy(color = colors.text.secondary)
    val lineColor = colors.status.onSuccess
    val selectedStyle = AppTypography.settingsRowSubtitle.copy(color = lineColor, fontWeight = FontWeight(640))
    val warnColor = colors.status.onWarning.copy(alpha = 0.72f)
    val warnStyle = AppTypography.settingsRowSubtitle.copy(color = warnColor)
    val dayLabels = days.map { stringResource(R.string.clog_day_short, it.dayOfMonth) }
    val selectedDayNum = days.getOrNull(selectedIndex)?.dayOfMonth ?: days.lastOrNull()?.dayOfMonth ?: 0
    val a11y = stringResource(R.string.slog_trend_cache_a11y, days.size, selectedDayNum)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(156.dp)
            .pointerInput(days.size) {
                detectTapGestures { offset ->
                    columnIndexAtX(offset.x, size.width.toFloat(), axisPx, days.size)?.let { idx ->
                        haptics.selection()
                        latestOnSelect(idx)
                    }
                }
            }
            .clearAndSetSemantics { contentDescription = a11y },
    ) {
        val axis = RICH_AXIS.toPx()
        val top = RICH_CURVE_TOP.toPx()
        val plotH = size.height - RICH_BOTTOM.toPx() - top
        val bottomY = top + plotH
        fun y(pct: Int) = top + plotH * (1f - pct / 100f)

        for (pct in listOf(0, 50, 100)) {
            richGridLine(axis, y(pct), colors.surface.stroke)
            richTickLabel(measurer, axis, "$pct%", y(pct), style)
        }

        // 40% 参考虚线（对应用户拍板标准档 LOW_CACHE_THRESHOLD_PERCENT = 40）
        val y40 = top + plotH * (1f - 0.40f)
        drawLine(
            color = warnColor,
            start = Offset(axis, y40),
            end = Offset(size.width, y40),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
        )
        val guideLabel = measurer.measure("40%", warnStyle)
        drawText(
            guideLabel,
            topLeft = Offset(size.width - guideLabel.size.width, y40 - 2.dp.toPx() - guideLabel.size.height),
        )

        if (days.isEmpty()) return@Canvas
        val week = days.size <= 7
        val cw = (size.width - axis) / days.size
        fun x(i: Int) = axis + i * cw + cw / 2f

        if (selectedIndex in days.indices) {
            drawLine(
                color = colors.accent.primary.copy(alpha = 0.35f),
                start = Offset(x(selectedIndex), top),
                end = Offset(x(selectedIndex), bottomY),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val fillBrush = Brush.verticalGradient(
            colors = listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.02f)),
            startY = top,
            endY = bottomY,
        )
        var i = 0
        while (i < days.size) {
            if (days[i].chatHitRatePercent == null) {
                i++
                continue
            }
            var j = i
            while (j + 1 < days.size && days[j + 1].chatHitRatePercent != null) j++
            if (j > i) {
                val pts = (i..j).map { k -> x(k) to y(days[k].chatHitRatePercent!!) }
                val segs = monotonicCubicSegments(pts, minY = top, maxY = bottomY)
                val linePath = Path().apply {
                    moveTo(pts.first().first, pts.first().second)
                    for (seg in segs) {
                        cubicTo(
                            seg.cp1.first, seg.cp1.second,
                            seg.cp2.first, seg.cp2.second,
                            seg.end.first, seg.end.second,
                        )
                    }
                }
                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(pts.last().first, bottomY)
                    lineTo(pts.first().first, bottomY)
                    close()
                }
                drawPath(fillPath, brush = fillBrush)
                drawPath(
                    linePath,
                    color = lineColor,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            i = j + 1
        }

        val lastNonNull = days.indexOfLast { it.chatHitRatePercent != null }
        val dotFill = colors.surface.raised
        days.forEachIndexed { k, d ->
            val pct = d.chatHitRatePercent ?: return@forEachIndexed
            val c = Offset(x(k), y(pct))
            if (k == selectedIndex) {
                drawCircle(lineColor.copy(alpha = 0.25f), 5.dp.toPx(), c)
                drawCircle(lineColor, 3.6.dp.toPx(), c)
                val t = measurer.measure("$pct%", selectedStyle)
                val tx = (c.x - t.size.width / 2f).coerceIn(axis, size.width - t.size.width)
                drawText(t, topLeft = Offset(tx, (c.y - 6.dp.toPx() - t.size.height).coerceAtLeast(0f)))
            } else if (week || k == lastNonNull || richIsolatedPoint(days, k)) {
                drawCircle(dotFill, 2.4.dp.toPx(), c)
                drawCircle(lineColor, 2.4.dp.toPx(), c, style = Stroke(width = 1.6.dp.toPx()))
            }
        }
        richDayLabels(measurer, axis, dayLabels, cw, style)
    }
}

private fun DrawScope.richGridLine(axis: Float, y: Float, color: Color) =
    drawLine(color, Offset(axis, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())

private fun DrawScope.richTickLabel(measurer: TextMeasurer, axis: Float, text: String, y: Float, style: TextStyle) {
    val t = measurer.measure(text, style)
    drawText(t, topLeft = Offset(axis - RICH_TICK_GAP.toPx() - t.size.width, y - t.size.height / 2f))
}

private fun DrawScope.richDayLabels(measurer: TextMeasurer, axis: Float, labels: List<String>, cw: Float, style: TextStyle) {
    val bottom = RICH_BOTTOM.toPx()
    for (i in dayLabelIndices(labels.size)) {
        val t = measurer.measure(labels[i], style)
        val cx = axis + i * cw + cw / 2f
        drawText(t, topLeft = Offset(cx - t.size.width / 2f, size.height - bottom + (bottom - t.size.height) / 2f))
    }
}
