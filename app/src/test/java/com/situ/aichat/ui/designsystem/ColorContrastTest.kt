package com.situ.aichat.ui.designsystem

import androidx.compose.ui.graphics.Color
import com.situ.aichat.ui.diary.toneColor
import com.situ.aichat.ui.offline.MeetingSky
import com.situ.aichat.ui.offline.MeetingSkyTextBands
import com.situ.aichat.ui.offline.OfflineMoodKind
import com.situ.aichat.ui.offline.SKY_GLOW_BANDS
import com.situ.aichat.ui.offline.SkyBucket
import com.situ.aichat.ui.offline.SkySpec
import com.situ.aichat.ui.offline.SkyWeather
import androidx.compose.ui.graphics.lerp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fable-5 配色对比度看门（设计语言 §1.4·WCAG 2.2 唯一 gate·正文 4.5:1）。枚举所有「文字×底」组合，
 * 浅/深双档都断言 ≥4.5。**2026-06-13 决议背景**：白字 on 陶土玫 #BE8A76 实测仅 2.96:1（设计语言原估
 * 「≈4.6」有误），故浅档气泡/填充文字改深墨（微信式）、时间戳等功能小字用 text.secondary（tertiary 降为
 * 纯装饰）、陶土色文字用功能深档 accent.text #9A5B3E。**深陶+白字拍板（同日补充）**：深档气泡/主钮渐变
 * 换深陶 #9A5B3E→#8A4E33 配暖白 #F5EFEA（避开中间调死区）——本测把这些落值钉成回归网。
 */
class ColorContrastTest {

    /** 14sp 字框在 40dp 钮里居中 → glyph 带占钮高这一段（用于釉烧主钮的取样口径·见 [glazeGlyphFloor]）。 */
    private companion object {
        const val GLYPH_BAND_TOP = 0.325f
        const val GLYPH_BAND_BOTTOM = 0.675f
    }

    /**
     * 釉烧主钮上「文字实际接触的最暗背景」——**不是纯底段**。
     *
     * 派生底段（`lerp(gradientEnd, 影墨, 10%)`）是胶囊**最下缘那一线**；而 14sp 字框在 40dp 钮里居中，
     * glyph 带约占钮高 [GLYPH_BAND_TOP]–[GLYPH_BAND_BOTTOM]，其最暗处在带的**下缘**。取该点看门。
     *
     * **口径由图纸作者定于 R1 复核（2026-09-05）**：施工期 §9 锁死了混合比例、REDLINES §4 又要求新「文字×底」
     * 进本测试，两条对撞——施工方无权自造几何取样口径，故当时落值先行、断言后补（施工日志 D-1 / R1 🟡-1）。
     * 实测最暗点 4.595:1（暖陶浅档·四套主题里最紧的一档），纯底段则是 4.18 —— 差别正来自这个几何。
     */
    private fun glazeGlyphFloor(c: AppColors): Color {
        val mid = c.accent.gradientEnd
        val bottom = lerp(
            mid,
            if (c.isDark) Color.Black else AppElevation.shadowInk,
            if (c.isDark) AppPorcelain.GLAZE_BOTTOM_MIX_DARK else AppPorcelain.GLAZE_BOTTOM_MIX_LIGHT,
        )
        val t = (GLYPH_BAND_BOTTOM - AppPorcelain.GLAZE_MID_STOP) / (1f - AppPorcelain.GLAZE_MID_STOP)
        return lerp(mid, bottom, t)
    }

