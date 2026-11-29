package com.situ.aichat.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.SettingsSection
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppTextArea
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTypography

private val NARRATIVE_OPTIONS = listOf("plain", "normal", "detailed", "custom")
private val CARD_SHAPE = RoundedCornerShape(14.dp)
private val THEATER_TOP = Color(0xFF241D1B)
private val THEATER_BOTTOM = Color(0xFF120F0E)

/**
 * 线下见面设置页（暖陶·卷二 §4.7）：
 * 叙事风格升级 4 档分段（保留自定义 3 提示词框）；背景升级为 2×2 剧场氛围卡（移除 6 位色号框）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImmersiveSettingsScreen(
    onBack: () -> Unit,
    viewModel: ImmersiveSettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    ImmersiveSettingsContent(
        settings = settings,
        onSetCharacterCanInitiate = viewModel::setCharacterCanInitiate,
        onSetImmersiveInput = viewModel::setImmersiveInputEnabled,
        onSetNarrativeDetail = viewModel::setNarrativeDetail,
        onSetCustomStyle = viewModel::setCustomStyle,
        onSetCustomDirective = viewModel::setCustomDirective,
        onSetCustomEmotion = viewModel::setCustomEmotion,
        onSetAfterglowEnabled = viewModel::setOfflineAfterglowEnabled,
        onSelectAtmosphere = { preset ->
            viewModel.setBackgroundStyle(preset.backgroundStyleRaw)
            preset.particleStyleRaw?.let(viewModel::setParticleStyle)
            preset.backgroundColorHex?.let(viewModel::setBackgroundColor)
        },
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImmersiveSettingsContent(
    settings: AppSettings,
    onSetCharacterCanInitiate: (Boolean) -> Unit,
    onSetImmersiveInput: (Boolean) -> Unit,
    onSetNarrativeDetail: (String) -> Unit,
    onSetCustomStyle: (String) -> Unit,
    onSetCustomDirective: (String) -> Unit,
    onSetCustomEmotion: (String) -> Unit,
    onSetAfterglowEnabled: (Boolean) -> Unit,
    onSelectAtmosphere: (OfflineAtmospherePreset) -> Unit,
    onBack: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val lifted by remember { derivedStateOf { scrollState.value > 0 } }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "线下见面",
                onBack = onBack,
                lifted = lifted,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(scrollState)
                .contentMaxWidth()
                .padding(vertical = 8.dp),
        ) {
            SettingsSection(
                title = "邀约主导权",
                footer = "开启时，角色会根据聊天情境主动提议见面。关闭后，只有你从聊天工具栏点「发起线下见面」才会进入线下模式。",
            ) {
                SettingsSwitchRow(
                    title = "角色主动发起见面",
                    subtitle = "关闭后，角色不会主动邀你见面",
                    checked = settings.characterCanInitiateOfflineMeeting,
                    onCheckedChange = onSetCharacterCanInitiate,
                )
            }

            SettingsSection(
                title = "沉浸输入",
                footer = "开启后，线下见面时你可以分步描述环境、动作、对话和内心想法，获得更沉浸的角色扮演体验。",
            ) {
                SettingsSwitchRow(
                    title = "线下见面沉浸模式",
                    subtitle = "输入框变为环境→动作→对话→内心四步输入",
                    checked = settings.offlineImmersiveInputEnabled,
                    onCheckedChange = onSetImmersiveInput,
                )
            }

            SettingsSection(
                title = "叙事风格",
                footer = narrativeDetailFooter(settings.offlineNarrativeDetailRaw),
            ) {
                AppSegmentedControl(
                    options = NARRATIVE_OPTIONS,
                    selected = settings.offlineNarrativeDetailRaw.takeIf { it in NARRATIVE_OPTIONS } ?: "plain",
                    onSelect = onSetNarrativeDetail,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) { raw ->
                    narrativeDetailLabel(raw)
                }
            }
            if (settings.offlineNarrativeDetailRaw == "custom") {
                CustomPromptEditor(
                    title = "写作风格指导",
                    subtitle = "控制整体的写作风格、对话与描写的比例",
                    value = settings.offlineCustomStylePrompt,
                    placeholder = "对话为主，动作和环境简单穿插。不要用文学腔，像朋友聊天一样自然",
                    onValueChange = onSetCustomStyle,
                )
                CustomPromptEditor(
                    title = "每轮叙事指令",
                    subtitle = "每行写一条指令，系统每轮随机抽一条发给 AI",
                    value = settings.offlineCustomDirectivePrompt,
                    placeholder = "让角色主动问用户一个问题\n让角色提起一件最近的小事\n让角色注意到周围的某个东西",
                    onValueChange = onSetCustomDirective,
                )
                CustomPromptEditor(
                    title = "情绪底色",
                    subtitle = "每行写一种情绪氛围，系统每轮随机抽一条",
                    value = settings.offlineCustomEmotionPrompt,
                    placeholder = "轻松愉快的聊天氛围\n安静但不尴尬的相处\n有点想靠近的心情",
                    onValueChange = onSetCustomEmotion,
                )
            }

            SettingsSection(
                title = "见面后",
                footer = "见面记忆的注入条数与字数预算已统一收进「记忆」设置。",
            ) {
                SettingsSwitchRow(
                    title = "见面后余温消息",
                    subtitle = "见面结束几小时后，TA 会主动发来一条回味见面的短消息",
                    checked = settings.offlineAfterglowEnabled,
                    onCheckedChange = onSetAfterglowEnabled,
                )
            }

            SettingsSection(
                title = stringResource(R.string.offline_atmosphere_section),
                footer = stringResource(R.string.offline_atmosphere_footer),
            ) {
                OfflineAtmosphereGrid(
                    selected = OfflineAtmospherePreset.fromSettings(settings),
                    accentBorder = AppTheme.colors.accent.text,
                    onSelect = onSelectAtmosphere,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/** 2×2 线下剧场氛围卡网格（双脸共享·暗夜渐变 #241D1B → #120F0E·高 76dp·圆角 14dp·白字对比 ≥10:1）。 */
