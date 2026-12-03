package com.situ.aichat.ui.contextlog.shared

import android.annotation.SuppressLint
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.contextlog.model.LogRichSegment
import com.situ.aichat.ui.contextlog.model.LogStructuredNode
import com.situ.aichat.ui.contextlog.model.STRUCTURED_ARRAY_COLLAPSE_THRESHOLD
import com.situ.aichat.ui.contextlog.model.countStructuredHits
import com.situ.aichat.ui.contextlog.model.extractStructuredSegments
import com.situ.aichat.ui.contextlog.model.friendlyFieldLabelRes
import com.situ.aichat.ui.contextlog.model.isPrimitiveArray
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.logReaderColors

private val CardShape = RoundedCornerShape(12.dp)
private val PillShape = RoundedCornerShape(999.dp)
private val RawKeyShape = RoundedCornerShape(4.dp)
private val PrimitiveTagShape = RoundedCornerShape(8.dp)

/**
 * 富文本与无损结构化 JSON 混排渲染块（暖陶/琉璃双脸共用）。
 * 自动识别整串 JSON、fenced JSON 块与末尾独立对象块，并按原序无损展示。
 */
@SuppressLint("ModifierParameter") // 图纸 §4.1 锁定对外签名顺序
@Composable
fun LogRichContentBlock(
    text: String,
    highlightQuery: String = "",
    onCopyRawJson: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val segments = remember(text) { extractStructuredSegments(text) }
    LogRichSegmentsBlock(
        segments = segments,
        highlightQuery = highlightQuery,
        onCopyRawJson = onCopyRawJson,
        modifier = modifier,
    )
}

/**
 * 渲染已由后台（`Dispatchers.Default`）预拆好的 [LogRichSegment] 列表，零主线程 JSON 解析开销。
 */
@Composable
fun LogRichSegmentsBlock(
    segments: List<LogRichSegment>,
    modifier: Modifier = Modifier,
    highlightQuery: String = "",
    onCopyRawJson: ((String) -> Unit)? = null,
) {
    val hitBg = logReaderColors().hit
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        for (segment in segments) {
            when (segment) {
                is LogRichSegment.Prose -> SelectionContainer {
                    Text(
                        text = buildHighlightedText(segment.text, highlightQuery, hitBg),
                        style = AppTheme.typography.secondary,
                        color = AppTheme.colors.text.primary,
                    )
                }
                is LogRichSegment.Structured -> LogStructuredCard(
                    node = segment.node,
                    rawJson = segment.rawJson,
                    label = segment.label,
                    highlightQuery = highlightQuery,
                    onCopyRaw = onCopyRawJson,
                )
            }
        }
    }
}

/**
 * 无损结构化数据卡片（暖陶/琉璃双脸共用）：
 * 保留全部未知键与原始顺序，显式渲染空列表与 `null`，超 5 项数组可展开/收起，角落支持一键复制原 JSON。
 */
@SuppressLint("ModifierParameter") // 图纸 §4.1 锁定对外签名顺序
@Composable
fun LogStructuredCard(
    node: LogStructuredNode,
    rawJson: String,
    label: String? = null,
    highlightQuery: String = "",
    onCopyRaw: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    val headerLabel = label ?: when (node) {
        is LogStructuredNode.Obj -> stringResource(R.string.slog_struct_header_obj, node.fields.size)
        is LogStructuredNode.Arr -> stringResource(R.string.slog_struct_header_arr, node.items.size)
        else -> stringResource(R.string.slog_struct_header_obj, 1)
    }
    val sizeAnimModifier = if (reduceMotion) {
        Modifier
    } else {
        Modifier.animateContentSize(animationSpec = AppMotion.gentleSpring())
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(colors.surface.sunken)
            .border(1.dp, colors.surface.stroke, CardShape)
            .then(sizeAnimModifier)
            .padding(horizontal = AppSpacing.m, vertical = AppSpacing.s),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headerLabel,
                style = AppTheme.typography.caption.copy(fontWeight = FontWeight(560)),
                color = colors.accent.onContainer,
                modifier = Modifier
                    .clip(PillShape)
                    .background(colors.accent.container)
                    .padding(horizontal = AppSpacing.s, vertical = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            if (onCopyRaw != null) {
                val copyDesc = stringResource(R.string.slog_struct_copy_raw)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = copyDesc) {
                            haptics.selection()
                            onCopyRaw(rawJson)
                        }
                        .semantics { contentDescription = copyDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.text.secondary,
                    )
                }
            }
        }
        Spacer(Modifier.height(AppSpacing.xs))
        StructuredNodeView(node = node, highlightQuery = highlightQuery)
    }
}

