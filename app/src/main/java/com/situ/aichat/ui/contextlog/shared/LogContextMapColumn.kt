package com.situ.aichat.ui.contextlog.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.diagnostics.LogTokenFormat
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.contextlog.formatLogTime
import com.situ.aichat.ui.contextlog.model.*
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.LogMapColors

private val W640 = FontWeight(640)
private val W520 = FontWeight(520)

/** 上下文结构卡内芯（双脸共用·方案 A）：汇总行 → 横向分段条 → 动态图例 → 紧凑等高清单 + 可折叠时间标记 + 双态断口条。 */
@Composable
fun LogContextMapColumn(
    map: LogContextMap,
    colors: LogMapColors,
    modifier: Modifier = Modifier,
    miniMap: LogMiniMapModel? = null,
    isTurn: Boolean = false,
) {
    val resolvedMini = miniMap ?: remember(map) { buildMiniMap(map) }
    val pres = remember(map, resolvedMini, isTurn) { buildMapPresentation(map, resolvedMini, isTurn) }
    if (pres.entryCount == 0) {
        Text(stringResource(R.string.clog_map_old), style = AppTheme.typography.secondary, color = AppTheme.colors.text.secondary, modifier = modifier.fillMaxWidth())
        return
    }
    val lastTail = map.items.lastOrNull { it is LogMapBlock && it.zone == LogMapZone.TAIL }
    Column(modifier.fillMaxWidth()) {
        MapSummaryHeader(pres)
        if (resolvedMini.parts.isNotEmpty()) {
            Spacer(Modifier.height(AppSpacing.s))
            LogMiniMap(model = resolvedMini, colors = colors, normalCut = pres.cacheStatus == LogMapCacheStatus.NORMAL_TAIL)
        }
        if (pres.legendStyles.isNotEmpty()) {
            Spacer(Modifier.height(AppSpacing.xs))
            LogMapLegend(colors = colors, styles = pres.legendStyles)
        }
        if (map.segmentsPurged) {
            Spacer(Modifier.height(AppSpacing.s))
            Text(stringResource(R.string.clog_map_purged), style = AppTheme.typography.caption, color = AppTheme.colors.text.secondary)
        }
        if (pres.showNote && map.note != null) {
            Spacer(Modifier.height(AppSpacing.xs))
            Text(cutBodyText(map.note, null), style = AppTheme.typography.caption, color = AppTheme.colors.text.secondary)
        }
        Spacer(Modifier.height(AppSpacing.s))
        var seenZone = false
        map.items.forEach { item ->
            when (item) {
                is LogMapZoneLabel -> if (!pres.isSimpleMode) {
                    if (seenZone) Spacer(Modifier.height(AppSpacing.s))
                    seenZone = true
                    Box(Modifier.fillMaxWidth().height(1.dp).background(AppTheme.colors.surface.stroke))
                    Spacer(Modifier.height(AppSpacing.s))
                    ZoneHeader(item.zone)
                }
                is LogMapBlock -> BlockRow(item, colors, isLastTail = item === lastTail, partsTotal = pres.partsTotal)
                is LogMapHistory -> HistoryRow(item, colors, partsTotal = pres.partsTotal)
                is LogMapCut -> LogCutFrame(item)
            }
        }
    }
}

@Composable
private fun MapSummaryHeader(pres: LogMapPresentation) {
    val c = AppTheme.colors
    val (bg, fg, label) = when (pres.cacheStatus) {
        LogMapCacheStatus.NORMAL_TAIL -> Triple(c.status.successContainer, c.status.onSuccess, stringResource(R.string.logv2_map_status_tail_only))
        LogMapCacheStatus.ABNORMAL_BREAK -> Triple(c.status.errorContainer, c.status.onError, stringResource(R.string.logv2_map_status_broken))
        LogMapCacheStatus.NONE -> Triple(c.surface.sunken, c.text.secondary, stringResource(R.string.logv2_map_parts_count, pres.entryCount))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.logv2_map_total_tokens, LogTokenFormat.compact(pres.displayTotalTokens)),
            style = AppTheme.typography.label.copy(fontFeatureSettings = "tnum"), color = c.text.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(AppSpacing.s))
        Text(
            label, style = AppTheme.typography.caption.copy(fontWeight = W520), color = fg, maxLines = 1,
            modifier = Modifier.clip(AppTheme.shapes.full).background(bg).padding(horizontal = AppSpacing.s, vertical = 2.dp),
        )
    }
}

