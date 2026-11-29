package com.situ.aichat.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.ui.components.SettingsSection
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppMenu
import com.situ.aichat.ui.designsystem.AppSettingsRow
import com.situ.aichat.ui.designsystem.AppSlider
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.diary.DiaryCharacterChoice
import com.situ.aichat.ui.diary.DiarySettingsState
import com.situ.aichat.ui.diary.DiarySettingsViewModel
import com.situ.aichat.ui.diary.parseHm
import com.situ.aichat.ui.moments.MomentSettingsState
import com.situ.aichat.ui.moments.MomentSettingsViewModel
import kotlin.math.roundToInt

/**
 * 暖陶「日记与朋友圈」二合一设置页（卷二 §4.7）：
 * 上半日记与交换信（退役评论延迟滑杆），下半朋友圈动态（退役评论延迟滑杆与自动点赞开关）。
 */
@Composable
fun DiaryAndMomentSettingsScreen(
    onBack: () -> Unit,
    onOpenWritingRules: () -> Unit,
    diaryViewModel: DiarySettingsViewModel = hiltViewModel(),
    momentViewModel: MomentSettingsViewModel = hiltViewModel(),
) {
    val diaryState by diaryViewModel.state.collectAsStateWithLifecycle()
    val momentState by momentViewModel.state.collectAsStateWithLifecycle()
    DiaryAndMomentSettingsContent(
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
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiaryAndMomentSettingsContent(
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
) {
    var showTimePicker by remember { mutableStateOf(false) }
    val offLabel = stringResource(R.string.moment_settings_off)
    val scrollState = rememberScrollState()
    val lifted by remember { derivedStateOf { scrollState.value > 0 } }

    Scaffold(
        topBar = {
            AppTopBar(title = stringResource(R.string.diary_moment_title), onBack = onBack, lifted = lifted)
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scrollState)
                .contentMaxWidth()
                .padding(vertical = 8.dp),
        ) {
            // 上半：日记与交换信
            SettingsSection(
                title = stringResource(R.string.diary_moment_diary_section),
                footer = stringResource(R.string.diary_settings_autogen_footer),
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.diary_settings_autogen_label),
                    checked = diaryState.autoGenerateEnabled,
                    onCheckedChange = onSetDiaryAutoGenerate,
                )
                if (diaryState.autoGenerateEnabled) {
                    AppSettingsRow(
                        title = stringResource(R.string.diary_settings_autogen_time),
                        value = diaryState.autoGenerateTime,
                        showChevron = true,
                        onClick = { showTimePicker = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingsSwitchRow(
                        title = stringResource(R.string.diary_settings_auto_publish_label),
                        subtitle = stringResource(R.string.diary_settings_auto_publish_footer),
                        checked = diaryState.autoPublishEnabled,
                        onCheckedChange = onSetDiaryAutoPublish,
                    )
                }
                WarmExchangePartnerRow(
                    partnerUuid = diaryState.exchangePartnerUuid,
                    characters = diaryState.characters,
                    onSelect = onSetExchangePartner,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.diary_settings_comment_label),
                    checked = diaryState.commentEnabled,
                    onCheckedChange = onSetDiaryCommentEnabled,
                )
                if (diaryState.commentEnabled) {
                    WarmDiaryCharacterList(diaryState.characters, onToggleDiaryCharacter)
                }
                AppSettingsRow(
                    title = stringResource(R.string.diary_settings_rules_entry),
                    showChevron = true,
                    onClick = onOpenWritingRules,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 下半：朋友圈动态（无延迟滑杆与自动点赞开关）
            SettingsSection(
                title = stringResource(R.string.diary_moment_moments_section),
                footer = stringResource(R.string.diary_moment_pacing_footer),
            ) {
                WarmMomentSliderRow(
                    label = stringResource(R.string.moment_settings_auto_post),
                    valueLabel = if (momentState.autoPostFrequency == 0) {
                        offLabel
                    } else {
                        stringResource(R.string.moment_settings_posts_unit, momentState.autoPostFrequency)
                    },
                    value = momentState.autoPostFrequency,
                    range = 0f..5f,
                    steps = 4,
                    onChange = onSetMomentAutoPost,
                )
                WarmMomentSliderRow(
                    label = stringResource(R.string.moment_settings_auto_comment),
                    valueLabel = if (momentState.autoCommentFrequency == 0) {
                        offLabel
                    } else {
                        stringResource(R.string.moment_settings_comments_unit, momentState.autoCommentFrequency)
                    },
                    value = momentState.autoCommentFrequency,
                    range = 0f..3f,
                    steps = 2,
                    onChange = onSetMomentAutoComment,
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showTimePicker) {
        val parsed = remember(diaryState.autoGenerateTime) { parseHm(diaryState.autoGenerateTime) }
        val pickerState = rememberTimePickerState(initialHour = parsed.first, initialMinute = parsed.second, is24Hour = true)
        AppDialog(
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

@Composable
private fun WarmExchangePartnerRow(
    partnerUuid: String,
    characters: List<DiaryCharacterChoice>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val autoLabel = stringResource(R.string.diary_settings_exchange_auto)
    val currentLabel = characters.firstOrNull { it.uuid == partnerUuid }?.name ?: autoLabel
    Column {
        AppSettingsRow(
            title = stringResource(R.string.diary_settings_exchange_partner),
            value = currentLabel,
            showChevron = true,
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        )
        AppMenu(expanded = expanded, onDismiss = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(autoLabel) },
                onClick = { onSelect(""); expanded = false },
                trailingIcon = {
                    if (partnerUuid.isEmpty() || characters.none { it.uuid == partnerUuid }) {
                        Icon(AppActionIcons.Check, contentDescription = null, tint = AppTheme.colors.accent.text)
                    }
                },
            )
            characters.forEach { ch ->
                DropdownMenuItem(
                    text = { Text(ch.name) },
                    onClick = { onSelect(ch.uuid); expanded = false },
                    trailingIcon = {
                        if (ch.uuid == partnerUuid) {
                            Icon(AppActionIcons.Check, contentDescription = null, tint = AppTheme.colors.accent.text)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun WarmDiaryCharacterList(characters: List<DiaryCharacterChoice>, onToggle: (String) -> Unit) {
    Text(
        stringResource(R.string.diary_settings_comment_chars),
        style = AppTheme.typography.label,
        color = AppTheme.colors.text.secondary,
        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
    )
    if (characters.isEmpty()) {
        Text(
            stringResource(R.string.diary_settings_comment_chars_all),
            style = AppTheme.typography.secondary,
            color = AppTheme.colors.text.secondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
    } else {
        characters.forEach { ch ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onToggle(ch.uuid) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ch.name, modifier = Modifier.weight(1f), style = AppTheme.typography.body)
                if (ch.selected) Icon(AppActionIcons.Check, contentDescription = null, tint = AppTheme.colors.accent.text)
            }
        }
    }
}

@Composable
private fun WarmMomentSliderRow(
    label: String,
    valueLabel: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Int) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = AppTheme.typography.settingsRowTitle, color = AppTheme.colors.text.primary)
            Text(valueLabel, style = AppTheme.typography.settingsRowValue, color = AppTheme.colors.text.secondary)
        }
        AppSlider(value = value.toFloat(), onValueChange = { onChange(it.roundToInt()) }, valueRange = range, steps = steps)
    }
}