@Composable
private fun StructuredNodeView(node: LogStructuredNode, highlightQuery: String) {
    when (node) {
        is LogStructuredNode.Obj -> ObjectFieldsView(node, highlightQuery)
        is LogStructuredNode.Arr -> ArrayNodeView(node, highlightQuery)
        else -> ScalarNodeView(node, highlightQuery)
    }
}

@Composable
private fun ObjectFieldsView(obj: LogStructuredNode.Obj, highlightQuery: String) {
    val colors = AppTheme.colors
    if (obj.fields.isEmpty()) {
        Text(
            text = stringResource(R.string.slog_struct_null),
            style = AppTheme.typography.secondary,
            color = colors.text.tertiary,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        obj.fields.forEachIndexed { idx, field ->
            if (idx > 0) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.surface.stroke)
            }
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                FieldKeyRow(rawKey = field.rawKey, highlightQuery = highlightQuery)
                when (val value = field.value) {
                    is LogStructuredNode.Obj -> {
                        val guideColor = colors.accent.primary.copy(alpha = 0.40f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                    val w = 2.dp.toPx()
                                    drawLine(guideColor, Offset(w / 2f, 0f), Offset(w / 2f, size.height), strokeWidth = w)
                                }
                                .padding(start = AppSpacing.m),
                        ) {
                            ObjectFieldsView(value, highlightQuery)
                        }
                    }
                    is LogStructuredNode.Arr -> ArrayNodeView(value, highlightQuery)
                    else -> ScalarNodeView(value, highlightQuery)
                }
            }
        }
    }
}

@Composable
private fun FieldKeyRow(rawKey: String, highlightQuery: String) {
    val colors = AppTheme.colors
    val hitBg = logReaderColors().hit
    val friendlyRes = friendlyFieldLabelRes(rawKey)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        if (friendlyRes != null) {
            Text(
                text = stringResource(friendlyRes),
                style = AppTheme.typography.caption.copy(fontWeight = FontWeight(600)),
                color = colors.text.secondary,
            )
            Text(
                text = buildHighlightedText(rawKey, highlightQuery, hitBg),
                style = AppTheme.typography.caption,
                color = colors.text.tertiary,
                modifier = Modifier
                    .clip(RawKeyShape)
                    .background(colors.surface.raised)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        } else {
            Text(
                text = buildHighlightedText(rawKey, highlightQuery, hitBg),
                style = AppTheme.typography.caption.copy(fontWeight = FontWeight(600)),
                color = colors.text.secondary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArrayNodeView(arr: LogStructuredNode.Arr, highlightQuery: String) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    if (arr.items.isEmpty()) {
        Text(
            text = stringResource(R.string.slog_struct_empty_list),
            style = AppTheme.typography.secondary,
            color = colors.text.tertiary,
        )
        return
    }
    if (isPrimitiveArray(arr)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
            for (item in arr.items) {
                Box(
                    modifier = Modifier
                        .clip(PrimitiveTagShape)
                        .background(colors.surface.raised)
                        .border(0.5.dp, colors.surface.stroke, PrimitiveTagShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    ScalarNodeView(item, highlightQuery)
                }
            }
        }
        return
    }

    var userExpandedOverride by rememberSaveable(highlightQuery) { mutableStateOf<Boolean?>(null) }
    val hiddenHasHit = remember(arr, highlightQuery) {
        highlightQuery.isNotBlank() &&
            arr.items.drop(STRUCTURED_ARRAY_COLLAPSE_THRESHOLD).any { countStructuredHits(it, highlightQuery) > 0 }
    }
    val expanded = userExpandedOverride ?: hiddenHasHit
    val visibleItems = if (expanded || arr.items.size <= STRUCTURED_ARRAY_COLLAPSE_THRESHOLD) {
        arr.items
    } else {
        arr.items.take(STRUCTURED_ARRAY_COLLAPSE_THRESHOLD)
    }
    val guideColor = colors.accent.primary.copy(alpha = 0.40f)

    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        visibleItems.forEachIndexed { index, item ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val w = 2.dp.toPx()
                        drawLine(guideColor, Offset(w / 2f, 0f), Offset(w / 2f, size.height), strokeWidth = w)
                    }
                    .padding(start = AppSpacing.m),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            ) {
                Text(
                    text = "#${index + 1}",
                    style = AppTheme.typography.caption.copy(fontWeight = FontWeight(600)),
                    color = colors.accent.onContainer,
                    modifier = Modifier
                        .clip(PillShape)
                        .background(colors.accent.container.copy(alpha = 0.65f))
                        .padding(horizontal = AppSpacing.s, vertical = 1.dp),
                )
                StructuredNodeView(item, highlightQuery)
            }
        }
        if (arr.items.size > STRUCTURED_ARRAY_COLLAPSE_THRESHOLD) {
            val remaining = arr.items.size - STRUCTURED_ARRAY_COLLAPSE_THRESHOLD
            val toggleText = if (expanded) {
                stringResource(R.string.slog_struct_collapse_more)
            } else {
                stringResource(R.string.slog_struct_expand_more, remaining)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = toggleText) {
                        haptics.selection()
                        userExpandedOverride = !expanded
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = toggleText,
                    style = AppTheme.typography.caption.copy(fontWeight = FontWeight(600)),
                    color = colors.accent.text,
                )
            }
        }
    }
}