@Composable
private fun ZoneHeader(zone: LogMapZone) {
    val res = when (zone) {
        LogMapZone.PREFIX -> R.string.clog_zone_prefix
        LogMapZone.HISTORY -> R.string.clog_zone_history
        LogMapZone.TAIL -> R.string.clog_zone_tail
    }
    Text(stringResource(res), style = AppTheme.typography.caption.copy(fontWeight = W640), color = AppTheme.colors.text.secondary, modifier = Modifier.padding(bottom = AppSpacing.xs))
}

@Composable
private fun BlockRow(block: LogMapBlock, colors: LogMapColors, isLastTail: Boolean, partsTotal: Int) {
    val variable = block.variable || block.savedBlock
    val color = when {
        variable -> colors.variable
        block.zone == LogMapZone.TAIL -> colors.tail
        else -> colors.prefix
    }
    val more = if (block.moreCount > 0) stringResource(R.string.clog_map_more_modules, block.moreCount) else null
    val name = block.label?.let { stringResource(mapLabelRes(it)) } ?: (block.names + listOfNotNull(more)).joinToString(" · ")
    val extra = when {
        block.savedBlock -> stringResource(R.string.clog_saved_block_extra)
        isLastTail -> stringResource(R.string.clog_tail_note)
        else -> null
    }
    CompactMapRow(color, variable, name, extra, block.tokens, partsTotal)
}

@Composable
private fun CompactMapRow(color: Color, hatched: Boolean, name: String, extra: String?, tokens: Int, partsTotal: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = AppSpacing.xs), verticalAlignment = Alignment.Top) {
        Spacer(Modifier.padding(top = 4.dp).size(10.dp).logMapFill(color, hatched, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(AppSpacing.s))
        Column(Modifier.weight(1f)) {
            Text(name, style = AppTheme.typography.secondary.copy(lineHeight = 18.sp), color = AppTheme.colors.text.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            extra?.let { Text(it, style = AppTheme.typography.caption, color = AppTheme.colors.text.secondary, modifier = Modifier.padding(top = 2.dp)) }
        }
        Spacer(Modifier.width(AppSpacing.s))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.logv2_map_token_value, LogTokenFormat.compact(tokens)),
                style = AppTheme.typography.captionNumeric.copy(fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = W520),
                color = AppTheme.colors.text.primary, maxLines = 1,
            )
            Spacer(Modifier.width(AppSpacing.xs))
            Text(
                formatMapPercent(tokens, partsTotal),
                style = AppTheme.typography.captionNumeric.copy(lineHeight = 18.sp), color = AppTheme.colors.text.secondary,
                textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.widthIn(min = 32.dp),
            )
        }
    }
}

