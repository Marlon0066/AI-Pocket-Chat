package com.situ.aichat.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.story.StoryEditableField
import com.situ.aichat.story.globalValueLabel
import com.situ.aichat.ui.components.SettingsSliderRow
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppDialogTone
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTypography
import java.util.Locale
import kotlin.math.roundToInt

/** Claude 缓存保鲜 4 档固定顺序（双脸全局设置共用单源）。 */
internal val STORY_CLAUDE_CACHE_TTL_OPTIONS: List<String> = listOf(
    AppSettings.STORY_CLAUDE_CACHE_TTL_AUTO,
    AppSettings.STORY_CLAUDE_CACHE_TTL_5M,
    AppSettings.STORY_CLAUDE_CACHE_TTL_1H,
    AppSettings.STORY_CLAUDE_CACHE_TTL_OFF,
)

@StringRes
internal fun storyClaudeCacheTtlLabelRes(ttl: String): Int = when (ttl) {
    AppSettings.STORY_CLAUDE_CACHE_TTL_5M -> R.string.story_claude_cache_5m
    AppSettings.STORY_CLAUDE_CACHE_TTL_1H -> R.string.story_claude_cache_1h
    AppSettings.STORY_CLAUDE_CACHE_TTL_OFF -> R.string.story_claude_cache_off
    else -> R.string.story_claude_cache_auto
}

@StringRes
internal fun storyClaudeCacheTtlDescRes(ttl: String): Int = when (ttl) {
    AppSettings.STORY_CLAUDE_CACHE_TTL_5M -> R.string.story_claude_cache_desc_5m
    AppSettings.STORY_CLAUDE_CACHE_TTL_1H -> R.string.story_claude_cache_desc_1h
    AppSettings.STORY_CLAUDE_CACHE_TTL_OFF -> R.string.story_claude_cache_desc_off
    else -> R.string.story_claude_cache_desc_auto
}

/**
 * App 设置「故事创作」子屏（故事重构卷三 §4.3：新增「记忆整理与省流」分组，保留「故事创作」四项与重置默认）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryGlobalSettingsScreen(
    onBack: () -> Unit,
    onOpenField: (String) -> Unit,
    viewModel: StoryGlobalSettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isThinking by viewModel.storyModelIsThinking.collectAsStateWithLifecycle()
    StoryGlobalSettingsContent(
        settings = settings,
        isThinking = isThinking,
        onSetArchiveInterval = viewModel::setArchiveInterval,
        onSetClaudeCacheTtl = viewModel::setClaudeCacheTtl,
        onSetTemperature = viewModel::setTemperature,
        onOpenField = onOpenField,
        onResetDefaults = viewModel::resetToDefaults,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryGlobalSettingsContent(
    settings: AppSettings,
    isThinking: Boolean,
    onSetArchiveInterval: (Int) -> Unit,
    onSetClaudeCacheTtl: (String) -> Unit,
    onSetTemperature: (Double) -> Unit,
    onOpenField: (String) -> Unit,
    onResetDefaults: () -> Unit,
    onBack: () -> Unit,
) {
    var showResetConfirm by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val caption115 = AppTypography.caption.copy(fontSize = 11.5.sp)
    val selectedTtl = settings.storyClaudeCacheTtl.takeIf { it in STORY_CLAUDE_CACHE_TTL_OPTIONS }
        ?: AppSettings.DEFAULT_STORY_CLAUDE_CACHE_TTL

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.story_global_settings_title),
                onBack = onBack,
                lifted = scrollState.value > 0,
            )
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
            SettingsGroupCard(stringResource(R.string.story_global_group_memory_cache)) {
                SettingsSliderRow(
                    label = stringResource(R.string.story_global_archive_interval_label),
                    valueLabel = stringResource(R.string.story_global_archive_interval_value, settings.sanitizedStoryArchiveInterval),
                    value = settings.sanitizedStoryArchiveInterval.toFloat(),
                    valueRange = AppSettings.STORY_ARCHIVE_INTERVAL_MIN.toFloat()..AppSettings.STORY_ARCHIVE_INTERVAL_MAX.toFloat(),
                    steps = 26,
                    onValueChange = { onSetArchiveInterval(it.roundToInt()) },
                )
                Text(
                    stringResource(R.string.story_global_archive_interval_hint),
                    style = caption115,
                    color = AppTheme.colors.text.secondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.story_global_claude_cache_title),
                        style = AppTypography.body,
                        color = AppTheme.colors.text.primary,
                    )
                    Text(
                        stringResource(R.string.story_global_claude_cache_subtitle),
                        style = caption115,
                        color = AppTheme.colors.text.secondary,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppSegmentedControl(
                            options = STORY_CLAUDE_CACHE_TTL_OPTIONS,
                            selected = selectedTtl,
                            onSelect = onSetClaudeCacheTtl,
                            modifier = Modifier.fillMaxWidth(),
                            label = { ttl -> stringResource(storyClaudeCacheTtlLabelRes(ttl)) },
                        )
                    }
                    Text(
                        stringResource(storyClaudeCacheTtlDescRes(selectedTtl)),
                        style = caption115,
                        color = AppTheme.colors.text.secondary,
                    )
                }
            }
            SettingsGroupCard(stringResource(R.string.settings_group_story)) {
                SettingsSliderRow(
                    label = stringResource(R.string.story_temp_label),
                    valueLabel = String.format(Locale.US, "%.1f", settings.sanitizedStoryCreationTemperature),
                    value = settings.sanitizedStoryCreationTemperature.toFloat(),
                    valueRange = 0f..2f,
                    steps = 19,
                    onValueChange = { onSetTemperature((it * 10).roundToInt() / 10.0) },
                )
                if (isThinking) {
                    Text(
                        stringResource(R.string.story_temp_thinking_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = AppTheme.colors.status.onWarning,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    )
                }
                SettingsRow(
                    Icons.Filled.FilterAlt,
                    stringResource(R.string.story_global_row_banned),
                    value = stringResource(globalValueLabel(settings.storyBannedExpressions, hasFactoryDefault = true)),
                    onClick = { onOpenField(StoryEditableField.GLOBAL_BANNED_KEY) },
                )
                SettingsRow(
                    Icons.Filled.GraphicEq,
                    stringResource(R.string.story_global_beats_title),
                    value = stringResource(globalValueLabel(settings.storySceneBeats, hasFactoryDefault = true)),
                    onClick = { onOpenField(StoryEditableField.GLOBAL_SCENE_BEATS_KEY) },
                )
                SettingsRow(
                    Icons.Filled.Insights,
                    stringResource(R.string.story_global_taste_title),
                    value = stringResource(globalValueLabel(settings.storyTasteProfile, hasFactoryDefault = false)),
                    onClick = { onOpenField(StoryEditableField.GLOBAL_TASTE_PROFILE_KEY) },
                )
            }
            Text(
                stringResource(R.string.story_global_settings_footer),
                style = AppTheme.typography.secondary,
                color = AppTheme.colors.text.secondary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
            )
            AppButton(
                onClick = { showResetConfirm = true },
                style = AppButtonStyle.Tonal,
                danger = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.settings_story_reset_defaults))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showResetConfirm) {
        AppDialog(
            onDismissRequest = { showResetConfirm = false },
            title = stringResource(R.string.settings_story_reset_confirm_title),
            body = stringResource(R.string.settings_story_reset_confirm_body),
            confirmText = stringResource(R.string.settings_story_reset_defaults),
            confirmTone = AppDialogTone.Danger,
            onConfirm = {
                showResetConfirm = false
                onResetDefaults()
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { showResetConfirm = false },
        )
    }
}
