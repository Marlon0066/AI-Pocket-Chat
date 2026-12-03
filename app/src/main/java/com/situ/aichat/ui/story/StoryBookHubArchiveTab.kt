package com.situ.aichat.ui.story

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.story.StoryArchiveStatusSummary
import com.situ.aichat.story.StoryEditableField
import com.situ.aichat.story.StoryMasterArchiveParser
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppLoadingRing
import com.situ.aichat.ui.designsystem.AppLoadingRingSize
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface
import com.situ.aichat.ui.settings.storyClaudeCacheTtlLabelRes

private val ARCHIVE_INTERVAL_PRESETS = listOf(5, 10, 15, 20, 30)

/** 本书整理周期单选选项序：跟随全局（null）→ 非常规当前值（如有）→ 5/10/15/20/30。 */
internal fun bookArchiveIntervalOptions(currentOverride: Int?): List<Int?> = buildList {
    add(null)
    if (currentOverride != null && currentOverride !in ARCHIVE_INTERVAL_PRESETS) add(currentOverride)
    addAll(ARCHIVE_INTERVAL_PRESETS)
}

/**
 * 剧组手账 Tab 1「故事总档」（卷三 §4.1 · 双脸共用四件套：状态整理条 / 4 段总档卡 / 透明省流舱 / 单书周期覆写）。
 */
internal fun LazyListScope.storyHubArchiveItems(
    story: StoryEntity,
    globalArchiveInterval: Int,
    claudeCacheTtl: String,
    embeddedChapterCount: Int,
    consolidating: Boolean,
    isGenerating: Boolean,
    onOpenField: (StoryEditableField) -> Unit,
    onConsolidate: () -> Unit,
    onSetIntervalOverride: (Int?) -> Unit,
    cardSurface: @Composable () -> Modifier = { Modifier.appCardSurface() },
    consolidateButton: @Composable (enabled: Boolean, consolidating: Boolean, onClick: () -> Unit) -> Unit =
        { enabled, busy, onClick -> WarmConsolidateButton(enabled, busy, onClick) },
    intervalCard: @Composable (currentLabel: String, onClick: () -> Unit) -> Unit =
        { label, onClick -> WarmBookIntervalCard(label, onClick) },
    intervalDialog: @Composable (Int?, Int, List<Int?>, (Int?) -> Unit, () -> Unit) -> Unit =
        { cur, global, options, onSelect, onDismiss -> WarmBookIntervalDialog(cur, global, options, onSelect, onDismiss) },
) {
    val latest = story.cachedLatestChapterNumber?.takeIf { story.cachedChapterCount > 0 } ?: 0
    val summary = StoryMasterArchiveParser.summarize(latest, story.lastArchiveChapter, story.archiveIntervalOverride, globalArchiveInterval)
    item(key = "archive_banner") {
        MasterArchiveBannerCard(summary, consolidating, isGenerating, onConsolidate, cardSurface(), consolidateButton)
    }
    item(key = "archive_master_content") {
        MasterArchiveContentCard(story.storyMasterArchive, { onOpenField(StoryEditableField.MASTER_ARCHIVE) }, cardSurface())
    }
    item(key = "archive_hot_window_vector") {
        HotWindowAndVectorCard(summary, embeddedChapterCount, claudeCacheTtl, cardSurface())
    }
    item(key = "archive_book_interval") {
        BookArchiveIntervalCard(story.archiveIntervalOverride, globalArchiveInterval, onSetIntervalOverride, intervalCard, intervalDialog)
    }
}

@Composable
private fun MasterArchiveBannerCard(
    summary: StoryArchiveStatusSummary,
    consolidating: Boolean,
    isGenerating: Boolean,
    onConsolidate: () -> Unit,
    surface: Modifier,
    consolidateButton: @Composable (Boolean, Boolean, () -> Unit) -> Unit,
) {
    val c = AppTheme.colors
    val primary = if (summary.lastArchiveChapter > 0) {
        stringResource(R.string.story_master_archive_synced, summary.lastArchiveChapter)
    } else {
        stringResource(R.string.story_master_archive_first_cycle)
    }
    val secondary = when {
        summary.latestChapter == 0 -> stringResource(R.string.story_master_archive_wait_first)
        summary.chaptersUntilNextAuto > 0 -> stringResource(R.string.story_master_archive_countdown, summary.chaptersUntilNextAuto, summary.effectiveInterval)
        else -> stringResource(R.string.story_master_archive_due, summary.effectiveInterval)
    }
    Row(
        modifier = Modifier.fillMaxWidth().then(surface).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(primary, style = AppTypography.body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.text.primary)
            Text(secondary, style = AppTypography.caption.copy(fontSize = 11.5.sp), color = c.text.secondary, modifier = Modifier.padding(top = 2.dp))
        }
        // 双脸按钮基元（AppButton / LiuliButton）内部已自带 haptics.light()，此处不再重复触发触觉。
        consolidateButton(summary.canManualConsolidate && !isGenerating, consolidating, onConsolidate)
    }
}

