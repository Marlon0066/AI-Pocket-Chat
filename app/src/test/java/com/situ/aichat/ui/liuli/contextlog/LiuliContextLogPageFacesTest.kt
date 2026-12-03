package com.situ.aichat.ui.liuli.contextlog

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * T2-9（状态与日志重构·卷二 §3.4）：状态与日志 3 个选脸包装的**签名不漂移**——
 * 包装参数个数 = 暖陶屏参数个数 − 1 个 VM 默认形参，且琉璃屏与暖陶屏严格同形参。
 */
class LiuliContextLogPageFacesTest {

    private fun declaredParams(className: String, method: String): Int {
        val clazz = Class.forName(className)
        val fn = clazz.declaredMethods.firstOrNull { it.name == method } ?: error("$className 里找不到 $method")
        val composer = fn.parameterTypes.indexOfFirst { it.name == "androidx.compose.runtime.Composer" }
        return if (composer >= 0) composer else fn.parameterTypes.size
    }

    private fun check(warmFile: String, warm: String, expectedWarm: Int) {
        assertEquals("暖陶 $warm 形参数（含 VM）", expectedWarm, declaredParams("com.situ.aichat.ui.contextlog.$warmFile", warm))
        assertEquals("Skinned$warm = 暖陶 − VM", expectedWarm - 1, declaredParams(FACES, "Skinned$warm"))
    }

    @Test fun 首页() = check("ContextLogHomeScreenKt", "ContextLogHomeScreen", 6)
    @Test fun 统一详情() = check("ContextLogEntryScreenKt", "ContextLogEntryScreen", 6)
    @Test fun 美化正文阅读器() = check("ContextLogSentScreenKt", "ContextLogSentScreen", 2)

    @Test
    fun 琉璃屏与暖陶屏同形参() {
        for ((liuliFile, name, n) in listOf(
            Triple("LiuliContextLogHomeScreenKt", "LiuliContextLogHomeScreen", 6),
            Triple("LiuliContextLogEntryScreenKt", "LiuliContextLogEntryScreen", 6),
            Triple("LiuliContextLogSentScreenKt", "LiuliContextLogSentScreen", 2),
        )) {
            assertEquals(name, n, declaredParams("com.situ.aichat.ui.liuli.contextlog.$liuliFile", name))
        }
    }

    private companion object {
        const val FACES = "com.situ.aichat.ui.liuli.contextlog.LiuliContextLogFacesKt"
    }
}
