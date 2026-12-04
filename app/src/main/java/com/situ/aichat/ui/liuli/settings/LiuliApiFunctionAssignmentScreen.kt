package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiFunctionCategory
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.settings.ApiFunctionAssignmentViewModel
import com.situ.aichat.ui.settings.ApiModelPickerTarget
import com.situ.aichat.ui.settings.FunctionVisionHint
import com.situ.aichat.ui.settings.categoryLabel
import com.situ.aichat.ui.settings.chatVisionFootnote
import com.situ.aichat.ui.settings.imageVisionFootnote

/**
 * 琉璃版 API 功能分配独立全表页：
 * 进入即直接展示全部 3 组 14 项舒展模型选择条 + 视觉联动脚注；
 * 底部模型选择弹层严格托管在 [LiuliPage] 内容层内，确保跨窗口真玻璃生效。
 */
@Composable
fun LiuliApiFunctionAssignmentScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ApiFunctionAssignmentViewModel = hiltViewModel(),
) {
    val configs by viewModel.configs.collectAsStateWithLifecycle()
    val active by viewModel.activeConfig.collectAsStateWithLifecycle()
    val assignments by viewModel.assignments.collectAsStateWithLifecycle()
    val chatVisionHint by viewModel.chatVisionHint.collectAsStateWithLifecycle()
    val imageVisionHint by viewModel.imageUnderstandingVisionHint.collectAsStateWithLifecycle()

    LiuliApiFunctionAssignmentContent(
        configs = configs,
        activeConfig = active,
        assignments = assignments,
        chatVisionHint = chatVisionHint,
        imageVisionHint = imageVisionHint,
        onSelect = viewModel::setAssignment,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
internal fun LiuliApiFunctionAssignmentContent(
    configs: List<ApiConfigEntity>,
    activeConfig: ApiConfigEntity?,
    assignments: Map<ApiFunction, String>,
    chatVisionHint: FunctionVisionHint,
    imageVisionHint: FunctionVisionHint,
    onSelect: (ApiFunction, String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val title = stringResource(R.string.api_fn_assign_title)
    val bottomInset = LiuliPageGeometry.pageBottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var pickerTarget by remember { mutableStateOf<ApiModelPickerTarget.Function?>(null) }

    LaunchedEffect(configs.isEmpty()) {
        if (configs.isEmpty()) pickerTarget = null
    }

    LiuliPage(
        title = title,
        onBack = onBack,
        collapsed = rememberLargeTitleCollapsed(listState),
        modifier = modifier,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().contentMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(top = LiuliPageGeometry.navRow, bottom = bottomInset),
        ) {
            item(key = "large-title") { LiuliLargeTitle(title) }
            item(key = "full-table-hint") {
                Text(
                    text = stringResource(R.string.api_fn_full_table_hint),
                    style = AppTypography.secondary,
                    color = AppTheme.colors.text.secondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = LiuliPageGeometry.gutter + 4.dp,
                            end = LiuliPageGeometry.gutter + 4.dp,
                            top = LiuliPageGeometry.titleGap,
                            bottom = 16.dp,
                        ),
                )
            }
            ApiFunctionCategory.entries.forEach { category ->
                item(key = "cat_${category.name}") {
                    val footer = when (category) {
                        ApiFunctionCategory.CONVERSATION -> chatVisionFootnote(chatVisionHint)
                        ApiFunctionCategory.BACKGROUND -> imageVisionFootnote(imageVisionHint)
                        ApiFunctionCategory.CONTENT -> null
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter)) {
                        LiuliGroup(header = categoryLabel(category), footer = footer) {
                            category.functions.forEachIndexed { idx, fn ->
                                val assigned = assignments[fn]?.let { id -> configs.firstOrNull { it.uuid == id } }
                                LiuliModelPickerRow(
                                    title = fn.displayName,
                                    subtitle = fn.subtitle,
                                    assigned = assigned,
                                    activeConfig = activeConfig,
                                    divider = idx > 0,
                                    onClick = { pickerTarget = ApiModelPickerTarget.Function(fn) },
                                )
                            }
                        }
                    }
                }
            }
        }

        pickerTarget?.let { target ->
            val fn = target.function
            val assigned = assignments[fn]?.let { id -> configs.firstOrNull { it.uuid == id } }
            LiuliApiModelPickerSheet(
                targetTitle = fn.displayName,
                targetSubtitle = fn.subtitle,
                configs = configs,
                activeConfig = activeConfig,
                selectedUuid = assigned?.uuid,
                isMixed = false,
                onSelect = { uuid -> onSelect(fn, uuid) },
                onDismiss = { pickerTarget = null },
            )
        }
    }
}
