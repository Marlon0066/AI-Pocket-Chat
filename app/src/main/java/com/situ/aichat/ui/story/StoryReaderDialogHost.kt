package com.situ.aichat.ui.story

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity

// ── 阅读器屏级弹窗接线层（故事重构卷二 §2.2：仅留错误弹窗 + 5 支精简对话框）──

/** VM 态直驱的错误提示弹窗（生成失败 retryable=true 给重试键；操作类失败仅保留确认键）。 */
@Composable
internal fun StoryReaderAlerts(
    error: StoryReaderError?,
    viewModel: StoryReaderViewModel,
    face: StoryReaderSheetFace = StoryReaderWarmSheetFace,
) {
    error?.let { err ->
        face.ReaderAlert(
            onDismissRequest = viewModel::dismissError,
            title = stringResource(R.string.story_alert_error_title),
            body = err.message,
            confirmText = if (err.retryable) {
                stringResource(R.string.story_alert_error_retry)
            } else {
                stringResource(R.string.action_confirm)
            },
            onConfirm = if (err.retryable) viewModel::retryGeneration else viewModel::dismissError,
            dismissText = if (err.retryable) stringResource(R.string.action_confirm) else null,
            onDismiss = viewModel::dismissError,
        )
    }
}

/** 5 支精简对话框的统一流转宿主（结局三选 / 自定义结局 / 重写确认 / 重写指令 / 本章小结）。 */
@Composable
internal fun StoryReaderDialogHost(
    dialogState: MutableState<ReaderDialog?>,
    currentChapter: StoryChapterEntity?,
    viewModel: StoryReaderViewModel,
    face: StoryReaderSheetFace = StoryReaderWarmSheetFace,
) {
    var dialog by dialogState
    face.Dialogs(
        dialog = dialog,
        chapterSummary = currentChapter?.chapterSummary,
        onSaveChapterSummary = { dialog = null; viewModel.saveChapterSummary(it) },
        onDismiss = { dialog = null },
        onEnding = { type, detail -> dialog = null; viewModel.requestEnding(type, detail) },
        onOpenEndingCustom = { dialog = ReaderDialog.EndingCustom },
        onOpenRewriteInstruction = { dialog = ReaderDialog.RewriteInstruction },
        onRewrite = { instruction -> dialog = null; viewModel.rewrite(instruction) },
    )
}
