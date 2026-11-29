package com.situ.aichat.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 页面返回与全局转场丝滑化 T1 纯逻辑测试（图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §7 T1-1..T1-4）。
 * 期望值全部按图纸 §3.1 / §4.2 / §4.3 / §4.4 规格在测试内独立复算，绝不调用被测函数回求期望。
 */
class BackCardGeometryTest {

    private val topRoutes = setOf("chats", "contacts", "moments", "profile")
    private val w = 1080f
    private val h = 2400f
    private val peelPx = 66f   // 22dp @ 3x
    private val sheetPx = 78f  // 26dp @ 3x
    private val eps = 1e-4f

    private fun assertCard(msg: String, expected: CardTransform, actual: CardTransform) {
        assertEquals("$msg scale", expected.scale, actual.scale, eps)
        assertEquals("$msg tx", expected.translationX, actual.translationX, 1e-2f)
        assertEquals("$msg ty", expected.translationY, actual.translationY, 1e-2f)
        assertEquals("$msg alpha", expected.alpha, actual.alpha, eps)
        assertEquals("$msg topLeft", expected.topLeftCornerPx, actual.topLeftCornerPx, 1e-2f)
        assertEquals("$msg topRight", expected.topRightCornerPx, actual.topRightCornerPx, 1e-2f)
        assertEquals("$msg bottomRight", expected.bottomRightCornerPx, actual.bottomRightCornerPx, 1e-2f)
        assertEquals("$msg bottomLeft", expected.bottomLeftCornerPx, actual.bottomLeftCornerPx, 1e-2f)
        assertEquals("$msg emergence", expected.edgeEmergence, actual.edgeEmergence, eps)
    }

    // ---------- T1-1 路由四族归类穷举 ----------

    @Test
    fun t1_1_四主栏互切_非手势走TabCrossfade_手势返回走LateralParallax() {
        for (from in topRoutes) {
            for (to in topRoutes) {
                assertEquals(NavTransitionFamily.TabCrossfade, resolveTransitionFamily(from, to, isPop = false, isGesture = false, topRoutes = topRoutes))
                assertEquals(NavTransitionFamily.TabCrossfade, resolveTransitionFamily(from, to, isPop = true, isGesture = false, topRoutes = topRoutes))
                assertEquals(NavTransitionFamily.LateralParallax, resolveTransitionFamily(from, to, isPop = true, isGesture = true, topRoutes = topRoutes))
            }
        }
    }

    @Test
    fun t1_1b_十条便签路由与三条剧场路由穷举及组合优先级() {
        val sheetRoutes = listOf(
            "momentCompose", "petAdoption/{characterUuid}", "petAdoption/char-1", "redeemCode",
            "apiConfig/scan", "userProfile/edit", "diaryCompose", "diaryCompose/{uuid}", "diaryCompose/diary-9",
            "character/new", "character/edit/{characterUuid}?focusVoice={focusVoice}", "character/edit/char-1?focusVoice=true",
            "memoryEdit/{characterUuid}", "memoryEdit/char-1",
        )
        for (r in sheetRoutes) {
            assertTrue("isVerticalSheetRoute($r)", isVerticalSheetRoute(r))
            assertFalse("not theater($r)", isTheaterRoute(r))
            assertEquals(NavTransitionFamily.VerticalSheet, resolveTransitionFamily("chats", r, isPop = false, isGesture = false, topRoutes = topRoutes))
            assertEquals(NavTransitionFamily.VerticalSheet, resolveTransitionFamily(r, "chats", isPop = true, isGesture = false, topRoutes = topRoutes))
            assertEquals(NavTransitionFamily.VerticalSheet, resolveTransitionFamily(r, "diaryList", isPop = true, isGesture = true, topRoutes = topRoutes))
        }

        // E8：从便签页再推入常规设置页（apiConfig），前景是 apiConfig → 进退均走 LateralParallax；回到便签页再关才走 VerticalSheet。
        assertEquals(NavTransitionFamily.LateralParallax, resolveTransitionFamily("diaryCompose", "apiConfig", isPop = false, isGesture = false, topRoutes = topRoutes))
        assertEquals(NavTransitionFamily.LateralParallax, resolveTransitionFamily("apiConfig", "diaryCompose", isPop = true, isGesture = false, topRoutes = topRoutes))
        assertEquals(NavTransitionFamily.LateralParallax, resolveTransitionFamily("apiConfig", "diaryCompose", isPop = true, isGesture = true, topRoutes = topRoutes))

        // 3 条剧场路由：无论进退、手势或按钮、哪怕另一端是聊天或便签页，一律优先走 TheaterVeil（E9）。
        for (t in listOf("world", "voiceCall/{characterUuid}", "voiceCall/char-1", "starfield/{characterUuid}", "starfield/char-1")) {
            assertTrue("isTheaterRoute($t)", isTheaterRoute(t))
            assertFalse("not sheet($t)", isVerticalSheetRoute(t))
            assertEquals(NavTransitionFamily.TheaterVeil, resolveTransitionFamily("moments", t, isPop = false, isGesture = false, topRoutes = topRoutes))
            assertEquals(NavTransitionFamily.TheaterVeil, resolveTransitionFamily(t, "moments", isPop = true, isGesture = true, topRoutes = topRoutes))
            assertEquals(NavTransitionFamily.TheaterVeil, resolveTransitionFamily(t, "chat/conv-1", isPop = false, isGesture = false, topRoutes = topRoutes))
            assertEquals(NavTransitionFamily.TheaterVeil, resolveTransitionFamily("chat/conv-1", t, isPop = true, isGesture = true, topRoutes = topRoutes))
            assertEquals(NavTransitionFamily.TheaterVeil, resolveTransitionFamily(t, "character/new", isPop = false, isGesture = false, topRoutes = topRoutes))
        }

        for (regular in listOf("chat/{conversationUuid}", "chat/c1", "settings", "apiConfig", "diaryList", "story/s1", null)) {
            assertFalse("not sheet($regular)", isVerticalSheetRoute(regular))
            assertFalse("not theater($regular)", isTheaterRoute(regular))
            assertEquals(NavTransitionFamily.LateralParallax, resolveTransitionFamily("chats", regular, isPop = false, isGesture = false, topRoutes = topRoutes))
        }
    }

