package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.story.StoryEditableField
import com.situ.aichat.story.StoryGlobalCraftValues
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliSegmented
import com.situ.aichat.ui.liuli.designsystem.LiuliSegmentedStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliSpinner
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliRadioRow
import com.situ.aichat.ui.liuli.page.LiuliValueRow
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.story.StoryBookHubEffects
import com.situ.aichat.ui.story.StoryHubBookHeader
import com.situ.aichat.ui.story.StoryHubSettingsCallbacks
import com.situ.aichat.ui.story.StorySettingsDraft
import com.situ.aichat.ui.story.StorySettingsViewModel
import com.situ.aichat.ui.story.rememberStoryHubClose
import com.situ.aichat.ui.story.storyHubArchiveItems
import com.situ.aichat.ui.story.storyHubGlobals
import com.situ.aichat.ui.story.storyHubSettingsCallbacks
import com.situ.aichat.ui.story.storyHubTabLabelRes
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.launch

internal val HUB_ITEM_GAP = 10.dp

/** 剧组手账要画的数据（无 VM 页入参·测试直接造）。 */
@Immutable
internal data class LiuliHubData(
    val story: StoryEntity?,
    val draft: StorySettingsDraft?,
    val roles: List<StoryCharacterRoleEntity>,
    val globals: StoryGlobalCraftValues,
    val hasWorldBooks: Boolean,
    val templateCount: Int,
    val consolidating: Boolean = false,
    val isGenerating: Boolean = false,
    val embeddedChapterCount: Int = 0,
    val globalArchiveInterval: Int = AppSettings.DEFAULT_STORY_ARCHIVE_INTERVAL,
    val claudeCacheTtl: String = AppSettings.DEFAULT_STORY_CLAUDE_CACHE_TTL,
)

/**
 * 琉璃随身剧组手账 / 书页（故事重构卷三 §4.1）：与暖陶共用 VM 与 Tab 1 四件套，切换条与卡片走琉璃材质。
 */
@Composable
internal fun LiuliStoryBookHubScreen(
    onBack: () -> Unit,
    onStoryGone: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onOpenField: (String) -> Unit,
    onOpenGlobalSettings: () -> Unit,
    viewModel: StorySettingsViewModel = hiltViewModel(),
) {
    val story by viewModel.story.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val roles by viewModel.roles.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val hasWorldBooks by viewModel.hasWorldBooks.collectAsStateWithLifecycle()
    val hasCreationConfig by viewModel.hasCreationConfig.collectAsStateWithLifecycle()
    val templateCount by viewModel.userTemplateCount.collectAsStateWithLifecycle()
    val embeddedChapterCount by viewModel.embeddedChapterCount.collectAsStateWithLifecycle()
    val consolidating by viewModel.consolidating.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    StoryBookHubEffects(viewModel, story, onStoryGone)
    val close = rememberStoryHubClose(viewModel, scope, onBack)
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    LiuliStoryBookHubPage(
        data = LiuliHubData(
            story = story,
            draft = draft,
            roles = roles,
            globals = storyHubGlobals(settings),
            hasWorldBooks = hasWorldBooks,
            templateCount = templateCount,
            consolidating = consolidating,
            isGenerating = isGenerating,
            embeddedChapterCount = embeddedChapterCount,
            globalArchiveInterval = settings.sanitizedStoryArchiveInterval,
            claudeCacheTtl = settings.storyClaudeCacheTtl,
        ),
        tabIndex = tabIndex,
        onTabChange = { tabIndex = it },
        onClose = close,
        onContinue = { scope.launch { viewModel.latestChapterId()?.let(onOpenChapter) } },
        onOpenField = { field -> onOpenField(field.key) },
        onConsolidate = { scope.launch { viewModel.consolidateMasterArchive() } },
        onSetIntervalOverride = viewModel::setArchiveIntervalOverride,
        settingsCallbacks = storyHubSettingsCallbacks(viewModel, scope, hasCreationConfig, onOpenField, onOpenGlobalSettings, onBack),
        listState = rememberLazyListState(),
    )

    error?.let { LiuliStoryAlert(stringResource(R.string.story_settings_save_failed), it, viewModel::dismissError) }
}

