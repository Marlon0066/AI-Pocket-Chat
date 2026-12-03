package com.situ.aichat.ui.story

import androidx.compose.runtime.Composable
import com.situ.aichat.story.StoryChapterDraft
import com.situ.aichat.ui.designsystem.AppDialog

// 阅读器弹层与对话框的「脸」（故事重构卷二 §2.2 瘦身为 3 方法：上一版弹层 / 错误提示 / 5 支对话框）。

internal interface StoryReaderSheetFace {
    @Composable
    fun PreviousDraftSheet(draft: StoryChapterDraft, onRestore: () -> Unit, onDismiss: () -> Unit)

    @Composable
    fun ReaderAlert(
        onDismissRequest: () -> Unit,
        title: String,
        body: String,
        confirmText: String,
        onConfirm: () -> Unit,
        dismissText: String?,
        onDismiss: () -> Unit,
    )

    @Composable
    fun Dialogs(
        dialog: ReaderDialog?,
        chapterSummary: String?,
        onSaveChapterSummary: (String) -> Unit,
        onDismiss: () -> Unit,
        onEnding: (String, String?) -> Unit,
        onOpenEndingCustom: () -> Unit,
        onOpenRewriteInstruction: () -> Unit,
        onRewrite: (String?) -> Unit,
    )
}

/** 暖陶脸：转调暖陶原件。 */
internal object StoryReaderWarmSheetFace : StoryReaderSheetFace {
    @Composable
    override fun PreviousDraftSheet(draft: StoryChapterDraft, onRestore: () -> Unit, onDismiss: () -> Unit) {
        StoryPreviousDraftSheet(draft = draft, onRestore = onRestore, onDismiss = onDismiss)
    }

    @Composable
    override fun ReaderAlert(
        onDismissRequest: () -> Unit,
        title: String,
        body: String,
        confirmText: String,
        onConfirm: () -> Unit,
        dismissText: String?,
        onDismiss: () -> Unit,
    ) {
        AppDialog(
            onDismissRequest = onDismissRequest,
            title = title,
            body = body,
            confirmText = confirmText,
            onConfirm = onConfirm,
            dismissText = dismissText,
            onDismiss = onDismiss,
        )
    }

    @Composable
    override fun Dialogs(
        dialog: ReaderDialog?,
        chapterSummary: String?,
        onSaveChapterSummary: (String) -> Unit,
        onDismiss: () -> Unit,
        onEnding: (String, String?) -> Unit,
        onOpenEndingCustom: () -> Unit,
        onOpenRewriteInstruction: () -> Unit,
        onRewrite: (String?) -> Unit,
    ) {
        ReaderDialogs(
            dialog = dialog,
            chapterSummary = chapterSummary,
            onSaveChapterSummary = onSaveChapterSummary,
            onDismiss = onDismiss,
            onEnding = onEnding,
            onOpenEndingCustom = onOpenEndingCustom,
            onOpenRewriteInstruction = onOpenRewriteInstruction,
            onRewrite = onRewrite,
        )
    }
}