    private fun checkScheme(c: AppColors, name: String) {
        val body = 4.5 // 正文/功能文字
        // 文字三级（tertiary 纯装饰不测文字对比）× 各表面
        assertContrast(c.text.primary, c.surface.base, body, "$name text.primary×base")
        assertContrast(c.text.primary, c.surface.raised, body, "$name text.primary×raised")
        assertContrast(c.text.secondary, c.surface.base, body, "$name text.secondary×base")
        assertContrast(c.text.secondary, c.surface.raised, body, "$name text.secondary×raised")
        assertContrast(c.text.secondary, c.surface.sunken, body, "$name text.secondary×sunken")
        // 卡壳呼吸白底停（appCardSurface 浅档底停 = lerp(raised, base, 0.35f)·全局卡片承托推广落点）：
        // 正文/次要两级文字都验（此前只有 economy.gold×breathe 一对·本卷卡壳内容主要是这两级）。
        assertContrast(c.text.primary, over(c.surface.base, 0.35f, c.surface.raised), body, "$name card.text.primary×breathe")
        assertContrast(c.text.secondary, over(c.surface.base, 0.35f, c.surface.raised), body, "$name card.text.secondary×breathe")
        // 气泡上的字（worst case = 渐变两 stop 都验·浅档深墨/深档暖白）
        assertContrast(c.bubble.onUser, c.bubble.userStart, body, "$name bubble.onUser×userStart")
        assertContrast(c.bubble.onUser, c.bubble.userEnd, body, "$name bubble.onUser×userEnd")
        // 釉烧主行动钮（AppButton Primary·2026-09-05 过审）三段渐变上的字/图标。
        // 顶段/腰段就是既有的 gradientStart / gradientEnd（与气泡同源）；**第三段是釉烧新增的派生底段**。
        assertContrast(c.text.onAccent, c.accent.gradientStart, body, "$name onAccent×gradientStart")
        assertContrast(c.text.onAccent, c.accent.gradientEnd, body, "$name onAccent×gradientEnd")
        assertContrast(c.text.onAccent, glazeGlyphFloor(c), body, "$name onAccent×釉烧 glyph 带下缘")
        // 陶土填充上的文字 + 陶土色文字 on 底（功能深档）
        // 也是琉璃卷三底栏徽章 / 列表未读丸的字底对（A-16：accent.primary 实底 + 昼白夜墨的 onPrimary 字；
        // 图纸点名的 text.onAccent 两档都是白，夜档只有 3.48 —— 见卷三图纸 §11 D-2）。
        assertContrast(c.accent.onPrimary, c.accent.primary, body, "$name accent.onPrimary×primary（含徽章 / 未读丸字）")
        assertContrast(c.accent.text, c.surface.base, body, "$name accent.text×base")
        assertContrast(c.accent.text, c.surface.raised, body, "$name accent.text×raised")
        // 选中态软填充容器上的字（= M3 primaryContainer↔onPrimaryContainer 对·按钮族重构 2026-06-19）
        assertContrast(c.accent.onContainer, c.accent.container, body, "$name accent.onContainer×container")
        // 白瓷药丸面上的字（材质升级「白瓷药丸」2026-09-03·[AppPorcelain] / [porcelainThumb]）：分段控件选中段
        // 与选择标签选中态的**实际底色已不再是 accent.container**，而是 surface.glaze→glazeShade 纵向渐变。
        // worst case 取「离字最近的那个 stop」——浅档字深故取更暗的 glazeShade、深档字亮故取更亮的 glaze。
        assertContrast(c.accent.onContainer, c.surface.glaze, body, "$name accent.onContainer×glaze")
        assertContrast(c.accent.onContainer, c.surface.glazeShade, body, "$name accent.onContainer×glazeShade")
        // 经济金文字（= ST8 结局档案卡「结局类型徽章」金字·徽章无填充金字直接 on base·金@0.1 填充实测仅 4.02:1<4.5 故改金边）
        assertContrast(c.economy.gold, c.surface.base, body, "$name economy.gold×base")
        // status 双档（功能深档文字 × 装饰浅档底）
        assertContrast(c.status.onWarning, c.status.warningContainer, body, "$name status.warning")
        assertContrast(c.status.onSuccess, c.status.successContainer, body, "$name status.success")
        assertContrast(c.status.onError, c.status.errorContainer, body, "$name status.error")
        assertContrast(c.status.onInfo, c.status.infoContainer, body, "$name status.info")
        // 实底警示按钮（[AppButtonStyle.Warning]·破坏性确认 CTA）：暖白字 on 深琥珀实底·深浅双档 ≥4.5（修原深色「白字 on 浅琥珀 ≈1.6:1」bug）
        assertContrast(c.status.onWarningSolid, c.status.warningSolid, body, "$name status.warningSolid")
        // 危险文字钮（[AppButton] danger=true·error 色 on 表面·非 errorContainer·按钮族 Phase 2 chunk B）
        assertContrast(c.status.onError, c.surface.base, body, "$name danger.onError×base")
        assertContrast(c.status.onError, c.surface.raised, body, "$name danger.onError×raised")
        // 圈子枢纽 Hero：恒深陶填充上的暖白字（两 stop 都验·契约 §4）
        assertContrast(c.accent.onDeep, c.accent.deepStart, body, "$name accent.onDeep×deepStart")
        assertContrast(c.accent.onDeep, c.accent.deepEnd, body, "$name accent.onDeep×deepEnd")
        // 圈子枢纽分色 IconTile：同族功能深档图标 × 浅 tile（emotion.X@alpha over raised·图标 ≥3:1）
        val icon = 3.0
        assertContrast(c.emotion.calmInk, over(c.emotion.calm, EmotionTileAlpha, c.surface.raised), icon, "$name emotion.calmInk×tile")
        assertContrast(c.emotion.sadInk, over(c.emotion.sad, EmotionTileAlpha, c.surface.raised), icon, "$name emotion.sadInk×tile")
        assertContrast(c.emotion.shyInk, over(c.emotion.shy, EmotionTileAlpha, c.surface.raised), icon, "$name emotion.shyInk×tile")
        // 步进器（[AppStepper] 凹槽药丸·按钮族 Phase 2 chunk D）：值 onContainer 文字 + +/− accent.text 图标 on sunken 凹槽
        assertContrast(c.accent.onContainer, c.surface.sunken, body, "$name stepper.value×sunken")
        assertContrast(c.accent.text, c.surface.sunken, icon, "$name stepper.icon×sunken")
        // 朋友圈评论小笺（MOMENTS_FEED §2.1/§4）：「查看全部 N 条评论」深陶**文字**直落 sunken 内衬——
        // 比上行 stepper 图标档（3.0）更严，按文字档看门（浅档实测 4.53 压线过·未来调色跌破先在此红）。
        assertContrast(c.accent.text, c.surface.sunken, body, "$name moment.viewAll×sunken")
        // 「我」页 v2 主角卡（PROFILE 契约 §9.2）：昵称 primary × 陶土 container 染底；统计数字/编辑/bio 用
        // onContainer（×container 对已在上方「选中态软填充」断言覆盖——accent.text 实测 4.06 不达标被本测打回）。
        // 呼吸染底两 stop 的 worst-case = 纯 container（另一 stop 向 raised 提亮只会拉大浅档对比、深档同理）。
        assertContrast(c.text.primary, c.accent.container, body, "$name profile.hero name×container")
        // 「我」页 v2 资产格：金数字 on 呼吸白两 stop（顶=纯 raised·底=向 base 靠 35%）都 ≥4.5。
        assertContrast(c.economy.gold, c.surface.raised, body, "$name profile.gold×raised")
        assertContrast(c.economy.gold, over(c.surface.base, 0.35f, c.surface.raised), body, "$name profile.gold×breathe")
        // 「我」页 v2 图标块（图标 ≥3:1）：陶土深档 over 陶土 tint / 金深档 over 金 tint（tile alpha 与实现单源）。
        assertContrast(c.accent.text, over(c.accent.primary, com.situ.aichat.ui.profile.ProfileTileAlphaClay, c.surface.raised), icon, "$name profile.tile.clay")
        assertContrast(c.economy.gold, over(c.economy.goldGradientStart, com.situ.aichat.ui.profile.ProfileTileAlphaGold, c.surface.raised), icon, "$name profile.tile.gold")
        // 红包纪念卡（拆开态·R 阶段）：楷体祝福/单位/日期 × 纸卡两 stop（正文 ≥4.5）
        assertContrast(c.economy.onKeepsake, c.economy.keepsakeCardStart, body, "$name keepsake.onKeepsake×cardStart")
        assertContrast(c.economy.onKeepsake, c.economy.keepsakeCardEnd, body, "$name keepsake.onKeepsake×cardEnd")
        // 节日红印上的反白字（小字 ≥4.5）
        assertContrast(c.economy.onKeepsakeStamp, c.economy.keepsakeStamp, body, "$name keepsake.stamp")
        // 金额金属渐变（大号 display·大字 3:1）：两 stop × 纸卡相近 stop 都验 worst-case
        assertContrast(c.economy.keepsakeAmountStart, c.economy.keepsakeCardEnd, icon, "$name keepsake.amountStart×card")
        assertContrast(c.economy.keepsakeAmountEnd, c.economy.keepsakeCardStart, icon, "$name keepsake.amountEnd×card")
        // 日记心情 tint（R1·心情日历格/详情洇染头/撰写选中胶囊）：text.primary × 5 情绪原型@moodTintAlpha
        // over base/raised 都验（tint 上功能文字**只许 primary**——secondary 在浅档 anger tint 上实测 <4.5）。
        val moodAlpha = com.situ.aichat.ui.diary.moodTintAlpha(c.isDark)
        listOf(
            "joy" to c.emotion.joy, "calm" to c.emotion.calm, "sad" to c.emotion.sad,
            "shy" to c.emotion.shy, "anger" to c.emotion.anger,
        ).forEach { (tone, e) ->
            assertContrast(c.text.primary, over(e, moodAlpha, c.surface.base), body, "$name diary.mood.$tone×base")
            assertContrast(c.text.primary, over(e, moodAlpha, c.surface.raised), body, "$name diary.mood.$tone×raised")
        }
        // 日记心情邮票日期小字（J4·契约 §4·实测详见图纸 §11 D-J4）：邮票底 = tint@0.22 叠在洇染 wash 之上（wash =
        // diaryMoodTint = 情绪原型色@moodTintAlpha 真实值·非图纸 0.20 乐观近似），底 surface.base。text.secondary 在此
        // 普遍跌破（图纸 0.20 模型下 12 心情已 9 枚 <4.5·真实 0.55 wash 更差）→ 邮票日期字统一用 text.primary
        //（同 [com.situ.aichat.ui.diary.DiaryMoodPalette]「tint 上功能文字一律 primary」房规）·本测按真实渲染口径断言 primary≥4.5·12 心情逐个×4 配色。
        val moodAlphaStamp = com.situ.aichat.ui.diary.moodTintAlpha(c.isDark)
        com.situ.aichat.ui.diary.DIARY_MOODS.forEach { mood ->
            val tone = com.situ.aichat.ui.diary.diaryMoodTone(mood.emoji)
            if (tone != null) {
                val e = c.emotion.toneColor(tone)
                val stampBg = over(e, 0.22f, over(e, moodAlphaStamp, c.surface.base))
                assertContrast(c.text.primary, stampBg, body, "$name diary.stamp.${mood.emoji}")
            }
        }
        // 「我们的日子」卷三（图纸 §7 T1-6·提案 D-11·R1 🟡-1 裁决后）：月格里凡落在热度填充上的文字一律深墨
        // （日数 + 强调副行都是 text.primary·设计语言 §1.4「陶土填充上的文字一律深墨」）；陶土功能深档只用在无填充格上
        // （accent.text × surface.base 已由上方通用断言覆盖）。原「accent.text × heat3」组合自 R1 起代码中不再存在。
        assertContrast(c.text.primary, c.ourDays.heat1, body, "$name ourDays.text.primary×heat1")
        assertContrast(c.text.primary, c.ourDays.heat2, body, "$name ourDays.text.primary×heat2")
        assertContrast(c.text.primary, c.ourDays.heat3, body, "$name ourDays.text.primary×heat3")
    }

