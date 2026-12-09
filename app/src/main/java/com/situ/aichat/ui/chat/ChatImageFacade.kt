package com.situ.aichat.ui.chat

import android.content.Context
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ChatVisionMode
import com.situ.aichat.data.local.entity.resolveChatVisionMode
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ApiFunctionRouter
import com.situ.aichat.util.GallerySaver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 聊天屏的图片能力面（自 [ChatViewModel] 抽出）：
 * - 三态视觉模式 [visionMode]（`NATIVE_VISION` / `BRIDGE_VISION` / `NONE`）与发图入口显隐 [hasVision]；
 * - 「保存到相册」双路路由：气泡长按走聊天页 [infoToastFlow]（暖陶/琉璃双脸复用单源 SnackbarHost），
 *   全屏查看器内保存走独立窗口 [viewerToast] + [viewerSaving] 防连点（避免被 Dialog 遮住）。
 */
internal class ChatImageFacade(
    private val scope: CoroutineScope,
    private val appContext: Context,
    apiConfigRepo: ApiConfigRepository,
    functionRouter: ApiFunctionRouter,
    private val infoToastFlow: MutableStateFlow<String?>? = null,
) {
    /** 当前聊天的视觉能力模式（CHAT 或 IMAGE_UNDERSTANDING 任一有视觉即开放线上照片入口）。 */
    val visionMode: StateFlow<ChatVisionMode> = combine(
        functionRouter.assignments,
        apiConfigRepo.observeAll(),
        apiConfigRepo.observeActive(),
    ) { assignments, all, active ->
        resolveChatVisionMode(
            chatAssignedUuid = assignments[ApiFunction.CHAT],
            imageAssignedUuid = assignments[ApiFunction.IMAGE_UNDERSTANDING],
            all = all,
            active = active,
        )
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), ChatVisionMode.NONE)

    val hasVision: StateFlow<Boolean> = visionMode
        .map { it != ChatVisionMode.NONE }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    fun consumeToast() { _toast.value = null }

    private val _viewerToast = MutableStateFlow<String?>(null)
    val viewerToast: StateFlow<String?> = _viewerToast.asStateFlow()

    fun consumeViewerToast() { _viewerToast.value = null }

    private val _viewerSaving = MutableStateFlow(false)
    val viewerSaving: StateFlow<Boolean> = _viewerSaving.asStateFlow()

    /**
     * 保存原图至系统相册（`Pictures/AI Pocket Chat`）。
     * @param fromViewer true = 在全屏查看器 Dialog 内点击，结果路由至 [viewerToast] 并加防连点锁；
     *                   false = 气泡长按菜单点击，结果路由至聊天页单源 [infoToastFlow]。
     */
    fun saveToGallery(imagePath: String?, fromViewer: Boolean = false) {
        if (fromViewer && _viewerSaving.value) return
        scope.launch {
            if (fromViewer) _viewerSaving.value = true
            try {
                val ok = GallerySaver.saveImage(appContext, imagePath)
                val msg = appContext.getString(
                    if (ok) R.string.chat_image_saved else R.string.chat_image_save_to_gallery_failed,
                )
                if (fromViewer) {
                    _viewerToast.value = msg
                } else if (infoToastFlow != null) {
                    infoToastFlow.value = msg
                } else {
                    _toast.value = msg
                }
            } finally {
                if (fromViewer) _viewerSaving.value = false
            }
        }
    }
}
