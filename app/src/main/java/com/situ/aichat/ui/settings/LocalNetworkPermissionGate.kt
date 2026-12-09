package com.situ.aichat.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.data.remote.LocalNetworkPermission
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppDialogTone
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.work.BackgroundReliability

/** Android 17+ 按需局域网权限说明弹窗两态。 */
internal enum class LocalNetworkDialogStage {
    /** 首次说明并前往系统授权。 */
    Rationale,
    /** 用户拒绝或不再询问后，引导前往系统应用详情开启权限。 */
    DeniedSettings,
}

/**
 * 暖陶 / 琉璃共用的按需局域网权限门控状态机（纯状态可单测）。
 *
 * 仅在命中「Android 17+ ∧ 目标地址属局域网 ∧ 未获授权」时进入弹窗；
 * 公网、本机回环（localhost / 127.0.0.1 / ::1）及 Android 16 以下一律直接透传执行。
 */
@Stable
internal class LocalNetworkPermissionGateState(
    private val needsPermission: (String) -> Boolean,
    private val launchSystemPermission: () -> Unit,
    private val openAppSettings: () -> Unit,
) {
    var stage: LocalNetworkDialogStage? by mutableStateOf(null)
        private set

    private var pendingAction: (() -> Unit)? = null
    private var runPendingOnDismiss: Boolean = false

    fun requestIfNeeded(
        url: String,
        continueEvenIfDenied: Boolean = false,
        action: () -> Unit,
    ) {
        if (!needsPermission(url)) {
            action()
            return
        }
        pendingAction = action
        runPendingOnDismiss = continueEvenIfDenied
        stage = LocalNetworkDialogStage.Rationale
    }

    fun confirmGrant() {
        stage = null
        launchSystemPermission()
    }

    fun onSystemPermissionResult(granted: Boolean) {
        if (granted) {
            val action = pendingAction
            pendingAction = null
            runPendingOnDismiss = false
            stage = null
            action?.invoke()
        } else {
            stage = LocalNetworkDialogStage.DeniedSettings
        }
    }

    fun openSettings() {
        openAppSettings()
        dismiss()
    }

    fun dismiss() {
        val action = if (runPendingOnDismiss) pendingAction else null
        stage = null
        pendingAction = null
        runPendingOnDismiss = false
        action?.invoke()
    }
}

@Composable
internal fun rememberLocalNetworkPermissionGate(): LocalNetworkPermissionGateState {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<LocalNetworkPermissionGateState>(1) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        holder[0]?.onSystemPermissionResult(granted)
    }
    return remember(context, launcher) {
        LocalNetworkPermissionGateState(
            needsPermission = { url -> LocalNetworkPermission.needsRequestForUrl(context, url) },
            launchSystemPermission = {
                // 旋屏或离场瞬间 launcher 可能已反注册，安全兜底避免 IllegalStateException 闪退。
                try {
                    launcher.launch(LocalNetworkPermission.PERMISSION)
                } catch (_: IllegalStateException) {
                    holder[0]?.dismiss()
                }
            },
            openAppSettings = { BackgroundReliability.openAppDetailsSettings(context) },
        ).also { holder[0] = it }
    }
}

/** 暖陶按需局域网权限说明弹窗（复用 [AppDialog]，零新造控件）。 */
@Composable
internal fun WarmLocalNetworkPermissionDialog(gate: LocalNetworkPermissionGateState) {
    when (gate.stage) {
        null -> Unit
        LocalNetworkDialogStage.Rationale -> AppDialog(
            onDismissRequest = gate::dismiss,
            title = stringResource(R.string.local_net_perm_dialog_title),
            body = stringResource(R.string.local_net_perm_dialog_body),
            confirmText = stringResource(R.string.local_net_perm_dialog_confirm),
            confirmTone = AppDialogTone.Primary,
            onConfirm = gate::confirmGrant,
            dismissText = stringResource(R.string.local_net_perm_dialog_dismiss),
            onDismiss = gate::dismiss,
        )
        LocalNetworkDialogStage.DeniedSettings -> AppDialog(
            onDismissRequest = gate::dismiss,
            title = stringResource(R.string.local_net_perm_dialog_title),
            body = stringResource(R.string.local_net_perm_denied_body),
            confirmText = stringResource(R.string.local_net_perm_open_settings),
            confirmTone = AppDialogTone.Primary,
            onConfirm = gate::openSettings,
            dismissText = stringResource(R.string.local_net_perm_dialog_dismiss),
            onDismiss = gate::dismiss,
        )
    }
}

/**
 * 琉璃按需局域网权限说明弹窗（复用 [LiuliDialog]，零新造控件）。
 * ⚠️ 调用方必须将本弹窗置于 `LiuliPage { ... }` 内容层内以获得跨窗口真玻璃（PITFALLS §2 #25）。
 */
@Composable
internal fun LiuliLocalNetworkPermissionDialog(gate: LocalNetworkPermissionGateState) {
    when (gate.stage) {
        null -> Unit
        LocalNetworkDialogStage.Rationale -> LiuliDialog(
            onDismissRequest = gate::dismiss,
            title = stringResource(R.string.local_net_perm_dialog_title),
            body = stringResource(R.string.local_net_perm_dialog_body),
            confirmText = stringResource(R.string.local_net_perm_dialog_confirm),
            confirmDanger = false,
            onConfirm = gate::confirmGrant,
            dismissText = stringResource(R.string.local_net_perm_dialog_dismiss),
            onDismiss = gate::dismiss,
        )
        LocalNetworkDialogStage.DeniedSettings -> LiuliDialog(
            onDismissRequest = gate::dismiss,
            title = stringResource(R.string.local_net_perm_dialog_title),
            body = stringResource(R.string.local_net_perm_denied_body),
            confirmText = stringResource(R.string.local_net_perm_open_settings),
            confirmDanger = false,
            onConfirm = gate::openSettings,
            dismissText = stringResource(R.string.local_net_perm_dialog_dismiss),
            onDismiss = gate::dismiss,
        )
    }
}

/** 模型目录错误展示文案解析：局域网缺权限走双语资源，其余沿用服务端脱敏错误。 */
@Composable
internal fun resolveCatalogErrorText(catalogState: ModelCatalogUiState): String? {
    val failed = catalogState as? ModelCatalogUiState.Failed
    if (failed?.isLocalNetworkPermissionDenied == true) {
        return stringResource(R.string.local_net_perm_chat_error)
    }
    return catalogState.error
}
