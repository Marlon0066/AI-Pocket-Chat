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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.settings.ApiFunctionAssignmentViewModel
import com.situ.aichat.ui.settings.ApiFunctionGroup
import com.situ.aichat.ui.settings.FunctionVisionHint

/**
 * 琉璃版 API 功能分配页（卷二 §4.4）：
 * 顶部 3 大类快速分工 + 默认收起、可就地展开的 15 项精细指定，视觉联动脚注保持完整。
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
        activeName = active?.let { "${it.providerName} ${it.modelName}" },
        assignments = assignments,
        chatVisionHint = chatVisionHint,
        imageVisionHint = imageVisionHint,
        onSelectGroup = viewModel::setGroupAssignment,
        onSelect = viewModel::setAssignment,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
internal fun LiuliApiFunctionAssignmentContent(
    configs: List<ApiConfigEntity>,
    activeName: String?,
    assignments: Map<ApiFunction, String>,
    chatVisionHint: FunctionVisionHint,
    imageVisionHint: FunctionVisionHint,
    onSelect: (ApiFunction, String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectGroup: (ApiFunctionGroup, String?) -> Unit = { _, _ -> },
    listState: LazyListState = rememberLazyListState(),
) {
    val title = stringResource(R.string.api_fn_assign_title)
    val bottomInset = LiuliPageGeometry.pageBottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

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
            item(key = "quick-assign") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LiuliPageGeometry.gutter, vertical = LiuliPageGeometry.titleGap),
                ) {
                    LiuliApiFunctionQuickAssignCard(
                        configs = configs,
                        activeName = activeName,
                        assignments = assignments,
                        chatVisionHint = chatVisionHint,
                        imageVisionHint = imageVisionHint,
                        onSelectGroup = onSelectGroup,
                        onSelectFunction = onSelect,
                    )
                }
            }
        }
    }
}