@Composable
private fun WarmConsolidateButton(enabled: Boolean, consolidating: Boolean, onClick: () -> Unit) {
    AppButton(
        onClick = onClick,
        enabled = enabled && !consolidating,
        style = AppButtonStyle.Tonal,
        modifier = Modifier.defaultMinSize(minWidth = 84.dp, minHeight = 48.dp),
    ) {
        if (consolidating) {
            AppLoadingRing(size = AppLoadingRingSize.Small)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.story_master_archive_running))
        } else {
            Text(stringResource(R.string.story_master_archive_action))
        }
    }
}

@Composable
private fun MasterArchiveContentCard(rawArchive: String?, onClick: () -> Unit, surface: Modifier) {
    val c = AppTheme.colors
    val sections = remember(rawArchive) { StoryMasterArchiveParser.parseSections(rawArchive) }
    Column(
        modifier = Modifier.fillMaxWidth().then(surface).clickable(onClick = onClick).heightIn(min = 88.dp).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.story_field_master_archive_name), style = AppTypography.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = c.text.primary, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.story_master_archive_edit_hint), style = AppTypography.caption.copy(fontSize = 11.5.sp), color = c.accent.text)
            Icon(AppActionIcons.ChevronRight, contentDescription = null, tint = c.text.tertiary, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (sections.isEmpty()) {
                Text(stringResource(R.string.story_master_archive_empty), style = AppTypography.secondary.copy(fontSize = 12.5.sp), color = c.text.secondary)
            } else {
                sections.forEach { sec ->
                    Column {
                        if (sec.title.isNotEmpty()) {
                            Text(sec.title, style = AppTypography.caption.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = c.accent.text, modifier = Modifier.padding(bottom = 3.dp))
                        }
                        if (sec.body.isNotEmpty()) {
                            Text(sec.body, style = AppTypography.secondary.copy(fontSize = 12.5.sp), color = c.text.secondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HotWindowAndVectorCard(
    summary: StoryArchiveStatusSummary,
    embeddedChapterCount: Int,
    claudeCacheTtl: String,
    surface: Modifier,
) {
    val c = AppTheme.colors
    val windowValue = when {
        summary.latestChapter == 0 -> stringResource(R.string.story_cache_window_empty)
        summary.hotWindowStartChapter >= summary.latestChapter -> stringResource(R.string.story_cache_window_single, summary.latestChapter)
        else -> stringResource(R.string.story_cache_window_range, summary.hotWindowStartChapter, summary.latestChapter)
    }
    Column(
        modifier = Modifier.fillMaxWidth().then(surface).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.story_cache_card_title), style = AppTypography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = c.text.primary, modifier = Modifier.weight(1f))
            HubTagChip(stringResource(R.string.story_cache_card_badge), highlighted = true)
        }
        CacheMetricRow(stringResource(R.string.story_cache_label_window), windowValue)
        CacheMetricRow(stringResource(R.string.story_cache_label_vectors), stringResource(R.string.story_cache_vectors_value, embeddedChapterCount, summary.latestChapter))
        CacheMetricRow(stringResource(R.string.story_cache_label_policy), stringResource(R.string.story_cache_policy_value, stringResource(storyClaudeCacheTtlLabelRes(claudeCacheTtl))))
    }
}

@Composable
private fun CacheMetricRow(label: String, value: String) {
    val c = AppTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = AppTypography.secondary.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = c.text.primary)
        Text(value, style = AppTypography.secondary.copy(fontSize = 12.sp), color = c.text.secondary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun BookArchiveIntervalCard(
    currentOverride: Int?,
    globalInterval: Int,
    onSetIntervalOverride: (Int?) -> Unit,
    intervalCard: @Composable (String, () -> Unit) -> Unit,
    intervalDialog: @Composable (Int?, Int, List<Int?>, (Int?) -> Unit, () -> Unit) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    val label = currentOverride?.let { stringResource(R.string.story_global_archive_interval_value, it) }
        ?: stringResource(R.string.story_book_archive_interval_follow, globalInterval)
    intervalCard(label) { showDialog = true }
    if (showDialog) {
        intervalDialog(currentOverride, globalInterval, bookArchiveIntervalOptions(currentOverride), { onSetIntervalOverride(it); showDialog = false }, { showDialog = false })
    }
}

@Composable
private fun WarmBookIntervalCard(currentLabel: String, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth().appCardSurface()) {
        NavRow(stringResource(R.string.story_book_archive_interval_title), currentLabel, onClick = onClick)
    }

@Composable
private fun WarmBookIntervalDialog(
    currentOverride: Int?,
    globalInterval: Int,
    options: List<Int?>,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.story_book_archive_interval_title),
        dismissText = stringResource(R.string.action_cancel),
        onDismiss = onDismiss,
        content = {
            Column {
                options.forEach { opt ->
                    val label = opt?.let { stringResource(R.string.story_global_archive_interval_value, it) }
                        ?: stringResource(R.string.story_book_archive_interval_follow, globalInterval)
                    ChoiceOptionRow(label, selected = opt == currentOverride) { onSelect(opt) }
                }
            }
        },
    )
}
