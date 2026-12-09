package com.situ.aichat.ui.liuli.settings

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
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliSearchSlot
import com.situ.aichat.ui.liuli.designsystem.LiuliSheetShell
import com.situ.aichat.ui.liuli.designsystem.LiuliSpinner
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.settings.ModelCatalogUiState
import com.situ.aichat.ui.settings.filterApiModelCatalog
import com.situ.aichat.ui.settings.resolveCatalogErrorText

/** 琉璃在线模型目录独立弹层（用于 0 配置内联态与编辑页；必须在 LiuliPage content 内调用）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliModelCatalogSheet(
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
    LiuliSheetShell(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        title = title,
        onClose = onDismiss,
    ) {
        LiuliModelCatalogSheetBody(
            catalogState = catalogState,
            selectedModelId = selectedModelId,
            onRefresh = onRefresh,
            onPickModel = { id -> onPickModel(id); onDismiss() },
        )
    }
}

/** 琉璃可搜索、全量可滚在线模型目录体（独立弹层与新建双页弹层复用）。 */
@Composable
internal fun LiuliModelCatalogSheetBody(
    catalogState: ModelCatalogUiState,
    selectedModelId: String,
    onRefresh: () -> Unit,
    onPickModel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val onGlass = LiuliTheme.onGlass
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
            LiuliSearchSlot(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.api_catalog_search_hint),
                clearContentDescription = stringResource(R.string.chat_list_search_clear),
                modifier = Modifier.weight(1f),
            )
            LiuliButton(
                onClick = onRefresh,
                style = LiuliButtonStyle.Glass,
                enabled = !catalogState.isLoading,
            ) {
                if (catalogState.isLoading) {
                    LiuliSpinner(size = 14.dp)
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
                    .clip(LIULI_PICKER_PILL_SHAPE)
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
                    LiuliSpinner(size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.api_fetching_models), style = AppTypography.secondary, color = onGlass.secondary)
                }
            }
            catalogState is ModelCatalogUiState.Empty ||
                (catalogState is ModelCatalogUiState.Idle && catalogState.error == null) -> {
                Text(
                    text = stringResource(R.string.api_models_empty_hint),
                    style = AppTypography.secondary,
                    color = onGlass.secondary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                )
            }
            filtered.isEmpty() && catalogState.models.isNotEmpty() -> {
                Text(
                    text = stringResource(R.string.api_model_no_match),
                    style = AppTypography.secondary,
                    color = onGlass.secondary,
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
                        LiuliPickerOptionCard(
                            selected = isSelected,
                            onClick = { haptics.selection(); onPickModel(opt.id) },
                        ) {
                            Text(
                                text = opt.id,
                                style = AppTypography.label,
                                color = if (isSelected) colors.accent.onContainer else onGlass.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!sub.isNullOrBlank()) {
                                Text(
                                    text = sub,
                                    style = AppTypography.caption,
                                    color = onGlass.secondary,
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
