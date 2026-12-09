package com.situ.aichat.ui.chat

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.OnGlass
import com.situ.aichat.util.ContentImageStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 聊天屏的图片相关瞬态（查看器开关 + 发图入口显隐 + 查看器保存回调与内态）。
 * 暖陶与琉璃双脸共用单源，收成一个 holder 防 `ChatScreen` 继续膨胀。
 */
@Composable
internal fun rememberChatImageState(viewModel: ChatViewModel): ChatImageState =
    remember(viewModel) {
        ChatImageState(
            hasVisionFlow = viewModel.image.hasVision,
            viewerToastFlow = viewModel.image.viewerToast,
            viewerSavingFlow = viewModel.image.viewerSaving,
            onSaveImage = { path -> viewModel.image.saveToGallery(path, fromViewer = true) },
            onConsumeViewerToast = { viewModel.image.consumeViewerToast() },
        )
    }

/** 见 [rememberChatImageState]。持有只读流句柄，仅在查看器/「+」菜单打开时按需订阅。 */
@Stable
internal class ChatImageState(
    val hasVisionFlow: StateFlow<Boolean> = MutableStateFlow(false),
    val viewerToastFlow: StateFlow<String?> = MutableStateFlow(null),
    val viewerSavingFlow: StateFlow<Boolean> = MutableStateFlow(false),
    val onSaveImage: (String) -> Unit = {},
    val onConsumeViewerToast: () -> Unit = {},
) {
    /** 非空 = 全屏查看器打开中，值为原图路径。 */
    var viewerImagePath by mutableStateOf<String?>(null)
}

/** 查看器宿主：非空即开（暖陶与琉璃双脸共用），仅打开时订阅保存状态与轻提示流。 */
@Composable
internal fun ChatImageViewerHost(state: ChatImageState) {
    state.viewerImagePath?.let { path ->
        val viewerToast by state.viewerToastFlow.collectAsStateWithLifecycle()
        val viewerSaving by state.viewerSavingFlow.collectAsStateWithLifecycle()
        ChatImageViewer(
            imagePath = path,
            onDismiss = {
                state.onConsumeViewerToast()
                state.viewerImagePath = null
            },
            onSaveImage = state.onSaveImage,
            saving = viewerSaving,
            viewerToast = viewerToast,
            onConsumeViewerToast = state.onConsumeViewerToast,
        )
    }
}

private sealed interface ViewerLoadState {
    data object Loading : ViewerLoadState
    data class Ready(val bitmap: Bitmap) : ViewerLoadState
    data object Missing : ViewerLoadState
}

/**
 * 全屏图片查看器（图纸 §4.1 过审规格·暖陶与琉璃共用）：
 * 恒黑底沉浸（`#0A0908`）+ 右上 48dp 关闭圆钮 + 右下 48dp「保存」胶囊钮 +
 * 查看器独立窗口轻提示条（2.2s）+ 原图缺失优雅兜底态 + 缩放平移边界钳位。
 */
