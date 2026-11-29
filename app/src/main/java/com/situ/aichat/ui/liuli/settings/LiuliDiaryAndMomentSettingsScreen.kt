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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.diary.DiarySettingsState
import com.situ.aichat.ui.diary.DiarySettingsViewModel
import com.situ.aichat.ui.diary.parseHm
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliMenuEntry
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliMenuRow
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import com.situ.aichat.ui.liuli.page.LiuliSliderRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.liuli.page.LiuliValueRow
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.moments.MomentSettingsState
import com.situ.aichat.ui.moments.MomentSettingsViewModel
import kotlin.math.roundToInt

private const val CHECK_MARK = "✓"
private val CAPTION_PAD_V = 10.dp

/** 琉璃版「日记与朋友圈」二合一设置页（卷二 §4.7）。 */
@Composable
fun LiuliDiaryAndMomentSettingsScreen(
    onBack: () -> Unit,
    onOpenWritingRules: () -> Unit,
    modifier: Modifier = Modifier,
    diaryViewModel: DiarySettingsViewModel = hiltViewModel(),
    momentViewModel: MomentSettingsViewModel = hiltViewModel(),
) {
    val diaryState by diaryViewModel.state.collectAsStateWithLifecycle()
    val momentState by momentViewModel.state.collectAsStateWithLifecycle()
    LiuliDiaryAndMomentSettingsContent(
        diaryState = diaryState,
        momentState = momentState,
        onSetDiaryAutoGenerate = diaryViewModel::setAutoGenerateEnabled,
        onSetDiaryAutoTime = diaryViewModel::setAutoGenerateTime,
        onSetDiaryAutoPublish = diaryViewModel::setAutoPublishEnabled,
        onSetExchangePartner = diaryViewModel::setExchangePartner,
        onSetDiaryCommentEnabled = diaryViewModel::setCommentEnabled,
        onToggleDiaryCharacter = diaryViewModel::toggleCharacter,
        onOpenWritingRules = onOpenWritingRules,
        onSetMomentAutoPost = momentViewModel::setAutoPostFrequency,
        onSetMomentAutoComment = momentViewModel::setAutoCommentFrequency,
        onBack = onBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliDiaryAndMomentSettingsContent(
    diaryState: DiarySettingsState,
    momentState: MomentSettingsState,
    onSetDiaryAutoGenerate: (Boolean) -> Unit,
    onSetDiaryAutoTime: (String) -> Unit,
    onSetDiaryAutoPublish: (Boolean) -> Unit,
    onSetExchangePartner: (String) -> Unit,
    onSetDiaryCommentEnabled: (Boolean) -> Unit,
    onToggleDiaryCharacter: (String) -> Unit,
    onOpenWritingRules: () -> Unit,
    onSetMomentAutoPost: (Int) -> Unit,
    onSetMomentAutoComment: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val title = stringResource(R.string.diary_moment_title)
    val offLabel = stringResource(R.string.moment_settings_off)
    var showTimePicker by remember { mutableStateOf(false) }
    var partnerMenuOpen by remember { mutableStateOf(false) }
    val bottomInset = LiuliPageGeometry.pageBottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LiuliPage(title = title, onBack = onBack, collapsed = rememberLargeTitleCollapsed(listState), modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().contentMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(top = LiuliPageGeometry.navRow, bottom = bottomInset),
        ) {
            item(key = "large-title") { LiuliLargeTitle(title) }
            item(key = "groups") {
                Column(Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter, vertical = LiuliPageGeometry.titleGap)) {
                    // 上半：日记与交换信
                    LiuliGroup(
                        header = stringResource(R.string.diary_moment_diary_section),
                        footer = stringResource(R.string.diary_settings_autogen_footer),
                    ) {
                        LiuliToggleRow(
                            title = stringResource(R.string.diary_settings_autogen_label),
                            checked = diaryState.autoGenerateEnabled,
                            onCheckedChange = onSetDiaryAutoGenerate,
                            divider = false,
                        )
                        if (diaryState.autoGenerateEnabled) {
                            LiuliValueRow(
                                title = stringResource(R.string.diary_settings_autogen_time),
                                value = diaryState.autoGenerateTime,
                                onClick = { showTimePicker = true },
                            )
                            LiuliToggleRow(
                                title = stringResource(R.string.diary_settings_auto_publish_label),
                                subtitle = stringResource(R.string.diary_settings_auto_publish_footer),
                                checked = diaryState.autoPublishEnabled,
                                onCheckedChange = onSetDiaryAutoPublish,
                            )
                        }
                        val autoLabel = stringResource(R.string.diary_settings_exchange_auto)
                        val autoSelected = diaryState.exchangePartnerUuid.isEmpty() ||
                            diaryState.characters.none { it.uuid == diaryState.exchangePartnerUuid }
                        LiuliMenuRow(
                            title = stringResource(R.string.diary_settings_exchange_partner),
                            value = diaryState.characters.firstOrNull { it.uuid == diaryState.exchangePartnerUuid }?.name ?: autoLabel,
                            options = buildList {
                                add(LiuliMenuEntry(text = autoLabel, selected = autoSelected, onClick = { onSetExchangePartner("") }))
                                diaryState.characters.forEach { ch ->
                                    add(
                                        LiuliMenuEntry(
                                            text = ch.name,
                                            selected = ch.uuid == diaryState.exchangePartnerUuid,
                                            onClick = { onSetExchangePartner(ch.uuid) },
                                        ),
                                    )
                                }
                            },
                            expanded = partnerMenuOpen,
                            onExpandedChange = { partnerMenuOpen = it },
                        )
                        LiuliToggleRow(
                            title = stringResource(R.string.diary_settings_comment_label),
                            checked = diaryState.commentEnabled,
                            onCheckedChange = onSetDiaryCommentEnabled,
                        )
                        if (diaryState.commentEnabled) {
                            if (diaryState.characters.isEmpty()) {
                                LiuliValueRow(
                                    title = stringResource(R.string.diary_settings_comment_chars),
                                    value = stringResource(R.string.diary_settings_comment_chars_all),
                                )
                            } else {
                                LiuliRowBase(verticalPadding = CAPTION_PAD_V) {
                                    Text(
                                        stringResource(R.string.diary_settings_comment_chars),
                                        style = AppTypography.secondary,
                                        color = AppTheme.colors.text.secondary,
                                    )
                                }
                                diaryState.characters.forEach { ch ->
                                    LiuliValueRow(
                                        title = ch.name,
                                        value = if (ch.selected) CHECK_MARK else "",
                                        onClick = { onToggleDiaryCharacter(ch.uuid) },
                                    )
                                }
                            }
                        }
                        LiuliNavRow(
                            title = stringResource(R.string.diary_settings_rules_entry),
                            onClick = onOpenWritingRules,
                        )
                    }

                    // 下半：朋友圈动态（无延迟滑杆与自动点赞开关）
                    LiuliGroup(
                        header = stringResource(R.string.diary_moment_moments_section),
                        footer = stringResource(R.string.diary_moment_pacing_footer),
                    ) {
                        LiuliSliderRow(
                            title = stringResource(R.string.moment_settings_auto_post),
                            valueLabel = if (momentState.autoPostFrequency == 0) {
                                offLabel
                            } else {
                                stringResource(R.string.moment_settings_posts_unit, momentState.autoPostFrequency)
                            },
                            value = momentState.autoPostFrequency.toFloat(),
                            valueRange = 0f..5f,
                            steps = 4,
                            divider = false,
                            onValueChange = { onSetMomentAutoPost(it.roundToInt()) },
                        )
                        LiuliSliderRow(
                            title = stringResource(R.string.moment_settings_auto_comment),
                            valueLabel = if (momentState.autoCommentFrequency == 0) {
                                offLabel
                            } else {
                                stringResource(R.string.moment_settings_comments_unit, momentState.autoCommentFrequency)
                            },
                            value = momentState.autoCommentFrequency.toFloat(),
                            valueRange = 0f..3f,
                            steps = 2,
                            onValueChange = { onSetMomentAutoComment(it.roundToInt()) },
                        )
                    }
                }
            }
        }
    }

    if (showTimePicker) {
        val parsed = remember(diaryState.autoGenerateTime) { parseHm(diaryState.autoGenerateTime) }
        val pickerState = rememberTimePickerState(initialHour = parsed.first, initialMinute = parsed.second, is24Hour = true)
        LiuliDialog(
            onDismissRequest = { showTimePicker = false },
            title = null,
            confirmText = stringResource(R.string.action_confirm),
            onConfirm = {
                onSetDiaryAutoTime("%02d:%02d".format(pickerState.hour, pickerState.minute))
                showTimePicker = false
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { showTimePicker = false },
            content = { TimePicker(state = pickerState) },
        )
    }
}