    @Test fun lightScheme_meetsWcag() = checkScheme(LightAppColors, "light")

    @Test fun darkScheme_meetsWcag() = checkScheme(DarkAppColors, "dark")

    @Test fun liuliLightScheme_meetsWcag() = checkScheme(LiuliLightAppColors, "liuli-light")

    @Test fun liuliDarkScheme_meetsWcag() = checkScheme(LiuliDarkAppColors, "liuli-dark")

    /**
     * 故事阅读器**纸面** feature token（D8·契约 §6.4；2026-08-03 心情视觉层退役后只剩中性双档）：
     * 浅 / 深两档下正文文字色（[com.situ.aichat.ui.story.StoryReaderLayout.textColor]）对每个渐变 stop ≥4.5。
     * 纸面与 App 主题正交（不随暖中性 / 青花变），故只按 isDark 单轴取档。
     * 文字带 alpha（白字 0.88）先合成到 stop 上再验。
     */
    @Test fun storyMoodPalette_meetsWcag_bothModes() {
        val body = 4.5
        listOf(false, true).forEach { isDark ->
            val mode = if (isDark) "dark" else "light"
            val textColor = com.situ.aichat.ui.story.StoryReaderLayout.textColor(isDark)
            com.situ.aichat.ui.story.StoryMoodPalette.colors(isDark).forEachIndexed { i, stop ->
                // 文字实际渲染 = textColor（白字带 0.88 alpha）以自身 alpha 覆于该 stop 上。
                val onStop = over(textColor, textColor.alpha, stop)
                assertContrast(onStop, stop, body, "story.paper[$i] $mode")
            }
        }
    }

