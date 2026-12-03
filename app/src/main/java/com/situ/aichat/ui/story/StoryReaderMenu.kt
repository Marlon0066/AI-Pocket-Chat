package com.situ.aichat.ui.story

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.ui.designsystem.AppActionIcons

/** ⋮ 菜单宽（两张脸同值）。 */
internal val STORY_READER_MENU_WIDTH = 240.dp

/** 字号四档标签（两张脸同序）。 */
internal val storyReaderFontSizeLabels: List<Int> = listOf(
    R.string.story_reader_font_size_small,
    R.string.story_reader_font_size_standard,
    R.string.story_reader_font_size_large,
    R.string.story_reader_font_size_xlarge,
)

/**
 * 阅读器 ⋮ 弹出菜单（故事重构卷二 §4.5）：
 * 移除已退役「阅读动画」开关行，收编「本章小结」入口（任意非直播历史章随时可改）。
 * 菜单结构自上而下：书页 → 本章小结 → 发丝线 → 字号四档（选档不关菜单 = 活预览）。
 */
@Composable
internal fun StoryReaderMenu(
    fontSizeIndex: Int,
    isDark: Boolean,
    contentColor: Color,
    secondaryColor: Color,
    borderColor: Color,
    triggerColor: Color,
    onOpenBookHub: (() -> Unit)?,
    onEditChapterSummary: (() -> Unit)?,
    onSetFontSizeIndex: (Int) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val setExpanded: (Boolean) -> Unit = { expanded = it; onExpandedChange(it) }
    val surface = StoryReaderLayout.menuSurfaceColor(isDark)
    val divider = StoryReaderLayout.menuDividerColor(isDark)
    val accent = StoryReaderLayout.menuAccentColor(isDark)

    Box {
        Surface(
            onClick = { setExpanded(true) },
            shape = CircleShape,
            color = triggerColor,
            border = BorderStroke(0.75.dp, borderColor),
            modifier = Modifier.size(StoryReaderLayout.islandHeight),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.story_reader_menu), tint = contentColor, modifier = Modifier.size(20.dp))
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { setExpanded(false) },
            offset = DpOffset(0.dp, 4.dp),
            shape = RoundedCornerShape(20.dp),
            containerColor = surface,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(0.75.dp, borderColor),
            modifier = Modifier.width(STORY_READER_MENU_WIDTH),
        ) {
            if (onOpenBookHub != null) {
                MenuActionRow(Icons.AutoMirrored.Filled.MenuBook, stringResource(R.string.story_reader_menu_book_hub), contentColor, accent) {
                    setExpanded(false); onOpenBookHub()
                }
            }
            if (onEditChapterSummary != null) {
                MenuActionRow(AppActionIcons.Edit, stringResource(R.string.story_reader_menu_summary), contentColor, accent) {
                    setExpanded(false); onEditChapterSummary()
                }
            }
            if (onOpenBookHub != null || onEditChapterSummary != null) {
                MenuHairline(divider)
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.story_reader_menu_font_size), fontSize = 11.sp, color = secondaryColor)
                Spacer(Modifier.height(6.dp))
                MenuFontSizeTiers(fontSizeIndex, contentColor, secondaryColor, accent, onSetFontSizeIndex)
            }
        }
    }
}

/** 动作行：前导图标 + 15sp 标签，48dp 行高（严守卷二 §4.5 与 a11y 48dp 触达红线）。 */
@Composable
internal fun MenuActionRow(icon: ImageVector, label: String, contentColor: Color, accent: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 15.sp, color = contentColor)
    }
}

/** 发丝分隔线（0.5dp·左右 12dp 内缩）。 */
@Composable
internal fun MenuHairline(color: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .height(0.5.dp)
            .background(color),
    )
}

/** 字号四档（纸面自适应四格·选档不关菜单 = 正文活预览；单选语义 Role.RadioButton）。 */
@Composable
private fun MenuFontSizeTiers(
    selectedIndex: Int,
    contentColor: Color,
    secondaryColor: Color,
    accent: Color,
    onSelect: (Int) -> Unit,
) {
    val labels = storyReaderFontSizeLabels
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(contentColor.copy(alpha = 0.07f))
            .padding(2.dp),
    ) {
        labels.forEachIndexed { index, res ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton) { onSelect(index) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(res),
                    fontSize = 12.sp,
                    maxLines = 1,
                    color = if (selected) accent else secondaryColor,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
