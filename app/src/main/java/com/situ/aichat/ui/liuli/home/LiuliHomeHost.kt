package com.situ.aichat.ui.liuli.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.liuli.designsystem.LocalAppSkin
import com.situ.aichat.ui.liuli.glass.LiuliGlassHost

/**
 * 主页壳的选脸点（图纸 2026-09-06 卷三 A-2 · 双脸底栏重构退役缩丸后简化）：
 *
 * - **暖陶** = `Box(modifier) { content(); bottomBar() }`——一层都不取景，与暖陶结构完全一致。
 * - **琉璃** = 统一玻璃宿主（[LiuliGlassHost]·[active] 门控·底栏外层玻璃靠它拿身后内容）。
 */
@Composable
fun LiuliHomeHost(
    active: Boolean,
    bottomBar: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    if (LocalAppSkin.current == AppSkin.LIULI) {
        LiuliGlassHost(
            modifier = modifier,
            active = active,
            content = content,
            overlay = bottomBar,
        )
    } else {
        Box(modifier) {
            content()
            bottomBar()
        }
    }
}