    /**
     * T1-4（故事重构卷二 §4.1 / §7）：极简章末推进卡与「↓ 新内容」浮标在浅/深双档下全部文字均达 WCAG ≥ 4.5:1。
     * 覆盖：`cardSurfaceColor` 上主标题 `textColor`、`cardSecondaryTextColor`、「换回上一版」高亮 `menuAccentColor`、
     * 以及实底主按钮与「↓ 新内容」胶囊（`onAccentTextColor` 覆于 `menuAccentColor`）。
     */
    @Test fun storyMinimalContinueCard_andNewContentPill_meetWcag_bothModes() {
        val layout = com.situ.aichat.ui.story.StoryReaderLayout
        listOf(false, true).forEach { isDark ->
            val mode = if (isDark) "dark" else "light"
            val card = layout.cardSurfaceColor(isDark)
            val title = layout.textColor(isDark)
            val secondary = layout.cardSecondaryTextColor(isDark)
            val accent = layout.menuAccentColor(isDark)
            val onAccent = layout.onAccentTextColor(isDark)

            assertContrast(over(title, title.alpha, card), card, 4.5, "story.minimalCard.title $mode")
            assertContrast(over(secondary, secondary.alpha, card), card, 4.5, "story.minimalCard.secondary $mode")
            assertContrast(accent, card, 4.5, "story.minimalCard.prevDraftAccent $mode")
            assertContrast(onAccent, accent, 4.5, "story.minimalCard.primaryAndNewContentPill $mode")
        }
    }

