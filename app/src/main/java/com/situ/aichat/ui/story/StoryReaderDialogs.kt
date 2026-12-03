package com.situ.aichat.ui.story

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.story.StoryEndingType
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppTextArea

// ── 阅读器精简对话框族（故事重构卷二 §2.2：11 支缩为 5 支）──

internal enum class ReaderDialog {
    EndingPicker,
    EndingCustom,
    RewriteConfirm,
    RewriteInstruction,
    ChapterSummary,
}

@Composable
internal fun ReaderDialogs(
    dialog: ReaderDialog?,
    chapterSummary: String?,
    onSaveChapterSummary: (String) -> Unit,
    onDismiss: () -> Unit,
    onEnding: (String, String?) -> Unit,
    onOpenEndingCustom: () -> Unit,
    onOpenRewriteInstruction: () -> Unit,
    onRewrite: (String?) -> Unit,
) {
    when (dialog) {
        ReaderDialog.EndingPicker -> AppDialog(
            onDismissRequest = onDismiss,
            title = stringResource(R.string.story_ending_picker_title),
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = onDismiss,
            content = {
                Column {
                    Text(stringResource(R.string.story_ending_picker_msg))
                    Spacer(Modifier.height(12.dp))
                    storyEndingQuickOptions.forEach { (labelRes, type) ->
                        AppButton(onClick = { onEnding(type, null) }, style = AppButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(labelRes))
                        }
                    }
                    AppButton(onClick = onOpenEndingCustom, style = AppButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.story_ending_custom))
                    }
                }
            },
        )

        ReaderDialog.EndingCustom -> TextInputDialog(
            title = stringResource(R.string.story_ending_custom_title),
            message = stringResource(R.string.story_ending_custom_msg),
            hint = stringResource(R.string.story_ending_custom_hint),
            confirmLabel = stringResource(R.string.action_confirm),
            onConfirm = { onEnding(StoryEndingType.CUSTOM, it) },
            onDismiss = onDismiss,
        )

        ReaderDialog.RewriteConfirm -> AppDialog(
            onDismissRequest = onDismiss,
            title = stringResource(R.string.story_rewrite_title),
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = onDismiss,
            content = {
                Column {
                    Text(stringResource(R.string.story_rewrite_msg))
                    Spacer(Modifier.height(12.dp))
                    AppButton(onClick = { onRewrite(null) }, style = AppButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.story_rewrite_direct))
                    }
                    AppButton(onClick = onOpenRewriteInstruction, style = AppButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.story_rewrite_with_instruction))
                    }
                }
            },
        )

        ReaderDialog.RewriteInstruction -> TextInputDialog(
            title = stringResource(R.string.story_rewrite_instruction_title),
            message = stringResource(R.string.story_rewrite_instruction_msg),
            hint = stringResource(R.string.story_rewrite_instruction_hint),
            confirmLabel = stringResource(R.string.story_rewrite_instruction_confirm),
            onConfirm = { onRewrite(storyRewriteInstruction(it)) },
            onDismiss = onDismiss,
        )

        ReaderDialog.ChapterSummary -> TextInputDialog(
            title = stringResource(R.string.story_reader_menu_summary),
            message = stringResource(R.string.story_summary_edit_msg),
            hint = stringResource(R.string.story_summary_edit_hint),
            confirmLabel = stringResource(R.string.action_save),
            initialText = chapterSummary.orEmpty(),
            onConfirm = onSaveChapterSummary,
            onDismiss = onDismiss,
        )

        null -> Unit
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    message: String,
    hint: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    initialText: String = "",
) {
    var text by remember { mutableStateOf(initialText) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmText = confirmLabel,
        onConfirm = { storyDialogInputConfirm(text, onConfirm, onDismiss) },
        dismissText = stringResource(R.string.action_cancel),
        onDismiss = onDismiss,
        content = {
            Column {
                Text(message)
                Spacer(Modifier.height(12.dp))
                AppTextArea(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = hint,
                    minHeight = 80.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}
