package com.situ.aichat.ui.liuli.contextlog

import androidx.compose.runtime.Composable
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.contextlog.ContextLogEntryScreen
import com.situ.aichat.ui.contextlog.ContextLogHomeScreen
import com.situ.aichat.ui.contextlog.ContextLogSentScreen
import com.situ.aichat.ui.liuli.designsystem.LocalAppSkin

/*
 * 状态与日志三屏选脸包装（卷二 §3.4 锁定）：与暖陶/琉璃三屏签名严格对齐，VM 默认形参不进包装。
 * 首页 / 统一详情 / 正文阅读器。旧五子页与独立设置页已退役收敛。
 */

private val liuli: Boolean @Composable get() = LocalAppSkin.current == AppSkin.LIULI

@Composable
fun SkinnedContextLogHomeScreen(
    onBack: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenApiSettings: () -> Unit = {},
    onOpenSaver: () -> Unit = {},
    onOpenPerfCollect: () -> Unit = {},
) {
    if (liuli) {
        LiuliContextLogHomeScreen(onBack, onOpenEntry, onOpenApiSettings, onOpenSaver, onOpenPerfCollect)
    } else {
        ContextLogHomeScreen(onBack, onOpenEntry, onOpenApiSettings, onOpenSaver, onOpenPerfCollect)
    }
}

@Composable
fun SkinnedContextLogEntryScreen(
    onBack: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenSent: (Long) -> Unit,
    onOpenApiSettings: () -> Unit = {},
    onOpenSaver: () -> Unit = {},
) {
    if (liuli) {
        LiuliContextLogEntryScreen(onBack, onOpenEntry, onOpenSent, onOpenApiSettings, onOpenSaver)
    } else {
        ContextLogEntryScreen(onBack, onOpenEntry, onOpenSent, onOpenApiSettings, onOpenSaver)
    }
}

@Composable
fun SkinnedContextLogSentScreen(onBack: () -> Unit) {
    if (liuli) LiuliContextLogSentScreen(onBack) else ContextLogSentScreen(onBack)
}