@Composable
internal fun ChatImageViewer(
    imagePath: String,
    onDismiss: () -> Unit,
    onSaveImage: ((String) -> Unit)? = null,
    saving: Boolean = false,
    viewerToast: String? = null,
    onConsumeViewerToast: () -> Unit = {},
) {
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    val loadState by produceState<ViewerLoadState>(initialValue = ViewerLoadState.Loading, imagePath) {
        val bmp = ContentImageStore.load(imagePath, ContentImageStore.CHAT_MAX_EDGE)
        value = if (bmp != null) ViewerLoadState.Ready(bmp) else ViewerLoadState.Missing
    }

    var scale by remember(imagePath) { mutableFloatStateOf(MIN_SCALE) }
    var offsetX by remember(imagePath) { mutableFloatStateOf(0f) }
    var offsetY by remember(imagePath) { mutableFloatStateOf(0f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    // 记住最近一次非空轻提示文案，确保 AnimatedVisibility 180ms 淡出期间文本仍在树中完整演完而非首帧瞬闪。
    var displayedToast by remember(imagePath) { mutableStateOf("") }
    if (viewerToast != null) displayedToast = viewerToast

    fun reset() {
        scale = MIN_SCALE
        offsetX = 0f
        offsetY = 0f
    }

    LaunchedEffect(viewerToast) {
        if (viewerToast != null) {
            delay(VIEWER_TOAST_DURATION_MS)
            onConsumeViewerToast()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(VIEWER_BACKDROP)
                .onSizeChanged { boxSize = it }
                .pointerInput(imagePath) {
                    detectTapGestures(
                        onTap = { onDismiss() },
                        onDoubleTap = {
                            if (scale > MIN_SCALE) reset() else scale = DOUBLE_TAP_SCALE
                        },
                    )
                }
                .pointerInput(imagePath) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                        if (scale > MIN_SCALE) {
                            val maxX = ((boxSize.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
                            val maxY = ((boxSize.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
                            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                            offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when (val s = loadState) {
                ViewerLoadState.Loading -> Unit
                is ViewerLoadState.Ready -> {
                    val imageBitmap = remember(s.bitmap) { s.bitmap.asImageBitmap() }
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offsetX,
                                translationY = offsetY,
                            ),
                    )
                }
                ViewerLoadState.Missing -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.s),
                        modifier = Modifier.padding(horizontal = AppSpacing.xxl),
                    ) {
                        Text(
                            text = stringResource(R.string.chat_image_missing),
                            style = AppTypography.bodyEmphasis,
                            color = OnGlass.PrimaryOnDark,
                        )
                        Text(
                            text = stringResource(R.string.chat_image_missing_sub),
                            style = AppTypography.caption,
                            color = OnGlass.SecondaryOnDarkTopBar,
                        )
                    }
                }
            }

            // 右上关闭圆钮（触达 48dp、视觉圆 40dp；水波纹严格限在 40dp 圆内防方形按压溢出）
            val closeLabel = stringResource(R.string.action_close)
            val closeInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = AppSpacing.m, end = AppSpacing.l)
                    .size(48.dp)
                    .semantics {
                        contentDescription = closeLabel
                        role = Role.Button
                    }
                    .clickable(
                        interactionSource = closeInteraction,
                        indication = null,
                        role = Role.Button,
                    ) {
                        haptics.light()
                        onDismiss()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(VIEWER_CLOSE_BG)
                        .border(0.5.dp, VIEWER_CLOSE_BORDER, CircleShape)
                        .indication(closeInteraction, LocalIndication.current),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AppActionIcons.Close,
                        contentDescription = null,
                        tint = OnGlass.PrimaryOnDark,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // 右下「保存」胶囊钮（仅 Ready 态显示，触达高 48dp、视觉高 40dp；
            // 保存期外层仍消费点击防连点穿透关窗，水波纹严丝合缝贴合 40dp 胶囊）
            if (loadState is ViewerLoadState.Ready && onSaveImage != null) {
                val saveInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(bottom = AppSpacing.xl, end = AppSpacing.xl)
                        .heightIn(min = 48.dp)
                        .semantics { if (saving) disabled() }
                        .clickable(
                            interactionSource = saveInteraction,
                            indication = null,
                            role = Role.Button,
                        ) {
                            if (!saving) {
                                haptics.light()
                                onSaveImage(imagePath)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .height(40.dp)
                            .alpha(if (saving) 0.6f else 1f)
                            .clip(CircleShape)
                            .background(VIEWER_SAVE_BG)
                            .border(0.5.dp, VIEWER_SAVE_BORDER, CircleShape)
                            .then(
                                if (saving) Modifier else Modifier.indication(saveInteraction, LocalIndication.current),
                            )
                            .padding(horizontal = AppSpacing.l),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = AppActionIcons.Download,
                            contentDescription = null,
                            tint = OnGlass.PrimaryOnDark,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(AppSpacing.s))
                        Text(
                            text = stringResource(R.string.chat_image_viewer_save),
                            style = AppTypography.label,
                            color = OnGlass.PrimaryOnDark,
                        )
                    }
                }
            }

            // 查看器独立窗口内底部轻提示条
            AnimatedVisibility(
                visible = viewerToast != null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 76.dp, start = AppSpacing.xl, end = AppSpacing.xl),
                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(VIEWER_TOAST_FADE_MS)),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(VIEWER_TOAST_FADE_MS)),
            ) {
                if (displayedToast.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(VIEWER_TOAST_BG)
                            .border(0.5.dp, VIEWER_TOAST_BORDER, CircleShape)
                            .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
                    ) {
                        Text(
                            text = displayedToast,
                            style = AppTypography.snackbarBody,
                            color = OnGlass.PrimaryOnDark,
                        )
                    }
                }
            }
        }
    }
}

/** 恒黑底：查看器有意不跟随主题（浅色主题下把照片放在白底上会互相干扰）。 */
private val VIEWER_BACKDROP = Color(0xFF0A0908)
private val VIEWER_CLOSE_BG = Color(0xB81C1916)
private val VIEWER_CLOSE_BORDER = Color(0x24FFFFFF)
private val VIEWER_SAVE_BG = Color(0xC71C1916)
private val VIEWER_SAVE_BORDER = Color(0x29FFFFFF)
private val VIEWER_TOAST_BG = Color(0xEB24201C)
private val VIEWER_TOAST_BORDER = Color(0x1FFFFFFF)
private const val MIN_SCALE = 1f
private const val MAX_SCALE = 5f
private const val DOUBLE_TAP_SCALE = 2f
private const val VIEWER_TOAST_FADE_MS = 180
/** 查看器内轻提示停留时长（图纸 §4.1 / §9 锁定常量）。 */
internal const val VIEWER_TOAST_DURATION_MS = 2_200L