@Composable
internal fun OfflineAtmosphereGrid(
    selected: OfflineAtmospherePreset,
    accentBorder: Color,
    onSelect: (OfflineAtmospherePreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalAppHaptics.current
    val rows = remember { OfflineAtmospherePreset.entries.chunked(2) }
    Column(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rows.forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { preset ->
                    val isSelected = preset == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(76.dp)
                            .clip(CARD_SHAPE)
                            .background(Brush.verticalGradient(listOf(THEATER_TOP, THEATER_BOTTOM)))
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) accentBorder else Color.White.copy(alpha = 0.14f),
                                shape = CARD_SHAPE,
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { haptics.selection(); onSelect(preset) },
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Column(
                            modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(preset.titleRes()),
                                style = AppTypography.bodyEmphasis.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                            )
                            Text(
                                text = stringResource(preset.subtitleRes()),
                                style = AppTypography.caption.copy(fontSize = 11.sp),
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                            )
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(accentBorder),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(AppActionIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun OfflineAtmospherePreset.titleRes(): Int = when (this) {
    OfflineAtmospherePreset.STARS -> R.string.offline_atmo_stars_title
    OfflineAtmospherePreset.FIREFLY -> R.string.offline_atmo_firefly_title
    OfflineAtmospherePreset.DUST -> R.string.offline_atmo_dust_title
    OfflineAtmospherePreset.PURE_NIGHT -> R.string.offline_atmo_pure_title
}

internal fun OfflineAtmospherePreset.subtitleRes(): Int = when (this) {
    OfflineAtmospherePreset.STARS -> R.string.offline_atmo_stars_sub
    OfflineAtmospherePreset.FIREFLY -> R.string.offline_atmo_firefly_sub
    OfflineAtmospherePreset.DUST -> R.string.offline_atmo_dust_sub
    OfflineAtmospherePreset.PURE_NIGHT -> R.string.offline_atmo_pure_sub
}

internal fun narrativeDetailLabel(raw: String): String = when (raw) {
    "normal" -> "正常"
    "detailed" -> "细腻"
    "custom" -> "自定义"
    else -> "平淡"
}

/** 琉璃卷五复用。 */
internal fun narrativeDetailFooter(raw: String): String = when (raw) {
    "normal" -> "像真人约会的自然对话风格，偶尔有环境描写和心理活动。"
    "detailed" -> "文学化叙事风格，丰富的感官描写、情绪渲染和叙事技巧。"
    "custom" -> "你可以自己编辑下方的三个模块来控制 AI 的写作方式。"
    else -> "AI 自由发挥，只保留基本格式。适合喜欢自然对话的用户。"
}

@Composable
private fun CustomPromptEditor(
    title: String,
    subtitle: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = AppTypography.settingsRowTitle, color = AppTheme.colors.text.primary)
        Text(subtitle, style = AppTypography.settingsRowSubtitle, color = AppTheme.colors.text.secondary)
        AppTextArea(value = value, onValueChange = onValueChange, placeholder = placeholder, modifier = Modifier.fillMaxWidth())
    }
}
