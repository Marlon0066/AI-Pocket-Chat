package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.model.ThinkingBudgetLevel
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliCircleButton
import com.situ.aichat.ui.liuli.designsystem.LiuliMenuEntry
import com.situ.aichat.ui.liuli.designsystem.LiuliSpinner
import com.situ.aichat.ui.liuli.page.LiuliInputRow
import com.situ.aichat.ui.liuli.page.LiuliMenuRow
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.liuliTouchHeight
import com.situ.aichat.ui.settings.ModelCatalogUiState
import com.situ.aichat.ui.settings.resolveCatalogErrorText
import com.situ.aichat.ui.settings.knownCapabilityTags

private val EYE_BUTTON = LiuliPageGeometry.stepperButton
private val EYE_ICON = LiuliPageGeometry.stepperIcon
private val INLINE_CHIP_SHAPE = RoundedCornerShape(6.dp)
private val PICK_PILL_SHAPE = RoundedCornerShape(percent = 50)
private const val DEFAULT_API_KEY_LABEL = "API Key"

/** 带「眼睛」的密钥输入行：默认打码，点眼睛切明文（rememberSaveable 跨转屏保状态）。 */
@Composable
internal fun LiuliApiKeyRow(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = DEFAULT_API_KEY_LABEL,
    supportingText: String? = null,
    divider: Boolean = true,
    placeholder: String? = null,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    LiuliInputRow(
        label = label,
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        modifier = modifier,
        supportingText = supportingText,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        divider = divider,
        trailing = {
            Box(Modifier.size(EYE_BUTTON), contentAlignment = Alignment.Center) {
                LiuliCircleButton(
                    onClick = { visible = !visible },
                    contentDescription = stringResource(if (visible) R.string.api_key_hide else R.string.api_key_show),
                    size = EYE_BUTTON,
                ) {
                    Icon(
                        imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(EYE_ICON),
                    )
                }
            }
        },
    )
}

/** 琉璃模型名输入行 + 尾部「选模型」胶囊钮 + 正下方紧贴已知能力芯片行与目录提示（新建与编辑页共用）。 */
@Composable
internal fun LiuliModelInputRow(
    model: String,
    onModelChange: (String) -> Unit,
    catalogState: ModelCatalogUiState,
    onOpenCatalog: () -> Unit,
    modifier: Modifier = Modifier,
    divider: Boolean = true,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val fetchCd = stringResource(R.string.api_fetch_models)
    val pickInteraction = remember { MutableInteractionSource() }
    Column(modifier = modifier.fillMaxWidth()) {
        LiuliInputRow(
            label = stringResource(R.string.api_model_name_label),
            value = model,
            onValueChange = onModelChange,
            divider = divider,
            trailing = {
                Box(
                    modifier = Modifier
                        .liuliTouchHeight()
                        .semantics { contentDescription = fetchCd }
                        .clickable(interactionSource = pickInteraction, indication = null, role = Role.Button) {
                            haptics.light()
                            onOpenCatalog()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 30.dp)
                            .clip(PICK_PILL_SHAPE)
                            .background(colors.accent.container)
                            .indication(pickInteraction, LocalIndication.current)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (catalogState.isLoading) {
                            LiuliSpinner(size = 12.dp, color = colors.accent.onContainer)
                        } else {
                            Icon(AppActionIcons.Refresh, contentDescription = null, tint = colors.accent.onContainer, modifier = Modifier.size(13.dp))
                        }
                        Text(stringResource(R.string.api_catalog_pick_button), style = AppTypography.caption, color = colors.accent.onContainer)
                    }
                }
            },
        )
        LiuliKnownCapabilityRow(
            model = model,
            modifier = Modifier.padding(start = LiuliPageGeometry.groupPadH, end = LiuliPageGeometry.groupPadH, bottom = 10.dp),
        )
        resolveCatalogErrorText(catalogState)?.let { err ->
            Text(
                text = err,
                style = AppTypography.caption,
                color = colors.status.onError,
                modifier = Modifier.padding(start = LiuliPageGeometry.groupPadH, end = LiuliPageGeometry.groupPadH, bottom = 8.dp),
            )
        }
        if (catalogState is ModelCatalogUiState.Empty) {
            Text(
                text = stringResource(R.string.api_models_empty_hint),
                style = AppTypography.caption,
                color = colors.text.secondary,
                modifier = Modifier.padding(start = LiuliPageGeometry.groupPadH, end = LiuliPageGeometry.groupPadH, bottom = 8.dp),
            )
        }
    }
}