    /**
     * `onAccentTextColor` 的选法本身：始终吐出「暖白 / 深墨里与底对比更高的那个」。
     */
    @Test
    fun storyOnAccentTextColor_alwaysPicksTheHigherContrastOfTheTwoCandidates() {
        val layout = com.situ.aichat.ui.story.StoryReaderLayout
        val candidates = listOf(
            layout.onAccentTextColor(isDark = false),
            layout.onAccentTextColor(isDark = true),
        ).distinct()
        assertEquals("候选应恰为两色（暖白 / 深墨）", 2, candidates.size)
        listOf(false, true).forEach { isDark ->
            val fill = layout.menuAccentColor(isDark)
            val chosen = layout.onAccentTextColor(isDark)
            val best = candidates.maxOf { ColorContrast.ratio(it, fill) }
            assertEquals(
                "isDark=$isDark 应选中对比最高的候选",
                best,
                ColorContrast.ratio(chosen, fill),
                0.0001,
            )
        }
    }

    /**
     * 见面回忆「那晚的天色」停色锚点（SKY-4）：25 组合文字色对每档渐变停（底停含满纱）。
     * 〔R1 🔴-1 勘误〕文字几何上不落在这些代理点（落在停与停之间、纱只有部分强度），代理点全绿
     * ≠ 落点达标——本测**只作停色回归锚点**，达标依据 = [meetingSky_textBands_compositedContrast]。
     */
    @Test fun meetingSky_allBucketMoodCombos_textOnEveryStop() {
        for (bucket in SkyBucket.entries) {
            for (kind in OfflineMoodKind.entries) {
                val spec = MeetingSky.spec(bucket, kind)
                spec.stops.forEachIndexed { i, stop ->
                    val bg = if (i == 2 && spec.bottomHaze) over(MeetingSky.Haze, MeetingSky.HAZE_ALPHA, stop) else stop
                    assertContrast(spec.textColor, bg, 4.5, "sky $bucket×$kind stop$i")
                }
            }
        }
    }

