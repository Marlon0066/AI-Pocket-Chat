package com.situ.aichat.ui.liuli.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.liuli.designsystem.LiuliSheetShell
import com.situ.aichat.ui.settings.ApiAddSheetPage
import com.situ.aichat.ui.settings.ApiConfigFormDraft
import com.situ.aichat.ui.settings.ModelCatalogUiState

/**
 * 琉璃单弹层双页新建配置壳（Form ↔ Catalog 同壳切换，绝不嵌套双 ModalBottomSheet）。
 * 必须在 [com.situ.aichat.ui.liuli.page.LiuliPage] 内容层内调用以获得跨窗口真玻璃。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliApiConfigAddSheet(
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
    val reduceMotion = rememberReduceMotion()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var providerMenuOpen by remember { mutableStateOf(false) }
    val count = catalogState.models.size
    val title = when (page) {
        ApiAddSheetPage.Form -> stringResource(R.string.api_add_sheet_title)
        ApiAddSheetPage.Catalog -> if (count > 0) {
            stringResource(R.string.api_catalog_sheet_title_count, count)
        } else {
            stringResource(R.string.api_catalog_sheet_title)
        }
    }
    val subtitle = if (page == ApiAddSheetPage.Form) stringResource(R.string.api_add_sheet_subtitle) else null

    LiuliSheetShell(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        title = title,
        subtitle = subtitle,
        onClose = {
            if (page == ApiAddSheetPage.Catalog) onPageChange(ApiAddSheetPage.Form) else onDismiss()
        },
    ) {
        val pageBody: @Composable (ApiAddSheetPage) -> Unit = { target ->
            when (target) {
                ApiAddSheetPage.Form -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    LiuliApiConfigForm(
                        provider = draft.provider,
                        baseUrl = draft.baseUrl,
                        model = draft.model,
                        apiKey = draft.apiKey,
                        catalogState = catalogState,
                        providerMenuOpen = providerMenuOpen,
                        onProviderMenuOpenChange = { providerMenuOpen = it },
                        onProviderChange = onProviderChange,
                        onBaseUrlChange = onBaseUrlChange,
                        onModelChange = onModelChange,
                        onApiKeyChange = onApiKeyChange,
                        onFetchModels = onFetchModels,
                        onSave = onSave,
                        saving = saving,
                        onOpenCatalog = onOpenCatalog ?: {
                            if (catalogState is ModelCatalogUiState.Idle) onFetchModels()
                            onPageChange(ApiAddSheetPage.Catalog)
                        },
                    )
                }
                ApiAddSheetPage.Catalog -> {
                    BackHandler { onPageChange(ApiAddSheetPage.Form) }
                    LiuliModelCatalogSheetBody(
                        catalogState = catalogState,
                        selectedModelId = draft.model,
                        onRefresh = onFetchModels,
                        onPickModel = { id ->
                            onModelChange(id)
                            onPageChange(ApiAddSheetPage.Form)
                        },
                    )
                }
            }
        }
        if (reduceMotion) {
            pageBody(page)
        } else {
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    fadeIn(AppMotion.effectMediumSpring()) togetherWith fadeOut(AppMotion.effectMediumSpring())
                },
                label = "liuliApiAddSheetPage",
            ) { target -> pageBody(target) }
        }
    }
}