@Composable
private fun ScalarNodeView(node: LogStructuredNode, highlightQuery: String) {
    val colors = AppTheme.colors
    val hitBg = logReaderColors().hit
    when (node) {
        is LogStructuredNode.BoolVal -> {
            val bg = if (node.value) colors.status.successContainer else colors.surface.raised
            val fg = if (node.value) colors.status.onSuccess else colors.text.secondary
            val label = stringResource(if (node.value) R.string.slog_struct_bool_true else R.string.slog_struct_bool_false)
            Text(
                text = label,
                style = AppTheme.typography.caption.copy(fontWeight = FontWeight(600)),
                color = fg,
                modifier = Modifier
                    .clip(PillShape)
                    .background(bg)
                    .padding(horizontal = AppSpacing.s, vertical = 2.dp),
            )
        }
        LogStructuredNode.NullVal -> Text(
            text = stringResource(R.string.slog_struct_null),
            style = AppTheme.typography.secondary,
            color = colors.text.tertiary,
        )
        is LogStructuredNode.NumberVal -> Text(
            text = buildHighlightedText(node.raw, highlightQuery, hitBg),
            style = AppTheme.typography.secondary.copy(fontFeatureSettings = "tnum"),
            color = colors.text.primary,
        )
        is LogStructuredNode.TextVal -> {
            if (node.value.isEmpty()) {
                Text(
                    text = stringResource(R.string.slog_struct_empty_str),
                    style = AppTheme.typography.secondary,
                    color = colors.text.tertiary,
                )
            } else {
                SelectionContainer {
                    Text(
                        text = buildHighlightedText(node.value, highlightQuery, hitBg),
                        style = AppTheme.typography.secondary,
                        color = colors.text.primary,
                    )
                }
            }
        }
        else -> Unit
    }
}

private fun buildHighlightedText(text: String, query: String, hitBg: Color): AnnotatedString {
    if (query.isBlank() || text.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var start = 0
        while (start < text.length) {
            val found = text.indexOf(query, startIndex = start, ignoreCase = true)
            if (found < 0) break
            val end = (found + query.length).coerceAtMost(text.length)
            addStyle(SpanStyle(background = hitBg), found, end)
            start = end
        }
    }
}
