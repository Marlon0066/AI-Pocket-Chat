package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliInfoNote
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed

/** 琉璃 2.0「高级调优与诊断」页（自绘 AppSettingsIcons.*，0 处 Icons.Filled.*；上下文日志与深层记忆已迁至「状态与日志」）。 */
@Composable
fun LiuliAdvancedSettingsScreen(
    onBack: () -> Unit,
    onOpenPromptModules: () -> Unit,
    onOpenMemoryPrompts: () -> Unit,
    onOpenContentFilter: () -> Unit,
    onOpenPerfCollect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiuliAdvancedSettingsContent(
        onBack = onBack,
        onOpenPromptModules = onOpenPromptModules,
        onOpenMemoryPrompts = onOpenMemoryPrompts,
        onOpenContentFilter = onOpenContentFilter,
        onOpenPerfCollect = onOpenPerfCollect,
        modifier = modifier,
    )
}

@Composable
internal fun LiuliAdvancedSettingsContent(
    onBack: () -> Unit,
    onOpenPromptModules: () -> Unit,
    onOpenMemoryPrompts: () -> Unit,
    onOpenContentFilter: () -> Unit,
    onOpenPerfCollect: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val title = stringResource(R.string.settings_hub_advanced)
    val bottomInset = LiuliPageGeometry.pageBottom +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LiuliPage(
        title = title,
        onBack = onBack,
        collapsed = rememberLargeTitleCollapsed(listState),
        modifier = modifier,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().contentMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(top = LiuliPageGeometry.navRow, bottom = bottomInset),
        ) {
            item(key = "large-title") { LiuliLargeTitle(title) }
            item(key = "body") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LiuliPageGeometry.gutter, vertical = LiuliPageGeometry.titleGap),
                ) {
                    LiuliInfoNote(
                        text = stringResource(R.string.settings_adv_info),
                        modifier = Modifier.padding(bottom = 16.dp),
                    )

                    LiuliGroup(header = stringResource(R.string.settings_adv_group_prompts)) {
                        LiuliNavRow(
                            title = stringResource(R.string.pm_title),
                            subtitle = stringResource(R.string.settings_adv_prompt_modules_sub),
                            onClick = onOpenPromptModules,
                            icon = AppSettingsIcons.Extension,
                            tileColor = LiuliTileTone.Lilac,
                            divider = false,
                        )
                        LiuliNavRow(
                            title = stringResource(R.string.settings_adv_memory_prompts_title),
                            subtitle = stringResource(R.string.settings_adv_memory_prompts_sub),
                            onClick = onOpenMemoryPrompts,
                            icon = AppSettingsIcons.EditNote,
                            tileColor = LiuliTileTone.Lilac,
                        )
                    }

                    LiuliGroup(header = stringResource(R.string.settings_adv_group_reply)) {
                        LiuliNavRow(
                            title = stringResource(R.string.content_filter_title),
                            subtitle = stringResource(R.string.settings_adv_content_filter_sub),
                            onClick = onOpenContentFilter,
                            icon = AppSettingsIcons.FilterFunnel,
                            tileColor = LiuliTileTone.Sky,
                            divider = false,
                        )
                    }

                    LiuliGroup(header = stringResource(R.string.settings_adv_group_diagnostics)) {
                        LiuliNavRow(
                            title = stringResource(R.string.perf_title),
                            subtitle = stringResource(R.string.settings_adv_perf_sub),
                            onClick = onOpenPerfCollect,
                            icon = AppSettingsIcons.SpeedGauge,
                            tileColor = LiuliTileTone.Mint,
                            divider = false,
                        )
                    }
                }
            }
        }
    }
}