@Composable
private fun HistoryRow(h: LogMapHistory, colors: LogMapColors, partsTotal: Int) {
    CompactMapRow(colors.history, false, stringResource(R.string.clog_history_row, h.messageCount), null, h.tokens, partsTotal)
    val markerTotal = totalMarkerCount(h)
    if (markerTotal <= 0) return
    var markersExpanded by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val toggleLabel = stringResource(R.string.logv2_map_markers_toggle, markerTotal)
    val shape = AppTheme.shapes.small
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, top = AppSpacing.xs).heightIn(min = 48.dp)
            .clip(shape).background(AppTheme.colors.surface.sunken)
            .clickable(role = Role.Button, onClickLabel = toggleLabel) { haptics.selection(); markersExpanded = !markersExpanded }
            .padding(horizontal = AppSpacing.m, vertical = AppSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppActionIcons.Clock, contentDescription = null, tint = AppTheme.colors.text.secondary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(AppSpacing.xs))
        Text(toggleLabel, style = AppTheme.typography.caption.copy(fontWeight = W520), color = AppTheme.colors.text.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(AppSpacing.xs))
        Icon(if (markersExpanded) AppActionIcons.ChevronUp else AppActionIcons.ChevronDown, contentDescription = null, tint = AppTheme.colors.text.secondary, modifier = Modifier.size(16.dp))
    }
    AnimatedVisibility(
        visible = markersExpanded,
        enter = if (reduceMotion) EnterTransition.None else expandVertically(AppMotion.gentleSpring()),
        exit = if (reduceMotion) ExitTransition.None else shrinkVertically(AppMotion.gentleSpring()),
    ) {
        val primary = AppTheme.colors.text.primary
        val secondary = AppTheme.colors.text.secondary
        val tickText = stringResource(R.string.clog_marker_tick)
        val sceneText = stringResource(R.string.clog_marker_scene)
        Column(
            Modifier.fillMaxWidth().padding(start = 18.dp, top = AppSpacing.xs).clip(shape)
                .background(AppTheme.colors.surface.sunken).padding(horizontal = AppSpacing.m, vertical = AppSpacing.s),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
            h.markers.forEach { m ->
                val detail = when (m.kind) {
                    LogMarkerKind.PAUSE -> m.detail.orEmpty()
                    LogMarkerKind.TICK -> tickText
                    LogMarkerKind.SCENE -> sceneText
                }
                Row(verticalAlignment = Alignment.Top) {
                    Spacer(Modifier.padding(top = 4.dp).size(6.dp).clip(CircleShape).background(colors.history))
                    Spacer(Modifier.width(AppSpacing.s))
                    Text(
                        buildAnnotatedString {
                            withStyle(AppTheme.typography.captionNumeric.copy(fontWeight = W520, color = primary).toSpanStyle()) { append(m.label) }
                            append(" ")
                            withStyle(SpanStyle(color = secondary)) { append(detail) }
                        },
                        style = AppTheme.typography.caption, color = secondary,
                    )
                }
            }
            if (h.moreMarkers > 0) {
                Text(stringResource(R.string.clog_markers_more, h.moreMarkers), style = AppTheme.typography.caption, color = secondary, modifier = Modifier.padding(start = 14.dp))
            }
        }
    }
}

/** 断口说明条（双态·同时服务上下文结构卡与阅读器页）：正常断口柔和绿底无虚线；异常断口保留红底 + 1dp 虚线描边。 */
@Composable
internal fun LogCutFrame(cut: LogMapCut) {
    val body = buildString {
        cut.previousTimeMillis?.let { append(stringResource(R.string.clog_cut_prev, formatLogTime(it))) }
        append(cutBodyText(cut.kind, cut.moduleName))
        if (cut.uncachedTokens > 0) {
            if (!chineseUnits()) append(" ")
            append(stringResource(R.string.clog_cut_cost, LogTokenFormat.compact(cut.uncachedTokens)))
        }
    }
    val shape = AppTheme.shapes.small
    val normal = isNormalCutKind(cut.kind)
    val bg = if (normal) AppTheme.colors.status.successContainer else AppTheme.colors.status.errorContainer
    val fg = if (normal) AppTheme.colors.status.onSuccess else AppTheme.colors.status.onError
    val frameModifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.xs).clip(shape).background(bg).let { m ->
        if (normal) m else m.drawBehind {
            val w = 1.dp.toPx()
            drawRoundRect(
                fg, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
            )
        }
    }.padding(horizontal = AppSpacing.m, vertical = AppSpacing.s)
    Column(frameModifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (normal) AppActionIcons.Check else Icons.Outlined.ContentCut, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(AppSpacing.xs))
            Text(stringResource(if (normal) R.string.logv2_map_cut_ok_title else R.string.clog_cut_title), style = AppTheme.typography.caption.copy(fontWeight = W640), color = fg)
        }
        Text(body, style = AppTheme.typography.caption, color = fg)
    }
}
