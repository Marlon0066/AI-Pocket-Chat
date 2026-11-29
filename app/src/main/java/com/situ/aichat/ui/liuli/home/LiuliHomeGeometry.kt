package com.situ.aichat.ui.liuli.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 琉璃主页四 Tab 的排版几何（图纸 2026-09-06 卷三 §3.2 / §4.7·**全部取本表值或 token**，孤值即打回）。
 *
 * 与聊天屏的 [com.situ.aichat.ui.liuli.chat.LiuliChatGeometry] 平级：那张管聊天屏，这张管主页四页 + 玻璃底栏。
 * 派生量（[listBottomInset] / [dividerInset] / [listTop]）写成算式而非落值，让「改一处、派生跟着走」，
 * 金标由 `LiuliHomeGeometryTest` 独立反推。
 */
internal object LiuliHomeGeometry {

    // ── 大标题带 / 搜索槽 / 收起顶栏（§3.2「大标题带」·§4.2） ──────────────────────────
    /** 大标题带：顶 = 状态栏底 + 2dp、高 40。 */
    val titleTop: Dp = 2.dp
    val titleHeight: Dp = 40.dp
    /** 大标题带 ↔ 搜索槽 / 首行的呼吸。 */
    val titleGap: Dp = 12.dp
    /** 搜索槽高（pill）。 */
    val searchHeight: Dp = 38.dp
    /** 搜索槽顶 = 状态栏底 + 54（= 2 + 40 + 12）。 */
    val searchTop: Dp = titleTop + titleHeight + titleGap
    /** 有搜索槽的页：列表首行顶 = 状态栏底 + 104。 */
    val listTop: Dp = searchTop + searchHeight + titleGap
    /** 收起后的玻璃顶栏在状态栏之下的那一段高（总高 = 状态栏 + 44）。 */
    val compactBar: Dp = 44.dp
    /** 「+」圆钮视觉直径（触达 48 由 `LiuliCircleButton` 自保）；大标题右侧留 = 钮 + 缝。 */
    val plusButton: Dp = 40.dp
    val titleEndReserve: Dp = plusButton + titleGap

    // ── 屏 gutter / 列表行（§3.2「列表行」） ───────────────────────────────────────
    val gutter: Dp = 20.dp
    val rowAvatar: Dp = 54.dp
    val rowPadV: Dp = 12.dp
    /** 头像 ↔ 文字 / 通用行内小缝。 */
    val rowGap: Dp = 12.dp
    /** 分段卡里的行左右内距（卷三 §4.7：卡外左右已留 [gutter] 20，卡内行再留 16）。 */
    val rowPadH: Dp = 16.dp
    /** 光环 54 内的头像（卷三 §4.7：光环 2dp × 2）。 */
    val rowAvatarInner: Dp = 50.dp
    /** 分隔发丝起点（卡内起算·卷三 §4.7）= 16 + 54 + 12 = 82。 */
    val dividerInset: Dp = rowPadH + rowAvatar + rowGap
    /** 置顶卡与其余卡之间的间隔（卷三 §4.7）。 */
    val groupGap: Dp = 16.dp
    /** 未读丸：高 20（min 宽同值）、左右 7。 */
    val unreadHeight: Dp = 20.dp
    val unreadSidePadding: Dp = 7.dp

    // ── 玻璃底栏（双脸底栏同心琉璃与液态透镜重构 §4.2） ─────────────────────────
    val tabBar: Dp = 60.dp
    /** 屏侧边距 20dp，与主页四屏卡片视觉边缘对齐。 */
    val tabBarSide: Dp = gutter
    val tabBarBottom: Dp = 12.dp
    /** 同心内距（上/下/左/右四边等距 4dp）。 */
    val tabBarInset: Dp = 4.dp
    /** Tab 槽与同心内囊高 = 60 − 4 × 2 = 52dp（≥ 48dp 无障碍触达）。 */
    val tabSlot: Dp = tabBar - tabBarInset * 2
    val tabIcon: Dp = 22.dp
    val tabLabelGap: Dp = 2.dp
    /** 徽章：16 高 min 16 宽，贴图标右上偏移 +7 / −3。 */
    val badge: Dp = 16.dp
    val badgeOffsetX: Dp = 7.dp
    val badgeOffsetY: Dp = (-3).dp
    /** 屏底渐进柔雾带：高出底栏顶 20dp，导航栏之上总高 = 12 + 60 + 20 = 92dp。 */
    val bottomEdgeTail: Dp = 20.dp
    val bottomEdgeAboveNav: Dp = tabBarBottom + tabBar + bottomEdgeTail
    /** 列表底留白 = 12 + 60 + 12 = 84dp（不含导航栏 inset·调用方另加）。 */
    val listBottomInset: Dp = tabBarBottom + tabBar + tabBarBottom

    // ── 卡片流（§3.2「卡片」） ───────────────────────────────────────────────────
    val cardGap: Dp = 12.dp
    val cardPad: Dp = 16.dp
    /** 方卡最小高（日记 / 故事两列）。 */
    val gridCardMinHeight: Dp = 148.dp
    /** 图标块（IconTile）：40 见方、圆角 12。 */
    val tile: Dp = 40.dp
    val tileCorner: Dp = 12.dp
    /** 卡内 chevron 尺寸。 */
    val chevron: Dp = 16.dp

    // ── 联系人两列卡（卷三 §4.9·用户选甲） ──────────────────────────────────────────
    /** 光环外径 64、内头像 60（卷三 §4.9）。 */
    val contactRing: Dp = 64.dp
    val contactAvatar: Dp = 60.dp
    /** 卡内距：上 16 / 下 14 / 左右 12（卷三 §4.9）。 */
    val contactPadTop: Dp = 16.dp
    val contactPadBottom: Dp = 14.dp
    val contactPadH: Dp = 12.dp
    /** 两卡之间与两行之间的缝（卷三 §4.9）。 */
    val contactGridGap: Dp = 12.dp
    /** 头像 ↔ 名字、名字 ↔ 关系标签 ↔ 近况的行距（卷三 §4.9）。 */
    val contactNameGap: Dp = 8.dp
    val contactLineGap: Dp = 6.dp
}
