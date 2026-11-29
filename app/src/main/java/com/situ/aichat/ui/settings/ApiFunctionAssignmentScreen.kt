package com.situ.aichat.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTopBar

/**
 * Per-function API assignment (卷二 §4.4)：
 * 顶部 3 大类快速分工 + 默认收起、可就地展开的 15 项精细表，保留视觉能力联动脚注。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiFunctionAssignmentScreen(
    onBack: () -> Unit,
    viewModel: ApiFunctionAssignmentViewModel = hiltViewModel(),
) {
    val configs by viewModel.configs.collectAsStateWithLifecycle()
    val active by viewModel.activeConfig.collectAsStateWithLifecycle()
    val assignments by viewModel.assignments.collectAsStateWithLifecycle()
    val chatVisionHint by viewModel.chatVisionHint.collectAsStateWithLifecycle()
    val imageVisionHint by viewModel.imageUnderstandingVisionHint.collectAsStateWithLifecycle()

    ApiFunctionAssignmentContent(
        configs = configs,
        activeName = active?.let { "${it.providerName} ${it.modelName}" },
        assignments = assignments,
        chatVisionHint = chatVisionHint,
        imageVisionHint = imageVisionHint,
        onSelectGroup = viewModel::setGroupAssignment,
        onSelectFunction = viewModel::setAssignment,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiFunctionAssignmentContent(
    configs: List<ApiConfigEntity>,
    activeName: String?,
    assignments: Map<ApiFunction, String>,
    chatVisionHint: FunctionVisionHint,
    imageVisionHint: FunctionVisionHint,
    onSelectGroup: (ApiFunctionGroup, String?) -> Unit,
    onSelectFunction: (ApiFunction, String?) -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberLazyListState()
    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.api_fn_assign_title),
                onBack = onBack,
                lifted = listState.canScrollBackward,
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                horizontal = AppSpacing.screenGutter,
                vertical = 12.dp,
            ),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .contentMaxWidth(),
        ) {
            item(key = "quick-assign") {
                ApiFunctionQuickAssignCard(
                    configs = configs,
                    activeName = activeName,
                    assignments = assignments,
                    chatVisionHint = chatVisionHint,
                    imageVisionHint = imageVisionHint,
                    onSelectGroup = onSelectGroup,
                    onSelectFunction = onSelectFunction,
                )
            }
        }
    }
}

/** 「聊天对话」行的联动提示（暖陶与琉璃共用单源）。 */
@Composable
internal fun chatVisionFootnote(hint: FunctionVisionHint): String? = when (hint) {
    FunctionVisionHint.NO_CONFIG -> null
    FunctionVisionHint.HAS_VISION -> stringResource(R.string.api_fn_chat_vision_on)
    FunctionVisionHint.NO_VISION -> stringResource(R.string.api_fn_chat_vision_off)
}

/** 「图片理解」行的联动提示（暖陶与琉璃共用单源）。 */
@Composable
internal fun imageVisionFootnote(hint: FunctionVisionHint): String? = when (hint) {
    FunctionVisionHint.NO_CONFIG -> null
    FunctionVisionHint.HAS_VISION -> stringResource(R.string.api_fn_image_vision_on)
    FunctionVisionHint.NO_VISION -> stringResource(R.string.api_fn_image_vision_off)
}

/** 15 项精细表 3 类别标题（暖陶与琉璃共用单源）。 */
@Composable
internal fun categoryLabel(category: ApiFunctionCategory): String = when (category) {
    ApiFunctionCategory.CONVERSATION -> stringResource(R.string.api_fn_cat_conversation)
    ApiFunctionCategory.BACKGROUND -> stringResource(R.string.api_fn_cat_background)
    ApiFunctionCategory.CONTENT -> stringResource(R.string.api_fn_cat_content)
}
