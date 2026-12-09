package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.BuildConfig
import com.situ.aichat.R
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliSearchSlot
import com.situ.aichat.ui.liuli.home.LiuliNoResults
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.settings.SettingsOverviewViewModel
import com.situ.aichat.ui.settings.hub.SettingsHubEntry
import com.situ.aichat.ui.settings.hub.SettingsHubGroup
import com.situ.aichat.ui.settings.hub.SettingsHubSnapshot
import com.situ.aichat.ui.settings.hub.filterSettingsHub
import com.situ.aichat.ui.settings.hub.resolvedTrailingValue
import com.situ.aichat.work.BackgroundReliability

private val PAGE_BOTTOM = 24.dp

/**
 * 琉璃 2.0 设置主页（卷二 §4.2）：
 * 与暖陶共用 15 项 [SettingsHubEntry] 目录与行级搜索；语言切换已迁入「外观与语言」，
 * 底部「关于」改居中 48dp 轻入口。
 */
@Composable
fun LiuliSettingsScreen(
    onBack: () -> Unit,
    onOpenEntry: (SettingsHubEntry) -> Unit,
    modifier: Modifier = Modifier,
    overviewViewModel: SettingsOverviewViewModel = hiltViewModel(),
) {
    val snapshot by overviewViewModel.snapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isBatteryExempt by remember { mutableStateOf(BackgroundReliability.isIgnoringBatteryOptimizations(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryExempt = BackgroundReliability.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LiuliSettingsContent(
        snapshot = snapshot,
        isBatteryExempt = isBatteryExempt,
        versionName = BuildConfig.VERSION_NAME,
        onBack = onBack,
        onOpenEntry = onOpenEntry,
        modifier = modifier,
    )
}

@Composable
internal fun LiuliSettingsContent(
    snapshot: SettingsHubSnapshot,
    isBatteryExempt: Boolean,
    versionName: String,
    onBack: () -> Unit,
    onOpenEntry: (SettingsHubEntry) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    var term by rememberSaveable { mutableStateOf("") }
    val haptics = LocalAppHaptics.current
    val bottomInset = PAGE_BOTTOM + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val visibleEntries = remember(snapshot.worldSystemEnabled) {
        if (snapshot.worldSystemEnabled) SettingsHubEntry.entries
        else SettingsHubEntry.entries.filter { it != SettingsHubEntry.WORLD }
    }
    val titles = SettingsHubEntry.entries.associateWith { stringResource(it.titleRes) }
    val subtitles = SettingsHubEntry.entries.associateWith { it.subtitleRes?.let { res -> stringResource(res) } }
    val keywords = SettingsHubEntry.entries.associateWith { stringArrayResource(it.keywordsRes).toList() }
    val searching = term.trim().isNotEmpty()
    val searchHits = if (searching) {
        filterSettingsHub(
            term = term,
            entries = visibleEntries,
            titleOf = { titles[it].orEmpty() },
            subtitleOf = { subtitles[it] },
            keywordsOf = { keywords[it].orEmpty() },
        )
    } else {
        emptyList()
    }

    LiuliPage(
        title = stringResource(R.string.settings_screen_title),
        onBack = onBack,
        collapsed = rememberLargeTitleCollapsed(listState),
        modifier = modifier,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().contentMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(top = LiuliPageGeometry.navRow, bottom = bottomInset),
        ) {
            item(key = "large-title") { LiuliLargeTitle(stringResource(R.string.settings_screen_title)) }
            item(key = "search") {
                LiuliSearchSlot(
                    value = term,
                    onValueChange = { term = it },
                    placeholder = stringResource(R.string.settings_search_hint),
                    clearContentDescription = stringResource(R.string.chat_list_search_clear),
                    modifier = Modifier.padding(
                        start = LiuliPageGeometry.gutter,
                        end = LiuliPageGeometry.gutter,
                        top = LiuliPageGeometry.titleGap,
                        bottom = LiuliPageGeometry.gutter,
                    ),
                )
            }
            item(key = "body") {
                Column(Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter)) {
                    if (searching) {
                        if (searchHits.isEmpty()) {
                            LiuliNoResults(
                                text = stringResource(R.string.settings_search_no_results),
                                clearText = stringResource(R.string.chat_list_search_clear),
                                onClear = { term = "" },
                            )
                        } else {
                            LiuliGroup(header = stringResource(R.string.settings_hub_search_results)) {
                                searchHits.forEachIndexed { idx, hit ->
                                    val (valText, valWarn) = resolvedTrailingValue(hit.entry, snapshot, isBatteryExempt, versionName)
                                    val sub = hit.matchedKeyword?.let {
                                        stringResource(R.string.settings_hub_search_matched, it)
                                    } ?: subtitles[hit.entry]
                                    LiuliNavRow(
                                        title = titles[hit.entry].orEmpty(),
                                        subtitle = sub,
                                        value = valText,
                                        valueWarning = valWarn,
                                        icon = hit.entry.icon,
                                        tileColor = hit.entry.tileTone,
                                        divider = idx > 0,
                                        onClick = { onOpenEntry(hit.entry) },
                                    )
                                }
                            }
                        }
                    } else {
                        // 顶部 2 列双大卡
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max)
                                .padding(bottom = LiuliPageGeometry.groupGap),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SettingsHubEntry.heroEntries.forEach { entry ->
                                val (valText, valWarn) = resolvedTrailingValue(entry, snapshot, isBatteryExempt, versionName)
                                LiuliSettingsHeroCard(
                                    title = titles[entry].orEmpty(),
                                    value = valText.orEmpty(),
                                    icon = entry.icon,
                                    tileTone = entry.tileTone,
                                    valueWarning = valWarn,
                                    onClick = { onOpenEntry(entry) },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                        }

                        // 4 组核心入口（世界总开关关闭时自动收敛 WORLD 行）
                        SettingsHubGroup.entries.forEach { group ->
                            LiuliGroup(header = stringResource(group.titleRes)) {
                                visibleEntries.filter { it.group == group }.forEachIndexed { idx, entry ->
                                    val (valText, valWarn) = resolvedTrailingValue(entry, snapshot, isBatteryExempt, versionName)
                                    LiuliNavRow(
                                        title = titles[entry].orEmpty(),
                                        subtitle = subtitles[entry],
                                        value = valText,
                                        valueWarning = valWarn,
                                        icon = entry.icon,
                                        tileColor = entry.tileTone,
                                        divider = idx > 0,
                                        onClick = { onOpenEntry(entry) },
                                    )
                                }
                            }
                        }

                        // 页脚 1：高级调优与诊断独立卡
                        val adv = SettingsHubEntry.ADVANCED
                        LiuliGroup {
                            LiuliNavRow(
                                title = titles[adv].orEmpty(),
                                subtitle = subtitles[adv],
                                icon = adv.icon,
                                tileColor = adv.tileTone,
                                divider = false,
                                onClick = { onOpenEntry(adv) },
                            )
                        }

                        // 页脚 2：居中「关于」轻入口（48dp 最小触达高）
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button) {
                                    haptics.light()
                                    onOpenEntry(SettingsHubEntry.ABOUT)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_hub_about_footer, versionName),
                                style = AppTypography.secondary,
                                color = AppTheme.colors.text.secondary,
                            )
                        }
                    }
                }
            }
        }
    }
}