/** 紧贴模型名输入行正下方的静态已知模型能力芯片行（同一 LiuliGroup 内部，不再飘出卡片）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiuliKnownCapabilityRow(model: String, modifier: Modifier = Modifier) {
    val tags = knownCapabilityTags(model) ?: return
    val colors = AppTheme.colors
    if (tags.isEmpty()) {
        Text(stringResource(R.string.api_capability_known_none), style = AppTypography.caption, color = colors.text.secondary, modifier = modifier)
        return
    }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.api_capability_known_prefix),
            style = AppTypography.caption,
            color = colors.text.secondary,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        tags.forEach { tag ->
            val bg = if (tag.isVision) colors.status.infoContainer else colors.accent.container
            val fg = if (tag.isVision) colors.status.onInfo else colors.accent.onContainer
            Text(
                text = stringResource(tag.labelRes),
                style = AppTypography.caption,
                color = fg,
                modifier = Modifier.clip(INLINE_CHIP_SHAPE).background(bg).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
internal fun <T> LiuliModePickerRow(
    title: String,
    badge: String?,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    divider: Boolean = true,
) {
    val selectedLabel = options.firstOrNull { it.second == selected }?.first.orEmpty()
    LiuliMenuRow(
        title = title,
        subtitle = badge,
        value = selectedLabel,
        options = options.map { (label, value) -> LiuliMenuEntry(text = label, selected = value == selected, onClick = { onSelect(value) }) },
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        modifier = modifier,
        divider = divider,
    )
}

@Composable
internal fun <T> liuliCapabilityModeOptions(build: (String, String, String) -> List<Pair<String, T>>): List<Pair<String, T>> =
    build(stringResource(R.string.api_cmode_auto), stringResource(R.string.api_cmode_enabled), stringResource(R.string.api_cmode_disabled))

@Composable
internal fun liuliThinkingDetectedText(detected: Int): String = when (detected) {
    1 -> stringResource(R.string.api_det_thinking_model)
    0 -> stringResource(R.string.api_det_standard_model)
    else -> stringResource(R.string.api_det_undetermined)
}

@Composable
internal fun liuliCapDetectedText(detected: Int): String = when (detected) {
    1 -> stringResource(R.string.api_cap_supported)
    0 -> stringResource(R.string.api_cap_unsupported)
    else -> stringResource(R.string.api_cap_undetected)
}

@Composable
internal fun liuliLevelLabel(level: ThinkingBudgetLevel): String = when (level) {
    ThinkingBudgetLevel.OFF -> stringResource(R.string.api_level_off)
    ThinkingBudgetLevel.AUTO -> stringResource(R.string.api_level_auto)
    ThinkingBudgetLevel.LOW -> stringResource(R.string.api_level_low)
    ThinkingBudgetLevel.MEDIUM -> stringResource(R.string.api_level_medium)
    ThinkingBudgetLevel.HIGH -> stringResource(R.string.api_level_high)
}

@Composable
internal fun liuliLevelHint(level: ThinkingBudgetLevel): String = when (level) {
    ThinkingBudgetLevel.OFF -> stringResource(R.string.api_levelhint_off)
    ThinkingBudgetLevel.AUTO -> stringResource(R.string.api_levelhint_auto)
    ThinkingBudgetLevel.LOW -> stringResource(R.string.api_levelhint_low)
    ThinkingBudgetLevel.MEDIUM -> stringResource(R.string.api_levelhint_medium)
    ThinkingBudgetLevel.HIGH -> stringResource(R.string.api_levelhint_high)
}
