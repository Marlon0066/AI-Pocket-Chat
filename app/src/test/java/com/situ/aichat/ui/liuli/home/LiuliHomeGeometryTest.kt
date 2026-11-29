package com.situ.aichat.ui.liuli.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-4：主页几何与同心底栏派生算式金标（双脸底栏同心琉璃与液态透镜重构 §7 T1-4 · §4.2）。
 * 全部期望数字独立手打，不回读实现常量相加，任何一处落值被悄悄改动都会红。
 */
class LiuliHomeGeometryTest {

    @Test fun 列表底留白等于底栏离屏底加栏高加呼吸() {
        // §4.2：末条底 ≥ 底栏顶 + 12；底栏 = 离屏底 12 + 栏高 60 → 84dp。
        assertEquals((12 + 60 + 12).dp, LiuliHomeGeometry.listBottomInset)
    }

    @Test fun 分隔发丝起点等于卡内行距加头像加缝() {
        assertEquals((16 + 54 + 12).dp, LiuliHomeGeometry.dividerInset)
    }

    @Test fun 卷三分段卡与联系人卡的几何() {
        assertEquals(16.dp, LiuliHomeGeometry.rowPadH)
        assertEquals(50.dp, LiuliHomeGeometry.rowAvatarInner)
        assertEquals(16.dp, LiuliHomeGeometry.groupGap)
        assertEquals(64.dp, LiuliHomeGeometry.contactRing)
        assertEquals(60.dp, LiuliHomeGeometry.contactAvatar)
        assertEquals(16.dp, LiuliHomeGeometry.contactPadTop)
        assertEquals(14.dp, LiuliHomeGeometry.contactPadBottom)
        assertEquals(12.dp, LiuliHomeGeometry.contactPadH)
        assertEquals(12.dp, LiuliHomeGeometry.contactGridGap)
        assertEquals(8.dp, LiuliHomeGeometry.contactNameGap)
        assertEquals(6.dp, LiuliHomeGeometry.contactLineGap)
    }

    @Test fun 同心底栏与屏底渐进柔雾带几何() {
        assertEquals(60.dp, LiuliHomeGeometry.tabBar)
        assertEquals(20.dp, LiuliHomeGeometry.tabBarSide)
        assertEquals(12.dp, LiuliHomeGeometry.tabBarBottom)
        assertEquals(4.dp, LiuliHomeGeometry.tabBarInset)
        assertEquals(52.dp, LiuliHomeGeometry.tabSlot)
        assertTrue("槽必须 ≥ 48 触达", LiuliHomeGeometry.tabSlot >= 48.dp)
        assertEquals(22.dp, LiuliHomeGeometry.tabIcon)
        assertEquals(2.dp, LiuliHomeGeometry.tabLabelGap)
        assertEquals(16.dp, LiuliHomeGeometry.badge)
        assertEquals(7.dp, LiuliHomeGeometry.badgeOffsetX)
        assertEquals((-3).dp, LiuliHomeGeometry.badgeOffsetY)
        assertEquals(20.dp, LiuliHomeGeometry.bottomEdgeTail)
        assertEquals((12 + 60 + 20).dp, LiuliHomeGeometry.bottomEdgeAboveNav)
    }

    @Test fun 列表首行顶等于标题带加搜索槽各自的缝() {
        assertEquals((2 + 40 + 12).dp, LiuliHomeGeometry.searchTop)
        assertEquals((2 + 40 + 12 + 38 + 12).dp, LiuliHomeGeometry.listTop)
    }
}