    // ---- 天色·真实文字带扫描（R1 🔴-1 返工·契约 §2.1「meta 行落点合成色 ≥4.5」的达标依据）----

    /** 渐变在 y（0..1）处的插值色：三停位 0/0.5/1，Skia 线性渐变按 sRGB 分量插值（≠ Compose lerp 的 Oklab）。 */
    private fun gradientAt(stops: List<Color>, y: Float): Color {
        val (a, b, t) = if (y <= 0.5f) Triple(stops[0], stops[1], y / 0.5f) else Triple(stops[1], stops[2], (y - 0.5f) / 0.5f)
        return Color(
            red = a.red + (b.red - a.red) * t,
            green = a.green + (b.green - a.green) * t,
            blue = a.blue + (b.blue - a.blue) * t,
        )
    }

    /**
     * hero 卡在 y 处的落点底色变体：基础 = 渐变 + 底纱实际 α(y)（[MeetingSky.hazeAlphaAt] 单源）；
     * GLOW 桶（暖/甜）另出「霞带整带叠加」变体（层序照渲染：weather 先、纱后）——霞带 x 向只与文字部分
     * 交叠，按全叠取更严。FOG/CLOUDS（y 0.24–0.49·α≤0.10 暖白）只擦地点带前沿、离线核最差 4.8+，
     * SUN_HALO 只出现在浅天深墨字的右上角（x 与文字错位且提亮反助墨字），两者不进模型。
     */
    private fun heroBgVariants(spec: SkySpec, y: Float): List<Color> {
        val base = gradientAt(spec.stops, y)
        val glowed = if (spec.weather == SkyWeather.GLOW_BANDS) {
            SKY_GLOW_BANDS.fold(base) { acc, band ->
                val (y0, h, a) = band
                if (y >= y0 && y <= y0 + h) over(spec.weatherColor, a, acc) else acc
            }
        } else {
            base
        }
        val hazeAlpha = if (spec.bottomHaze) MeetingSky.hazeAlphaAt(y) else 0f
        return listOf(base, glowed).distinct().map { if (hazeAlpha > 0f) over(MeetingSky.Haze, hazeAlpha, it) else it }
    }

