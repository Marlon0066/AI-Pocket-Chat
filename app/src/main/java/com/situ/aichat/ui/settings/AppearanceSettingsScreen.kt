package com.situ.aichat.ui.settings

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.data.model.GlassTier
import com.situ.aichat.ui.components.SettingsSection
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppRadio
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppSettingsRow
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.LightAppColors
import com.situ.aichat.ui.designsystem.LiuliLightAppColors
import com.situ.aichat.ui.liuli.glass.hazeGlassSupported
import com.situ.aichat.util.LocaleManager

/**
 * 外观与语言设置页（暖陶·卷二 §4.6）：
 * 顶部实时效果橱窗 + 界面风格 + 琉璃玻璃质感 + 深浅模式胶囊分段 + 界面语言收拢（已退役暖陶底栏滑杆）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceSettingsScreen(
    onBack: () -> Unit,
    viewModel: AppearanceSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val skin by viewModel.skin.collectAsStateWithLifecycle()
    val glassTier by viewModel.glassTier.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val currentTag = LocaleManager.currentTag(context)
    var showLangDialog by rememberSaveable { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    val lifted by remember { derivedStateOf { scrollState.value > 0 } }
    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.appearance_lang_title),
                onBack = onBack,
                lifted = lifted,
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
            AppearancePreviewStage(
                skin = skin,
                mode = mode,
                glassTier = if (hazeGlassSupported) glassTier else GlassTier.FROSTED,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )

            SettingsSection(title = stringResource(R.string.appearance_palette_section)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppSkin.entries.forEach { option ->
                        OptionCard(
                            label = stringResource(option.labelRes()),
                            selected = option == skin,
                            onSelect = { viewModel.setSkin(option) },
                            modifier = Modifier.weight(1f),
                            leading = { SkinSwatch(option) },
                        )
                    }
                }
            }

            if (skin == AppSkin.LIULI && hazeGlassSupported) {
                SettingsSection(
                    title = stringResource(R.string.appearance_glass_section),
                    footer = stringResource(R.string.appearance_glass_footer),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GlassTier.entries.forEach { option ->
                            OptionCard(
                                label = stringResource(option.labelRes()),
                                selected = option == glassTier,
                                onSelect = { viewModel.setGlassTier(option) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.appearance_mode_section)) {
                AppSegmentedControl(
                    options = AppearanceMode.entries,
                    selected = mode,
                    onSelect = { viewModel.setMode(it) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) { option ->
                    stringResource(option.labelRes())
                }
            }

            SettingsSection(title = stringResource(R.string.settings_language)) {
                val langValue = stringResource(if (currentTag == "en") R.string.lang_option_en else R.string.lang_option_zh)
                AppSettingsRow(
                    title = stringResource(R.string.settings_language),
                    icon = AppSettingsIcons.Language,
                    value = langValue,
                    showChevron = true,
                    onClick = { showLangDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showLangDialog) {
        WarmLanguageDialog(
            current = currentTag,
            onDismiss = { showLangDialog = false },
            onSelect = { tag ->
                showLangDialog = false
                if (tag != currentTag && LocaleManager.setLanguage(context, tag)) {
                    (context as? Activity)?.recreate()
                }
            },
        )
    }
}

@Composable
internal fun WarmLanguageDialog(
    current: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val options = listOf(
        "zh-CN" to R.string.lang_option_zh,
        "en" to R.string.lang_option_en,
    )
    AppDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_language),
        dismissText = stringResource(R.string.action_cancel),
        onDismiss = onDismiss,
        content = {
            Column {
                options.forEach { (tag, labelRes) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = tag == current, onClick = { onSelect(tag) })
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppRadio(selected = tag == current, onClick = null)
                        Text(
                            text = stringResource(labelRes),
                            style = AppTheme.typography.body,
                            color = AppTheme.colors.text.primary,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun OptionCard(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .clip(AppShapes.medium)
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .border(
                width = if (selected) 2.dp else 0.5.dp,
                color = if (selected) colors.accent.text else colors.surface.stroke,
                shape = AppShapes.medium,
            )
            .padding(horizontal = 12.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leading?.invoke()
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (selected) {
            Icon(AppActionIcons.Check, contentDescription = null, tint = colors.accent.text, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SkinSwatch(skin: AppSkin) {
    val colors = AppTheme.colors
    val (swatchBase, swatchAccent) = skin.swatchColors()
    Box(Modifier.size(width = 30.dp, height = 18.dp)) {
        Box(
            Modifier.size(18.dp).clip(CircleShape).background(swatchBase)
                .border(0.5.dp, colors.surface.stroke, CircleShape),
        )
        Box(Modifier.size(18.dp).align(Alignment.CenterEnd).clip(CircleShape).background(swatchAccent))
    }
}

private fun AppSkin.swatchColors(): Pair<Color, Color> = when (this) {
    AppSkin.CLAY -> LightAppColors.surface.base to LightAppColors.accent.primary
    AppSkin.LIULI -> LiuliLightAppColors.surface.base to LiuliLightAppColors.bubble.userEnd
}

internal fun AppSkin.labelRes(): Int = when (this) {
    AppSkin.CLAY -> R.string.appearance_palette_clay
    AppSkin.LIULI -> R.string.appearance_palette_liuli
}

internal fun GlassTier.labelRes(): Int = when (this) {
    GlassTier.FROSTED -> R.string.appearance_glass_frosted
    GlassTier.STANDARD -> R.string.appearance_glass_standard
    GlassTier.SHEER -> R.string.appearance_glass_sheer
}

internal fun AppearanceMode.labelRes(): Int = when (this) {
    AppearanceMode.SYSTEM -> R.string.appearance_mode_system
    AppearanceMode.LIGHT -> R.string.appearance_mode_light
    AppearanceMode.DARK -> R.string.appearance_mode_dark
}
