package com.situ.aichat.ui.liuli.contextlog

import androidx.compose.runtime.Composable
import com.situ.aichat.data.local.entity.LogEntryEntity
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.contextlog.ContextLogEntryUiState
import com.situ.aichat.ui.contextlog.LogEntryContentCases
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** T2-6（状态与日志重构·卷二）：琉璃统一详情页跑与暖陶同一批用例，验证 1:1 功能齐平。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
internal class LiuliContextLogEntryContentTest : LogEntryContentCases() {
    override val skin = AppSkin.LIULI

    @Composable
    override fun Content(
        state: ContextLogEntryUiState,
        onOpenEntry: (Long) -> Unit,
        onOpenSent: (Long) -> Unit,
        onOpenApiSettings: () -> Unit,
        onOpenSaver: () -> Unit,
        onCopyText: (String) -> Unit,
        onCopyDiag: (LogEntryEntity) -> Unit,
        onExportReplay: (LogEntryEntity) -> Unit,
        onEnableDetail: () -> Unit,
    ) = LiuliContextLogEntryContent(
        state = state,
        onBack = {},
        onOpenEntry = onOpenEntry,
        onOpenSent = onOpenSent,
        onOpenApiSettings = onOpenApiSettings,
        onOpenSaver = onOpenSaver,
        onCopyText = onCopyText,
        onCopyDiag = onCopyDiag,
        onExportReplay = onExportReplay,
        onEnableDetail = onEnableDetail,
    )
}
