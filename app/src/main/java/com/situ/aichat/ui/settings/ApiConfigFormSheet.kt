package com.situ.aichat.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppDropdownField
import com.situ.aichat.ui.designsystem.AppDropdownMenuItem
import com.situ.aichat.ui.designsystem.AppLoadingRing
import com.situ.aichat.ui.designsystem.AppLoadingRingSize
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTextField
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/** 暖陶模型名输入行 + 尾部「选模型」胶囊钮 + 正下方紧贴已知能力芯片与拉取提示（新建与编辑页共用）。 */
@Composable
internal fun WarmModelInputRow(
    model: String,
    onModelChange: (String) -> Unit,
    catalogState: ModelCatalogUiState,
    onOpenCatalog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val fetchCd = stringResource(R.string.api_fetch_models)
    val pickInteraction = remember { MutableInteractionSource() }
    Column(modifier = modifier.fillMaxWidth()) {
        AppTextField(
            value = model,
            onValueChange = onModelChange,
            label = stringResource(R.string.api_model_name_label),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = fetchCd }
                        .clickable(interactionSource = pickInteraction, indication = null, role = Role.Button) {
                            haptics.light()
                            onOpenCatalog()
                        }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 30.dp)
                            .clip(WARM_PILL_SHAPE)
                            .background(colors.accent.container)
                            .indication(pickInteraction, LocalIndication.current)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (catalogState.isLoading) {
                            AppLoadingRing(size = AppLoadingRingSize.Small)
                        } else {
                            Icon(AppActionIcons.Refresh, contentDescription = null, tint = colors.accent.onContainer, modifier = Modifier.size(13.dp))
                        }
                        Text(stringResource(R.string.api_catalog_pick_button), style = AppTypography.caption, color = colors.accent.onContainer)
                    }
                }
            },
        )
        WarmKnownCapabilityRow(model = model)
        resolveCatalogErrorText(catalogState)?.let { err ->
            Text(err, style = AppTypography.caption, color = colors.status.onError, modifier = Modifier.padding(top = 4.dp))
        }
        if (catalogState is ModelCatalogUiState.Empty) {
            Text(stringResource(R.string.api_models_empty_hint), style = AppTypography.caption, color = colors.text.secondary, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** 暖陶新建配置表单体（供 0 配置内联态与非空态新建弹层复用）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiConfigFormBody(
    draft: ApiConfigFormDraft,
    catalogState: ModelCatalogUiState,
    saving: Boolean,
    onProviderChange: (ApiProviderType) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onOpenCatalog: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    var providerMenuOpen by remember { mutableStateOf(false) }
    val urlInsecure = draft.isUrlInsecure()
    val localPlainHttp = draft.isLocalPlainHttp()
    val missing = draft.missingFieldLabels(stringResource(R.string.api_model_name_label))

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppDropdownField(
            value = draft.provider.displayName,
            expanded = providerMenuOpen,
            onExpandedChange = { providerMenuOpen = it },
            label = stringResource(R.string.api_provider_label),
            modifier = Modifier.fillMaxWidth(),
        ) {
            ApiProviderType.entries.forEach { p ->
                AppDropdownMenuItem(text = p.displayName, selected = draft.provider == p, onClick = { providerMenuOpen = false; onProviderChange(p) })
            }
        }
        AppTextField(
            value = draft.baseUrl,
            onValueChange = onBaseUrlChange,
            label = stringResource(R.string.api_base_url_label),
            isError = urlInsecure,
            supportingText = when {
                urlInsecure -> stringResource(R.string.api_url_https_required)
                localPlainHttp -> stringResource(R.string.api_url_local_http_hint)
                else -> null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        WarmModelInputRow(model = draft.model, onModelChange = onModelChange, catalogState = catalogState, onOpenCatalog = onOpenCatalog)
        ApiKeyField(value = draft.apiKey, onValueChange = onApiKeyChange, modifier = Modifier.fillMaxWidth())
        if (missing.isNotEmpty()) {
            Text(
                text = stringResource(R.string.settings_api_missing_fields, missing.joinToString(stringResource(R.string.api_capability_separator))),
                style = AppTypography.caption,
                color = colors.text.secondary,
            )
        }
        AppButton(
            onClick = onSave,
            style = AppButtonStyle.Primary,
            enabled = draft.canSave() && !saving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (saving) {
                AppLoadingRing(size = AppLoadingRingSize.Small)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(R.string.api_save_and_activate))
        }
    }
}

/** 暖陶单弹层双页新建配置壳（Form ↔ Catalog 同壳切换，绝不嵌套双 ModalBottomSheet）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiConfigAddSheet(
    page: ApiAddSheetPage,
    onPageChange: (ApiAddSheetPage) -> Unit,
    draft: ApiConfigFormDraft,
    catalogState: ModelCatalogUiState,
    saving: Boolean,
    onProviderChange: (ApiProviderType) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onFetchModels: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    onOpenCatalog: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val reduceMotion = rememberReduceMotion()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val count = catalogState.models.size
    val title = when (page) {
        ApiAddSheetPage.Form -> stringResource(R.string.api_add_sheet_title)
        ApiAddSheetPage.Catalog -> if (count > 0) stringResource(R.string.api_catalog_sheet_title_count, count) else stringResource(R.string.api_catalog_sheet_title)
    }

    AppSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        title = title,
        onClose = { if (page == ApiAddSheetPage.Catalog) onPageChange(ApiAddSheetPage.Form) else onDismiss() },
    ) {
        val pageBody: @Composable (ApiAddSheetPage) -> Unit = { target ->
            when (target) {
                ApiAddSheetPage.Form -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.api_add_sheet_subtitle),
                        style = AppTypography.secondary,
                        color = colors.text.secondary,
                        modifier = Modifier.padding(horizontal = AppSpacing.xs),
                    )
                    ApiConfigFormBody(
                        draft = draft,
                        catalogState = catalogState,
                        saving = saving,
                        onProviderChange = onProviderChange,
                        onBaseUrlChange = onBaseUrlChange,
                        onModelChange = onModelChange,
                        onApiKeyChange = onApiKeyChange,
                        onOpenCatalog = onOpenCatalog ?: {
                            if (catalogState is ModelCatalogUiState.Idle) onFetchModels()
                            onPageChange(ApiAddSheetPage.Catalog)
                        },
                        onSave = onSave,
                    )
                }
                ApiAddSheetPage.Catalog -> {
                    BackHandler { onPageChange(ApiAddSheetPage.Form) }
                    ApiModelCatalogSheetBody(
                        catalogState = catalogState,
                        selectedModelId = draft.model,
                        onRefresh = onFetchModels,
                        onPickModel = { id -> onModelChange(id); onPageChange(ApiAddSheetPage.Form) },
                    )
                }
            }
        }
        if (reduceMotion) {
            pageBody(page)
        } else {
            AnimatedContent(
                targetState = page,
                transitionSpec = { fadeIn(AppMotion.effectMediumSpring()) togetherWith fadeOut(AppMotion.effectMediumSpring()) },
                label = "warmApiAddSheetPage",
            ) { target -> pageBody(target) }
        }
    }
}