    /** 带内步进扫描：Δy ≤ 0.005（硬约束为 ≤5% 卡高，这里取 10 倍细）。 */
    private fun scanBand(band: ClosedFloatingPointRange<Float>, check: (Float) -> Unit) {
        val steps = kotlin.math.ceil((band.endInclusive - band.start) / 0.005f).toInt().coerceAtLeast(1)
        for (i in 0..steps) check(band.start + (band.endInclusive - band.start) * i / steps)
    }

    /**
     * 25 组合 × 窗景卡全部文字带 + 小天窗日期带，按**实际渲染口径**断言 ≥4.5（契约 §2.1 红线族规）：
     * 文字色先按实际 alpha 合成到落点底色（[over]·房子先例 = [storyMoodPalette_meetsWcag_bothModes]），
     * 落点底色 = 渐变按 y 插值 + 纱按实际 α(y) 折线 ramp（+GLOW 桶霞带保守叠加）。带区间与 alpha
     * 单源 = [MeetingSkyTextBands]（与 MeetingSkyCard 布局互指）。断言从契约独立反推：≥4.5 硬值无 cushion。
     */
    @Test fun meetingSky_textBands_compositedContrast() {
        val body = 4.5
        for (bucket in SkyBucket.entries) {
            for (kind in OfflineMoodKind.entries) {
                val spec = MeetingSky.spec(bucket, kind)
                listOf(
                    Triple("date", MeetingSkyTextBands.HERO_DATE, MeetingSkyTextBands.DATE_ALPHA),
                    Triple("location", MeetingSkyTextBands.HERO_LOCATION, MeetingSkyTextBands.LOCATION_ALPHA),
                    Triple("activity", MeetingSkyTextBands.HERO_ACTIVITY, MeetingSkyTextBands.ACTIVITY_ALPHA),
                    Triple("meta", MeetingSkyTextBands.HERO_META, MeetingSkyTextBands.DURATION_ALPHA),
                ).forEach { (band, range, alpha) ->
                    scanBand(range) { y ->
                        heroBgVariants(spec, y).forEach { bg ->
                            assertContrast(over(spec.textColor, alpha, bg), bg, body, "sky $bucket×$kind $band y=$y")
                        }
                    }
                }
                // meta 带上的「第 N 场·情绪」药丸：真实渲染多一层填充（textColor@fill over 落点）再落字。
                val fill = if (spec.skyIsLight) MeetingSkyTextBands.PILL_FILL_LIGHT_ALPHA else MeetingSkyTextBands.PILL_FILL_DARK_ALPHA
                scanBand(MeetingSkyTextBands.HERO_META) { y ->
                    heroBgVariants(spec, y).forEach { bg ->
                        val pillBg = over(spec.textColor, fill, bg)
                        assertContrast(over(spec.textColor, MeetingSkyTextBands.PILL_TEXT_ALPHA, pillBg), pillBg, body, "sky $bucket×$kind pill y=$y")
                    }
                }
                // 小天窗日期带：纯渐变 + MINI 纱线性 ramp（52dp 窗无星月天气·MeetingSkyMiniThumb 同构）。
                scanBand(MeetingSkyTextBands.THUMB_DATE) { y ->
                    var bg = gradientAt(spec.stops, y)
                    if (spec.bottomHaze && y > MeetingSky.MINI_HAZE_START) {
                        val a = MeetingSky.MINI_HAZE_ALPHA * (y - MeetingSky.MINI_HAZE_START) / (1f - MeetingSky.MINI_HAZE_START)
                        bg = over(MeetingSky.Haze, a, bg)
                    }
                    assertContrast(over(spec.textColor, MeetingSkyTextBands.THUMB_DATE_ALPHA, bg), bg, body, "sky $bucket×$kind thumb y=$y")
                }
            }
        }
    }