    // ---------- T1-2 LateralParallax 双缘同向与两端归零 ----------

    @Test
    fun t1_2_LateralParallax左右双缘严格同向_28视差_圆角两端精确归零() {
        val tone = BackStageTone.LiuliLight
        for (p in listOf(0f, 0.15f, 0.35f, 0.5f, 0.8f, 1f)) {
            val leftEdge = familyFrame(NavTransitionFamily.LateralParallax, p, w, h, peelPx, sheetPx, tone, rightEdge = false)
            val rightEdge = familyFrame(NavTransitionFamily.LateralParallax, p, w, h, peelPx, sheetPx, tone, rightEdge = true)
            assertEquals("p=$p left==right", leftEdge, rightEdge)

            val expectedArch = if (p <= 0f || p >= 1f) 0f else sin(p.toDouble() * PI).toFloat()
            val expectedCorner = expectedArch * peelPx
            assertCard(
                "closing p=$p",
                CardTransform(translationX = p * w, topLeftCornerPx = expectedCorner, bottomLeftCornerPx = expectedCorner, edgeEmergence = expectedArch),
                leftEdge.closing,
            )
            assertCard("entering p=$p", CardTransform(translationX = -0.28f * (1f - p) * w), leftEdge.entering)
            assertEquals("veil p=$p", 0.10f * (1f - p), leftEdge.veilAlpha, eps)
            assertFalse(leftEdge.useScrimForVeil)
            assertFalse(leftEdge.drawStageUnderEntering)
        }

        val start = familyFrame(NavTransitionFamily.LateralParallax, 0f, w, h, peelPx, sheetPx, tone)
        val end = familyFrame(NavTransitionFamily.LateralParallax, 1f, w, h, peelPx, sheetPx, tone)
        assertFalse(start.closing.hasClip)
        assertFalse(end.closing.hasClip)
        assertEquals(0f, start.closing.topLeftCornerPx, 0f)
        assertEquals(0f, end.closing.topLeftCornerPx, 0f)
    }

    // ---------- T1-3 VerticalSheet 与 TheaterVeil 独立复算 + 浓度/状态栏/底栏纯函数 ----------

    @Test
    fun t1_3_VerticalSheet与TheaterVeil逐帧几何与暗纱独立复算() {
        val tone = BackStageTone.ClayDark
        for (p in listOf(0f, 0.06f, 0.2f, 0.5f, 0.85f, 1f)) {
            val sheet = familyFrame(NavTransitionFamily.VerticalSheet, p, w, h, peelPx, sheetPx, tone)
            val inFlight = p > 0f && p < 1f
            val arch = if (inFlight) sin(p.toDouble() * PI).toFloat() else 0f
            val topR = if (inFlight) min(1f, p / 0.12f) * sheetPx else 0f
            assertCard(
                "sheet closing p=$p",
                CardTransform(translationY = p * h, topLeftCornerPx = topR, topRightCornerPx = topR, edgeEmergence = arch),
                sheet.closing,
            )
            assertCard("sheet entering p=$p", CardTransform(scale = 0.965f + 0.035f * p), sheet.entering)
            assertEquals("sheet veil p=$p", 0.36f * (1f - p), sheet.veilAlpha, eps)
            assertFalse(sheet.useScrimForVeil)
            assertEquals(inFlight, sheet.drawStageUnderEntering)

            val theater = familyFrame(NavTransitionFamily.TheaterVeil, p, w, h, peelPx, sheetPx, tone)
            val expectedFade = (1f - 1.15f * p).coerceIn(0f, 1f)
            assertCard("theater closing p=$p", CardTransform(scale = 1f + 0.04f * p, alpha = expectedFade), theater.closing)
            assertFalse("剧场前景绝不裁圆角", theater.closing.hasClip)
            assertCard("theater entering p=$p", CardTransform(scale = 0.97f + 0.03f * p), theater.entering)
            assertEquals("theater veil p=$p", arch * 0.42f, theater.veilAlpha, eps)
            assertTrue(theater.useScrimForVeil)
            assertEquals(inFlight, theater.drawStageUnderEntering)
        }
    }

