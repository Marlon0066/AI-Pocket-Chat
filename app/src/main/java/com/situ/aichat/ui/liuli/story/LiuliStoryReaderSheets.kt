package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.story.StoryChapterDraft
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliSheetShell
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.story.PROSE_MAX_HEIGHT
import com.situ.aichat.ui.story.rememberStoryPrevDraftProse
import com.situ.aichat.ui.story.storyPrevDraftTitle

/** 琉璃「上一版」只读回翻弹层（卷二 §2.2：已移除退役自由输入弹层）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliStoryPreviousDraftSheet(draft: StoryChapterDraft, onRestore: () -> Unit, onDismiss: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    val prose = rememberStoryPrevDraftProse(draft)
    LiuliSheetShell(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        title = storyPrevDraftTitle(draft),
        subtitle = stringResource(R.string.story_prev_draft_sub),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                prose,
                style = AppTypography.body,
                fontFamily = FontFamily.Serif,
                color = LiuliTheme.onGlass.primary,
                modifier = Modifier.fillMaxWidth().heightIn(max = PROSE_MAX_HEIGHT).verticalScroll(rememberScrollState()),
            )
            LiuliButton(onClick = { confirming = true }, style = LiuliButtonStyle.Prominent, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.story_prev_draft_restore))
            }
        }
    }
    if (confirming) {
        LiuliDialog(
            onDismissRequest = { confirming = false },
            title = stringResource(R.string.story_prev_draft_confirm_title),
            body = stringResource(R.string.story_prev_draft_confirm_msg),
            confirmText = stringResource(R.string.story_prev_draft_confirm_action),
            onConfirm = { confirming = false; onRestore() },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { confirming = false },
        )
    }
}
