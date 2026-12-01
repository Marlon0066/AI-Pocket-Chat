package com.situ.aichat.ui.chat

import androidx.compose.ui.geometry.Rect

/**
 * 气泡窗口坐标的非快照持有对象（图纸 2026-11-29 §2.1 / E9）：
 * 仅在 `onGloballyPositioned` 中写入、在长按菜单回调中读取，组合期永不读取。
 * 替代 `mutableStateOf(Rect.Zero)`，彻底消除键盘滑升与列表滚动期每帧数百次无效快照写。
 */
internal class MessageBoundsHolder {
    var rect: Rect = Rect.Zero
}
