package com.situ.aichat.ui.liuli.story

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
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliField
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.story.ReaderDialog
import com.situ.aichat.ui.story.storyDialogInputConfirm
import com.situ.aichat.ui.story.storyEndingQuickOptions
import com.situ.aichat.ui.story.storyRewriteInstruction

// 琉璃阅读器 5 支精简对话框（与暖陶 ReaderDialogs 同文案同次序同条件·卷二 §2.2）。

@Composable
internal fun LiuliStoryReaderDialogs(
    dialog: ReaderDialog?,
    chapterSummary: String?,
    onSaveChapterSummary: (String) -> Unit,
    onDismiss: () -> Unit,
    onEnding: (String, String?) -> Unit,
    onOpenEndingCustom: () -> Unit,
    onOpenRewriteInstruction: () -> Unit,
    onRewrite: (String?) -> Unit,
) {
    val onGlass = LiuliTheme.onGlass
    when (dialog) {
        ReaderDialog.EndingPicker -> LiuliDialog(
            onDismissRequest = onDismiss,
            title = stringResource(R.string.story_ending_picker_title),
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = onDismiss,
            content = {
                Text(stringResource(R.string.story_ending_picker_msg), style = AppTypography.dialogBody, color = onGlass.secondary)
                Spacer(Modifier.height(12.dp))
                storyEndingQuickOptions.forEach { (labelRes, type) ->
                    LiuliButton(onClick = { onEnding(type, null) }, style = LiuliButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(labelRes))
                    }
                }
                LiuliButton(onClick = onOpenEndingCustom, style = LiuliButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.story_ending_custom))
                }
            },
        )

        ReaderDialog.EndingCustom -> LiuliStoryTextInputDialog(
            title = stringResource(R.string.story_ending_custom_title),
            message = stringResource(R.string.story_ending_custom_msg),
            hint = stringResource(R.string.story_ending_custom_hint),
            confirmLabel = stringResource(R.string.action_confirm),
            onConfirm = { onEnding(StoryEndingType.CUSTOM, it) },
            onDismiss = onDismiss,
        )

        ReaderDialog.RewriteConfirm -> LiuliDialog(
            onDismissRequest = onDismiss,
            title = stringResource(R.string.story_rewrite_title),
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = onDismiss,
            content = {
                Text(stringResource(R.string.story_rewrite_msg), style = AppTypography.dialogBody, color = onGlass.secondary)
                Spacer(Modifier.height(12.dp))
                LiuliButton(onClick = { onRewrite(null) }, style = LiuliButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.story_rewrite_direct))
                }
                LiuliButton(onClick = onOpenRewriteInstruction, style = LiuliButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.story_rewrite_with_instruction))
                }
            },
        )

        ReaderDialog.RewriteInstruction -> LiuliStoryTextInputDialog(
            title = stringResource(R.string.story_rewrite_instruction_title),
            message = stringResource(R.string.story_rewrite_instruction_msg),
            hint = stringResource(R.string.story_rewrite_instruction_hint),
            confirmLabel = stringResource(R.string.story_rewrite_instruction_confirm),
            onConfirm = { onRewrite(storyRewriteInstruction(it)) },
            onDismiss = onDismiss,
        )

        ReaderDialog.ChapterSummary -> LiuliStoryTextInputDialog(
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
private fun LiuliStoryTextInputDialog(
    title: String,
    message: String,
    hint: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    initialText: String = "",
) {
    var text by remember { mutableStateOf(initialText) }
    LiuliDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmText = confirmLabel,
        onConfirm = { storyDialogInputConfirm(text, onConfirm, onDismiss) },
        dismissText = stringResource(R.string.action_cancel),
        onDismiss = onDismiss,
        content = {
            Column {
                Text(message, style = AppTypography.dialogBody, color = LiuliTheme.onGlass.secondary)
                Spacer(Modifier.height(12.dp))
                LiuliField(value = text, onValueChange = { text = it }, placeholder = hint, singleLine = false, minHeight = 80.dp, modifier = Modifier.fillMaxWidth())
            }
        },
    )
}
