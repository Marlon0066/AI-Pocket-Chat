package com.situ.aichat.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiFunctionCategory
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppListDivider
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface

/**
 * 暖陶版功能 API 分配独立全表页：
 * 进入即直接展示全部 3 组 14 项舒展模型选择条 + 视觉联动脚注，点击任一项弹出底部模型选择弹层。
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
        activeConfig = active,
        assignments = assignments,
        chatVisionHint = chatVisionHint,
        imageVisionHint = imageVisionHint,
        onSelectFunction = viewModel::setAssignment,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiFunctionAssignmentContent(
    configs: List<ApiConfigEntity>,
    activeConfig: ApiConfigEntity?,
    assignments: Map<ApiFunction, String>,
    chatVisionHint: FunctionVisionHint,
    imageVisionHint: FunctionVisionHint,
    onSelectFunction: (ApiFunction, String?) -> Unit,
    onBack: () -> Unit,
) {
    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    var pickerTarget by remember { mutableStateOf<ApiModelPickerTarget.Function?>(null) }

    LaunchedEffect(configs.isEmpty()) {
        if (configs.isEmpty()) pickerTarget = null
    }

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .contentMaxWidth(),
        ) {
            item(key = "full-table-hint") {
                Text(
                    text = stringResource(R.string.api_fn_full_table_hint),
                    style = AppTypography.secondary,
                    color = colors.text.secondary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            ApiFunctionCategory.entries.forEach { category ->
                item(key = "cat_${category.name}") {
                    val footer = when (category) {
                        ApiFunctionCategory.CONVERSATION -> chatVisionFootnote(chatVisionHint)
                        ApiFunctionCategory.BACKGROUND -> imageVisionFootnote(imageVisionHint)
                        ApiFunctionCategory.CONTENT -> null
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = categoryLabel(category),
                            style = AppTypography.label,
                            color = colors.text.secondary,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .semantics { heading() },
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .appCardSurface()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            category.functions.forEachIndexed { idx, fn ->
                                if (idx > 0) AppListDivider(startInset = 0.dp)
                                val assigned = assignments[fn]?.let { id -> configs.firstOrNull { it.uuid == id } }
                                WarmModelPickerRow(
                                    title = fn.displayName,
                                    subtitle = fn.subtitle,
                                    assigned = assigned,
                                    activeConfig = activeConfig,
                                    onClick = { pickerTarget = ApiModelPickerTarget.Function(fn) },
                                )
                            }
                        }
                        if (!footer.isNullOrBlank()) {
                            Text(
                                text = footer,
                                style = AppTypography.caption,
                                color = colors.text.secondary,
                                modifier = Modifier.padding(horizontal = 4.dp),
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
        ApiModelPickerSheet(
            targetTitle = fn.displayName,
            targetSubtitle = fn.subtitle,
            configs = configs,
            activeConfig = activeConfig,
            selectedUuid = assigned?.uuid,
            isMixed = false,
            onSelect = { uuid -> onSelectFunction(fn, uuid) },
            onDismiss = { pickerTarget = null },
        )
    }
}

/** 「聊天对话」行的联动提示（暖陶与琉璃共用单源，含纯文本借眼态）。 */
@Composable
internal fun chatVisionFootnote(hint: FunctionVisionHint): String? = when (hint) {
    FunctionVisionHint.NO_CONFIG -> null
    FunctionVisionHint.HAS_VISION -> stringResource(R.string.api_fn_chat_vision_on)
    FunctionVisionHint.BRIDGED_BY_IMAGE_MODEL -> stringResource(R.string.api_fn_chat_vision_bridged)
    FunctionVisionHint.NO_VISION -> stringResource(R.string.api_fn_chat_vision_off)
}

/** 「图片理解」行的联动提示（暖陶与琉璃共用单源）。 */
@Composable
internal fun imageVisionFootnote(hint: FunctionVisionHint): String? = when (hint) {
    FunctionVisionHint.NO_CONFIG, FunctionVisionHint.BRIDGED_BY_IMAGE_MODEL -> null
    FunctionVisionHint.HAS_VISION -> stringResource(R.string.api_fn_image_vision_on)
    FunctionVisionHint.NO_VISION -> stringResource(R.string.api_fn_image_vision_off)
}

/** 14 项精细表 3 类别标题（暖陶与琉璃共用单源）。 */
@Composable
internal fun categoryLabel(category: ApiFunctionCategory): String = when (category) {
    ApiFunctionCategory.CONVERSATION -> stringResource(R.string.api_fn_cat_conversation)
    ApiFunctionCategory.BACKGROUND -> stringResource(R.string.api_fn_cat_background)
    ApiFunctionCategory.CONTENT -> stringResource(R.string.api_fn_cat_content)
}
