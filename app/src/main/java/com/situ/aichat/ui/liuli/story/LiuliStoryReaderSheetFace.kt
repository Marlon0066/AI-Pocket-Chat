package com.situ.aichat.ui.liuli.story

import androidx.compose.runtime.Composable
import com.situ.aichat.story.StoryChapterDraft
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.story.ReaderDialog
import com.situ.aichat.ui.story.StoryReaderSheetFace

/** 琉璃阅读器弹层与对话框脸（卷二 §2.2 瘦身为 3 方法：上一版弹层 / 错误提示 / 5 支对话框）。 */
internal object LiuliStoryReaderSheetFace : StoryReaderSheetFace {
    @Composable
    override fun PreviousDraftSheet(draft: StoryChapterDraft, onRestore: () -> Unit, onDismiss: () -> Unit) {
        LiuliStoryPreviousDraftSheet(draft, onRestore, onDismiss)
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
        LiuliDialog(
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
        LiuliStoryReaderDialogs(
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