    @Test
    fun t1_3b_浓度表_阶段进度_底栏同步帧与状态栏35阈值纯函数() {
        assertEquals(0.10f, BackStageTone.LiuliLight.parallaxVeil, 1e-6f)
        assertEquals(0.12f, BackStageTone.LiuliLight.sheetVeil, 1e-6f)
        assertEquals(0.22f, BackStageTone.LiuliLight.theaterVeil, 1e-6f)
        assertEquals(0.26f, BackStageTone.LiuliLight.edgeShadow, 1e-6f)
        assertEquals(0.28f, BackStageTone.LiuliDark.parallaxVeil, 1e-6f)
        assertEquals(0.36f, BackStageTone.LiuliDark.sheetVeil, 1e-6f)
        assertEquals(0.42f, BackStageTone.LiuliDark.theaterVeil, 1e-6f)
        assertEquals(0.55f, BackStageTone.LiuliDark.edgeShadow, 1e-6f)
        assertEquals(0.20f, BackStageTone.ClayLight.edgeShadow, 1e-6f)
        assertEquals(0.58f, BackStageTone.ClayDark.edgeShadow, 1e-6f)
        assertEquals(BackStageTone.LiuliLight, BackStageTone.of(liuli = true, dark = false))
        assertEquals(BackStageTone.LiuliDark, BackStageTone.of(liuli = true, dark = true))
        assertEquals(BackStageTone.ClayLight, BackStageTone.of(liuli = false, dark = false))
        assertEquals(BackStageTone.ClayDark, BackStageTone.of(liuli = false, dark = true))

        assertEquals(0.4f, effectiveBackProgress(BackCardPhase.Gesture, 0.4f, 0.9f), eps)
        assertEquals(0.15f, effectiveBackProgress(BackCardPhase.Cancelled, 0.6f, 0.75f), eps)
        assertEquals(0.7f, effectiveBackProgress(BackCardPhase.Committed, 0.4f, 0.5f), eps)

        val hbParallax = homeBarFrameForUncovered(NavTransitionFamily.LateralParallax, 0.5f, "chats")
        assertEquals(-0.14f, hbParallax.translationXFraction, eps)
        assertEquals(0.5f, hbParallax.clipRightFraction, eps)
        val hbSheet = homeBarFrameForUncovered(NavTransitionFamily.VerticalSheet, 0.5f, "moments")
        assertEquals(0.9825f, hbSheet.scale, eps)
        assertEquals(0.5f, hbSheet.clipBottomFraction, eps)
        val hbTheaterEarly = homeBarFrameForUncovered(NavTransitionFamily.TheaterVeil, 0.25f, "moments")
        assertEquals(0f, hbTheaterEarly.alpha, eps)
        val hbTheater = homeBarFrameForUncovered(NavTransitionFamily.TheaterVeil, 0.5f, "moments")
        assertEquals(0.985f, hbTheater.scale, eps)
        assertEquals((0.5f - 0.35f) / 0.65f, hbTheater.alpha, eps)
        val hbTab = homeBarFrameForUncovered(NavTransitionFamily.TabCrossfade, 0.2f, "profile")
        assertEquals(0f, hbTab.translationXFraction, eps)
        assertEquals(1f, hbTab.clipRightFraction, eps)

        assertFalse(resolveStatusBarLight(0.349f, closingLight = false, enteringLight = true))
        assertTrue(resolveStatusBarLight(0.35f, closingLight = false, enteringLight = true))
        assertTrue(resolveStatusBarLight(0.20f, closingLight = true, enteringLight = false))
        assertFalse(resolveStatusBarLight(0.35f, closingLight = true, enteringLight = false))
    }

    // ---------- T1-4 动态收尾时长与不提前卸载预算 ----------

    @Test
    fun t1_4_commitDurationMs满足预算且不越导航库留存窗口() {
        for (p0 in listOf(0f, 0.15f, 0.3f, 0.5f, 0.8f, 0.96f, 1.0f)) {
            val expected = max(0, min(((1f - 0.45f * p0) * 260f).roundToInt(), ((1f - p0) * 325f - 16f).roundToInt()))
            val actual = commitDurationMs(p0)
            assertEquals("p0=$p0 exact", expected, actual)
            assertTrue("p0=$p0 >= 0", actual >= 0)
            val navHoldWindowMs = (1f - p0) * 325f
            if (p0 < 1f) assertTrue("p0=$p0 ($actual) < holdWindow ($navHoldWindowMs)", actual < navHoldWindowMs) else assertEquals(0, actual)
            if (p0 < 0.95f) assertTrue("p0=$p0 margin >= 15ms", navHoldWindowMs - actual >= 15f)
        }
        assertEquals(260, commitDurationMs(0f))
    }
}