/** 无 VM 的剧组手账页（测试直接驱动它）。 */
@Composable
internal fun LiuliStoryBookHubPage(
    data: LiuliHubData,
    tabIndex: Int,
    onTabChange: (Int) -> Unit,
    onClose: () -> Unit,
    onContinue: () -> Unit,
    onOpenField: (StoryEditableField) -> Unit,
    onConsolidate: () -> Unit,
    onSetIntervalOverride: (Int?) -> Unit,
    settingsCallbacks: StoryHubSettingsCallbacks,
    listState: LazyListState,
) {
    val title = stringResource(R.string.story_hub_title)
    val scrolledPast = rememberLargeTitleCollapsed(listState)
    val collapsed = scrolledPast && data.story != null
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gutter = LiuliPageGeometry.gutter
    val tabLabel: @Composable (Int) -> String = { stringResource(storyHubTabLabelRes(it)) }
    LiuliPage(
        title, onBack = onClose, collapsed = collapsed,
        subBar = { LiuliSegmented(listOf(0, 1), tabIndex, tabLabel, onTabChange, style = LiuliSegmentedStyle.Glass, role = Role.Tab) },
    ) {
        val s = data.story ?: return@LiuliPage
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().contentMaxWidth(),
            contentPadding = PaddingValues(gutter, LiuliPageGeometry.navRow, gutter, navBarBottom + LiuliPageGeometry.pageBottom),
            verticalArrangement = Arrangement.spacedBy(HUB_ITEM_GAP),
        ) {
            item(key = "hub-header") {
                StoryHubBookHeader(s, Modifier.fillMaxWidth().padding(top = LiuliPageGeometry.titleTop)) {
                    LiuliButton(onClick = onContinue, style = LiuliButtonStyle.Prominent) { Text(stringResource(R.string.story_hub_continue)) }
                }
            }
            item(key = "hub-tabs") {
                LiuliSegmented(listOf(0, 1), tabIndex, tabLabel, onTabChange, Modifier.fillMaxWidth(), style = LiuliSegmentedStyle.Paper, role = Role.Tab)
            }
            if (tabIndex == 0) {
                storyHubArchiveItems(
                    story = s,
                    globalArchiveInterval = data.globalArchiveInterval,
                    claudeCacheTtl = data.claudeCacheTtl,
                    embeddedChapterCount = data.embeddedChapterCount,
                    consolidating = data.consolidating,
                    isGenerating = data.isGenerating,
                    onOpenField = onOpenField,
                    onConsolidate = onConsolidate,
                    onSetIntervalOverride = onSetIntervalOverride,
                    cardSurface = { Modifier.liuliStoryCard(LocalIsDarkTheme.current) },
                    consolidateButton = { enabled, busy, onClick -> LiuliConsolidateButton(enabled, busy, onClick) },
                    intervalCard = { label, onClick -> LiuliBookIntervalCard(label, onClick) },
                    intervalDialog = { cur, global, options, onSelect, onDismiss ->
                        LiuliBookIntervalDialog(cur, global, options, onSelect, onDismiss)
                    },
                )
            } else {
                data.draft?.let { d ->
                    liuliStoryHubSettingsItems(s, d, data.roles, data.globals, data.hasWorldBooks, data.templateCount, settingsCallbacks)
                }
            }
        }
    }
}

@Composable
private fun LiuliConsolidateButton(enabled: Boolean, consolidating: Boolean, onClick: () -> Unit) {
    LiuliButton(
        onClick = onClick,
        enabled = enabled && !consolidating,
        style = LiuliButtonStyle.Glass,
        modifier = Modifier.defaultMinSize(minWidth = 84.dp, minHeight = 48.dp),
    ) {
        if (consolidating) {
            LiuliSpinner(size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.story_master_archive_running))
        } else {
            Text(stringResource(R.string.story_master_archive_action))
        }
    }
}

@Composable
private fun LiuliBookIntervalCard(currentLabel: String, onClick: () -> Unit) {
    LiuliGroup {
        LiuliValueRow(
            title = stringResource(R.string.story_book_archive_interval_title),
            value = currentLabel,
            onClick = onClick,
            divider = false,
        )
    }
}

@Composable
private fun LiuliBookIntervalDialog(
    currentOverride: Int?,
    globalInterval: Int,
    options: List<Int?>,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    LiuliDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.story_book_archive_interval_title),
        dismissText = stringResource(R.string.action_cancel),
        onDismiss = onDismiss,
        content = {
            Column {
                options.forEachIndexed { idx, option ->
                    val label = option?.let { stringResource(R.string.story_global_archive_interval_value, it) }
                        ?: stringResource(R.string.story_book_archive_interval_follow, globalInterval)
                    LiuliRadioRow(
                        title = label,
                        selected = option == currentOverride,
                        onSelect = { onSelect(option) },
                        divider = idx > 0,
                        notifyWhenSelected = true,
                    )
                }
            }
        },
    )
}
