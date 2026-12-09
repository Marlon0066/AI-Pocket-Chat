package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliMenuEntry
import com.situ.aichat.ui.liuli.designsystem.LiuliSpinner
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliInputRow
import com.situ.aichat.ui.liuli.page.LiuliMenuRow
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import com.situ.aichat.ui.settings.ApiConfigFormDraft
import com.situ.aichat.ui.settings.ModelCatalogUiState
import com.situ.aichat.ui.settings.canSave
import com.situ.aichat.ui.settings.isLocalPlainHttp
import com.situ.aichat.ui.settings.isUrlInsecure
import com.situ.aichat.ui.settings.missingFieldLabels

/**
 * 琉璃新建配置表单（0 配置内联态与非空态新建弹层共用）。
 * 模型行下紧贴 [LiuliKnownCapabilityRow] 内联能力芯片，不再飘出卡片脚注。
 */
@Composable
internal fun LiuliApiConfigForm(
    provider: ApiProviderType,
    baseUrl: String,
    model: String,
    apiKey: String,
    catalogState: ModelCatalogUiState,
    providerMenuOpen: Boolean,
    onProviderMenuOpenChange: (Boolean) -> Unit,
    onProviderChange: (ApiProviderType) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onFetchModels: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    saving: Boolean = false,
    footer: String? = null,
    onOpenCatalog: () -> Unit = onFetchModels,
) {
    val draft = ApiConfigFormDraft(provider = provider, baseUrl = baseUrl, model = model, apiKey = apiKey)
    val urlInsecure = draft.isUrlInsecure()
    val localPlainHttp = draft.isLocalPlainHttp()
    val missing = draft.missingFieldLabels(stringResource(R.string.api_model_name_label))
    val canSave = draft.canSave() && !saving

    LiuliGroup(modifier = modifier, footer = footer) {
        LiuliMenuRow(
            title = stringResource(R.string.api_provider_label),
            value = provider.displayName,
            options = ApiProviderType.entries.map { p ->
                LiuliMenuEntry(text = p.displayName, selected = provider == p, onClick = { onProviderChange(p) })
            },
            expanded = providerMenuOpen,
            onExpandedChange = onProviderMenuOpenChange,
            divider = false,
        )
        LiuliInputRow(
            label = stringResource(R.string.api_base_url_label),
            value = baseUrl,
            onValueChange = onBaseUrlChange,
            supportingText = when {
                urlInsecure -> stringResource(R.string.api_url_https_required)
                localPlainHttp -> stringResource(R.string.api_url_local_http_hint)
                else -> null
            },
            supportingIsError = urlInsecure,
        )
        LiuliModelInputRow(
            model = model,
            onModelChange = onModelChange,
            catalogState = catalogState,
            onOpenCatalog = onOpenCatalog,
        )
        LiuliApiKeyRow(
            value = apiKey,
            onValueChange = onApiKeyChange,
            label = stringResource(R.string.api_key_label),
        )
        LiuliRowBase(verticalPadding = LiuliPageGeometry.rowTwoLinePad) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LiuliButton(
                    onClick = onSave,
                    style = LiuliButtonStyle.Prominent,
                    enabled = canSave,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (saving) {
                        LiuliSpinner(size = 14.dp, color = AppTheme.colors.accent.onPrimary)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.api_save_and_activate))
                }
                if (missing.isNotEmpty()) {
                    val sep = stringResource(R.string.api_capability_separator)
                    Text(
                        text = stringResource(R.string.settings_api_missing_fields, missing.joinToString(sep)),
                        style = AppTypography.caption,
                        color = AppTheme.colors.text.tertiary,
                    )
                }
            }
        }
    }
}
