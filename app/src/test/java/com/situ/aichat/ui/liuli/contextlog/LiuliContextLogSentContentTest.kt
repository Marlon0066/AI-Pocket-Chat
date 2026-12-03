package com.situ.aichat.ui.liuli.contextlog

import androidx.compose.runtime.Composable
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.contextlog.ContextLogReaderUiState
import com.situ.aichat.ui.contextlog.LogSentContentCases
import com.situ.aichat.ui.contextlog.model.LogReaderSearch
import com.situ.aichat.ui.contextlog.model.LogSentMessage
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** T2-8（状态与日志重构·卷二）：琉璃美化正文阅读器跑与暖陶同一批用例，验证 1:1 功能齐平。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
internal class LiuliContextLogSentContentTest : LogSentContentCases() {
    override val skin = AppSkin.LIULI

    @Composable
    override fun Content(
        state: ContextLogReaderUiState,
        search: LogReaderSearch?,
        onEnableDetail: () -> Unit,
        onQueryChange: (String) -> Unit,
        onCopyMessage: (LogSentMessage) -> Unit,
        onCopyRawJson: (String) -> Unit,
        onCopyAll: () -> Unit,
    ) = LiuliContextLogSentContent(
        state = state,
        search = search,
        onBack = {},
        onEnableDetail = onEnableDetail,
        onQueryChange = onQueryChange,
        onCopyMessage = onCopyMessage,
        onCopyRawJson = onCopyRawJson,
        onCopyAll = onCopyAll,
    )
}
