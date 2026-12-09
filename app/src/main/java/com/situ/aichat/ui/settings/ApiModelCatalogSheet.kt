package com.situ.aichat.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppLoadingRing
import com.situ.aichat.ui.designsystem.AppLoadingRingSize
import com.situ.aichat.ui.designsystem.AppSearchField
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/** 暖陶在线模型目录独立弹层（用于 0 配置内联表单与编辑页）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiModelCatalogSheet(
    catalogState: ModelCatalogUiState,
    selectedModelId: String,
    onRefresh: () -> Unit,
    onPickModel: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val count = catalogState.models.size
    val title = if (count > 0) {
        stringResource(R.string.api_catalog_sheet_title_count, count)
    } else {
        stringResource(R.string.api_catalog_sheet_title)
    }
    AppSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        title = title,
        onClose = onDismiss,
    ) {
        ApiModelCatalogSheetBody(
            catalogState = catalogState,
            selectedModelId = selectedModelId,
            onRefresh = onRefresh,
            onPickModel = { id -> onPickModel(id); onDismiss() },
        )
    }
}

/** 暖陶可搜索、全量可滚在线模型目录体（独立弹层与新建双页弹层复用）。 */
@Composable
internal fun ApiModelCatalogSheetBody(
    catalogState: ModelCatalogUiState,
    selectedModelId: String,
    onRefresh: () -> Unit,
    onPickModel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, catalogState.models, selectedModelId) {
        filterApiModelCatalog(query, catalogState.models, selectedModelId)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.api_catalog_search_hint),
                clearContentDescription = stringResource(R.string.chat_list_search_clear),
                modifier = Modifier.weight(1f),
            )
            AppButton(
                onClick = onRefresh,
                style = AppButtonStyle.Tonal,
                enabled = !catalogState.isLoading,
            ) {
                if (catalogState.isLoading) {
                    AppLoadingRing(size = AppLoadingRingSize.Small)
                } else {
                    Text(stringResource(R.string.api_refetch_models))
                }
            }
        }

        resolveCatalogErrorText(catalogState)?.let { err ->
            Text(
                text = err,
                style = AppTypography.secondary,
                color = colors.status.onError,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(WARM_PICKER_PILL_SHAPE)
                    .background(colors.status.errorContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        when {
            catalogState.isLoading && catalogState.models.isEmpty() -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppLoadingRing(size = AppLoadingRingSize.Small)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.api_fetching_models), style = AppTypography.secondary, color = colors.text.secondary)
                }
            }
            catalogState is ModelCatalogUiState.Empty ||
                (catalogState is ModelCatalogUiState.Idle && catalogState.error == null) -> {
                Text(
                    text = stringResource(R.string.api_models_empty_hint),
                    style = AppTypography.secondary,
                    color = colors.text.secondary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                )
            }
            filtered.isEmpty() && catalogState.models.isNotEmpty() -> {
                Text(
                    text = stringResource(R.string.api_model_no_match),
                    style = AppTypography.secondary,
                    color = colors.text.secondary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                )
            }
            filtered.isNotEmpty() -> {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(filtered, key = { it.id }) { opt ->
                        val isSelected = opt.id.equals(selectedModelId.trim(), ignoreCase = true)
                        val sub = opt.subtitle ?: opt.name.takeIf { it != opt.id }
                        WarmPickerOptionCard(
                            selected = isSelected,
                            onClick = { haptics.selection(); onPickModel(opt.id) },
                        ) {
                            Text(
                                text = opt.id,
                                style = AppTypography.label,
                                color = if (isSelected) colors.accent.onContainer else colors.text.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!sub.isNullOrBlank()) {
                                Text(
                                    text = sub,
                                    style = AppTypography.caption,
                                    color = colors.text.secondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