    /**
     * 记忆星空「文字×底」组合（图纸 2026-07-16-记忆星空 §7 T-C）：恒暗页不走主题 token，故独立登记
     * （同天色卡口径）。底取各文字实际落点的**最不利**实底：夜幕首停 #0A0D1E（顶栏 chrome 落此）、
     * 第三停 #232947（底部标注落此·画布最亮处）、sheet 近似底 #151A2C、入口卡主渐变首停 #0B0E1D。
     * 半透明文字先按 [over] 合成再测。
     */
    @Test fun starfield_chromeAndSheetText_contrast() {
        val body = 4.5
        val warmWhite = Color(0xFFEDE8E2)
        val skyTop = Color(0xFF0A0D1E)      // §4.1 主渐变 0%
        val skyBright = Color(0xFF232947)   // §4.1 主渐变 78%（底部标注/图例落此附近 = 最不利）
        val sheetBg = Color(0xFF151A2C)     // §4.8 深玻璃近似底（不透明分量）
        val entryBg = Color(0xFF0B0E1D)     // §4.9 入口卡主渐变 0%

        // 顶栏标题 / sheet 标题：满不透明暖白。
        assertContrast(warmWhite, skyTop, body, "starfield title×skyTop")
        assertContrast(warmWhite, sheetBg, body, "starfield sheet title×sheetBg")
        // 底部标注楷体 α.68 合成后 × 最亮夜幕停。
        assertContrast(over(warmWhite, 0.68f, skyBright), skyBright, body, "starfield footer α.68×skyBright")
        // 图例 α.7（10.5sp 走 body 档·图纸 T-C 明示）。
        assertContrast(over(warmWhite, 0.7f, skyBright), skyBright, body, "starfield legend α.7×skyBright")
        // sheet 链接金 #E8C77B（= §4.3 见面晕色）。
        assertContrast(Color(0xFFE8C77B), sheetBg, body, "starfield sheet link×sheetBg")
        // 入口卡标题（满）+ 副行 α.6 合成。
        assertContrast(warmWhite, entryBg, body, "starfield entry title×entryBg")
        assertContrast(over(warmWhite, 0.6f, entryBg), entryBg, body, "starfield entry sub α.6×entryBg")
        // sheet meta α.55 与正文 α.85。
        assertContrast(over(warmWhite, 0.85f, sheetBg), sheetBg, body, "starfield sheet body α.85×sheetBg")
    }

    /**
     * 书架长按玻璃菜单（ST10-4）：文字/危险红/陶土图标落在真实三层合成底上——
     * 页面 base → 长按 scrim（恒黑 10%·与 ShelfMenuScrim 字面互指）→ 菜单垫底 raised@94%。
     * 四主题方案全测（菜单色全走 token，随主题换肤）。
     */
    @Test fun storyShelfGlassMenu_compositedContrast() {
        val body = 4.5
        val icon = 3.0 // 前导图标 = 非文字功能图形（WCAG 1.4.11）
        listOf(
            LightAppColors to "light",
            DarkAppColors to "dark",
            LiuliLightAppColors to "liuli-light",
            LiuliDarkAppColors to "liuli-dark",
        ).forEach { (c, name) ->
            val scrimmedBase = over(Color.Black, 0.10f, c.surface.base)
            val menuSurface = over(c.surface.raised, 0.94f, scrimmedBase)
            assertContrast(c.text.primary, menuSurface, body, "$name shelfMenu 动作文字×玻璃垫底")
            assertContrast(c.status.onError, menuSurface, body, "$name shelfMenu 删除红×玻璃垫底")
            assertContrast(c.accent.text, menuSurface, icon, "$name shelfMenu 陶土图标×玻璃垫底")
        }
    }

    /** 工具自检：纯黑×纯白 = 21:1；同色 = 1:1。 */
    @Test fun contrastRatio_knownAnchors() {
        assertTrue(ColorContrast.ratio(Color.Black, Color.White) > 20.9)
        assertTrue(ColorContrast.ratio(Color.Gray, Color.Gray) < 1.01)
    }
}
