package com.situ.aichat.ui.liuli.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.chat.rememberBubbleMaxWidth
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.page.liuliTouchHeight

/**
 * 长文折叠（图纸 2026-09-05 卷二C §4.10 · A-1 · 契约 §5.3）：**只对 AI 泡 × 已显形**——排版行数超
 * [FOLD_LINE_LIMIT] 才折，折后露 [FOLD_VISIBLE_LINES] 行 + 底部渐隐带 + 下一行「展开全文」。
 *
 * 展开**只在本会话内记住**（[LiuliFoldState] 是普通 `remember`·重建即忘 = 全部折回·§3.4），展开后不再提供
 * 收起（对版稿只画了展开）。折叠**只裁显示高度**：长按 / 右滑引用 / 双击回应 / 飞入上报 / 递送变身全部照旧。
 *
 * 行数在**测量期**用 `rememberTextMeasurer` 先量后布（§3.1）——`onTextLayout` 回填会先出一帧全高再折，
 * 长文泡上是肉眼可见的一跳。
 */
@Composable
internal fun LiuliFoldableText(
    text: String,
    style: TextStyle,
    color: Color,
    /** 已显形（占位三点期不折·A-1）。 */
    revealed: Boolean,
    /** 用户自己写的不折（A-1）。 */
    isUser: Boolean,
    /** 本会话内已展开过。 */
    expanded: Boolean,
    onExpand: () -> Unit,
    /** 渐隐带的落色 = 泡底色（透明 → 泡色）。 */
    fadeColor: Color,
    modifier: Modifier = Modifier,
    /** 文本可用宽（默认 = 气泡最大宽减去左右 12dp 内边距）。 */
    maxTextWidth: Dp = rememberBubbleMaxWidth() - 24.dp,
    /** 列表顶层共享的 [TextMeasurer]；缺省时仅在模糊区按需回退新建。 */
    textMeasurer: TextMeasurer? = null,
) {
    val density = LocalDensity.current
    val widthPx = with(density) { maxTextWidth.roundToPx() }
    val fontSizePx = with(density) { style.fontSize.toPx() }
    val eligible = revealed && !isUser && !expanded
    val quickDecision = remember(text, widthPx, fontSizePx, eligible) {
        if (!eligible || widthPx <= 0) false else liuliQuickFoldDecision(text, widthPx, fontSizePx)
    }
    val shouldFold = if (quickDecision != null) {
        quickDecision
    } else {
        val measurer = textMeasurer ?: rememberTextMeasurer()
        remember(text, style, widthPx, measurer) {
            measurer.measure(
                text = AnnotatedString(text),
                style = style,
                maxLines = FOLD_LINE_LIMIT + 1,
                constraints = Constraints(maxWidth = widthPx),
            ).let { it.lineCount > FOLD_LINE_LIMIT || it.hasVisualOverflow }
        }
    }
    Box(modifier = modifier) {
        if (!shouldFold) {
            Text(text, style = style, color = color)
            return@Box
        }
        val fadeBrush = remember(fadeColor) { Brush.verticalGradient(listOf(Color.Transparent, fadeColor)) }
        Column {
            Box {
                Text(
                    text,
                    style = style,
                    color = color,
                    maxLines = FOLD_VISIBLE_LINES,
                    overflow = TextOverflow.Clip,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(LiuliChatGeometry.foldFade)
                        .background(fadeBrush),
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                // 复核 R1 🔴-1（REDLINES「a11y 48dp」）：文字链触达 48 居中外溢、版位仍一行字高；
                // 外溢的上半截落在渐隐带、下半截落在泡内边距，都不是别人的触达面。48 框隐形，故不给 ripple。
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = EXPAND_TOP)
                        .liuliTouchHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = onExpand,
                        ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        stringResource(R.string.liuli_expand_full_text),
                        style = ExpandLabelStyle,
                        color = AppTheme.colors.accent.text,
                    )
                }
            }
        }
    }
}

/**
 * 本会话内的展开记账（图纸 §3.4）：**纯瞬态**——只增不减，重建（转屏 / 进程回来）即忘、全部折回。
 * 不入库、不进上下文、不影响任何递送机制。
 */
@Stable
internal class LiuliFoldState {
    private val expanded = mutableStateListOf<String>()

    /** 幂等：同一条重复展开不重复记账（T1-2）。 */
    fun expand(uuid: String) {
        if (uuid !in expanded) expanded.add(uuid)
    }

    fun isExpanded(uuid: String): Boolean = uuid in expanded

    /** 图纸 §3.1 的判据式：行数超阈且本会话未展开过。 */
    fun isFolded(uuid: String, lineCount: Int): Boolean = lineCount > FOLD_LINE_LIMIT && !isExpanded(uuid)

    /** 只供测试观测（生产码一律走 [isExpanded]）。 */
    internal val expandedCount: Int get() = expanded.size
}

/**
 * 「这条该折吗」纯函数（A-1 · T1-2）：**排版行数** > [FOLD_LINE_LIMIT] × 已显形 × 非用户泡。
 * 阈值改这一个常量即可（用户看真机后可调）。
 */
internal fun liuliShouldFold(lineCount: Int, revealed: Boolean, isUser: Boolean): Boolean =
    revealed && !isUser && lineCount > FOLD_LINE_LIMIT

/**
 * 数学可证的 fontScale 感知折叠快判纯函数（T1）：
 * - 返回 `true` = 必折叠（≥ [FOLD_LINE_LIMIT] 个硬换行 ⇒ ≥ 13 行），跳过 `TextMeasurer`；
 * - 返回 `false` = 必不折叠（无 `\t` 且长度在保守单字符宽 `fontSizePx * 1.5f` 下绝不超过 [FOLD_LINE_LIMIT] 行），跳过 `TextMeasurer`；
 * - 返回 `null` = 落入边界模糊区，交共享 `TextMeasurer` 封顶测 13 行精确裁决。
 */
internal fun liuliQuickFoldDecision(text: String, widthPx: Int, fontSizePx: Float): Boolean? {
    var newlines = 0
    var hasTab = false
    for (i in 0 until text.length) {
        when (text[i]) {
            '\n' -> {
                newlines++
                if (newlines >= FOLD_LINE_LIMIT) return true
            }
            '\t' -> hasTab = true
        }
    }
    if (!hasTab && widthPx > 0 && fontSizePx > 0f) {
        val maxGlyphPx = fontSizePx * 1.5f
        val charsPerLine = (widthPx / maxGlyphPx).toInt().coerceAtLeast(1)
        val remLines = FOLD_LINE_LIMIT - newlines
        if (text.length <= (remLines / 2) * charsPerLine) return false
    }
    return null
}

/** 折叠阈值与折后露出的行数（A-1·孤值即打回）。 */
internal const val FOLD_LINE_LIMIT = 12
internal const val FOLD_VISIBLE_LINES = 10

/** 「展开全文」落值（A-1：12.5sp W500 归梯 520·色走 `accent.text`·左对齐；对版稿 `.more{margin-top:2}`）。 */
private val ExpandLabelStyle = AppTypography.snackbarBody.copy(fontWeight = FontWeight(520))
private val EXPAND_TOP = 2.dp
