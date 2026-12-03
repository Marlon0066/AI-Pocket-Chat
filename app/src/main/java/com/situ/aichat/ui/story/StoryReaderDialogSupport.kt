package com.situ.aichat.ui.story

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.story.StoryChapterDraft
import com.situ.aichat.story.StoryEndingType
import com.situ.aichat.story.StoryTextSanitizer

// 阅读器弹层与对话框两张脸共用的纯判据与取值（故事重构卷二 §2.2 瘦身后）。

/** 结局三选的前两项：开放式 / AI 自由发挥；第三项「我来指定结局」走 onOpenEndingCustom。 */
internal val storyEndingQuickOptions: List<Pair<Int, String>> = listOf(
    R.string.story_ending_open to StoryEndingType.OPEN,
    R.string.story_ending_ai to StoryEndingType.AI,
)

/** 重写指令：空串 = 直接重写（null）。 */
internal fun storyRewriteInstruction(text: String): String? = text.ifEmpty { null }

/** 多行输入弹窗确认：trim 后交出，再关框。 */
internal fun storyDialogInputConfirm(text: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    onConfirm(text.trim())
    onDismiss()
}

/** 「上一版」正文：过 [StoryTextSanitizer] 剥历史标签与尾部元数据——生肉零泄漏。 */
@Composable
internal fun rememberStoryPrevDraftProse(draft: StoryChapterDraft): String =
    remember(draft.content) { StoryTextSanitizer.sanitize(draft.content.orEmpty()) }

/** 「上一版 · 〈旧稿标题〉」：旧稿标题缺 / 空白 → 只「上一版」。 */
@Composable
internal fun storyPrevDraftTitle(draft: StoryChapterDraft): String {
    val title = draft.title?.takeIf { it.isNotBlank() }
    return stringResource(R.string.story_prev_draft_title) + (title?.let { " · $it" } ?: "")
}
