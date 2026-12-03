package com.situ.aichat.ui.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 设置中心专用自绘线性图标族（卷二过审·14 枚），清零设置主页与高级页残留的系统实心图标。
 *
 * 与 [AppActionIcons] / [AppFeatureIcons] 同范式：24×24 视口、线宽 [W] = 1.7f、圆头圆角、
 * 占位 [PLACEHOLDER] 单色矢量由调用侧 `Icon(..., tint = ...)` 重染。
 */
object AppSettingsIcons {

    private val PLACEHOLDER = SolidColor(Color.Black)
    private const val W = 1.7f

    private fun builder(name: String) = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )

    private inline fun ImageVector.Builder.strokePath(block: PathBuilder.() -> Unit) {
        path(
            stroke = PLACEHOLDER,
            strokeLineWidth = W,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcToRelative(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, -2f * r, 0f)
        arcToRelative(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, 2f * r, 0f)
        close()
    }

    /** AI 服务：主四角星芒 + 右下小星芒。 */
    val Sparkle: ImageVector by lazy {
        builder("SettingsSparkle").apply {
            strokePath {
                moveTo(11.5f, 3.2f)
                lineTo(13.4f, 8.1f)
                lineTo(18.3f, 10f)
                lineTo(13.4f, 11.9f)
                lineTo(11.5f, 16.8f)
                lineTo(9.6f, 11.9f)
                lineTo(4.7f, 10f)
                lineTo(9.6f, 8.1f)
                close()
                moveTo(18.2f, 15.2f)
                lineTo(19f, 17.2f)
                lineTo(21f, 18f)
                lineTo(19f, 18.8f)
                lineTo(18.2f, 20.8f)
                lineTo(17.4f, 18.8f)
                lineTo(15.4f, 18f)
                lineTo(17.4f, 17.2f)
                close()
            }
        }.build()
    }

    /** 外观与语言：调色盘轮廓 + 4 颗颜料圆点。 */
    val Palette: ImageVector by lazy {
        builder("SettingsPalette").apply {
            strokePath {
                moveTo(12f, 3.5f)
                curveTo(7.2f, 3.5f, 3.5f, 7.2f, 3.5f, 12f)
                curveTo(3.5f, 16.8f, 7.2f, 20.5f, 12f, 20.5f)
                curveTo(13.1f, 20.5f, 13.8f, 19.8f, 13.8f, 18.8f)
                curveTo(13.8f, 18.2f, 13.5f, 17.8f, 13.3f, 17.3f)
                curveTo(13f, 16.5f, 13.6f, 15.6f, 14.6f, 15.6f)
                horizontalLineTo(16.4f)
                curveTo(18.9f, 15.6f, 20.5f, 13.9f, 20.5f, 11.5f)
                curveTo(20.5f, 6.9f, 16.7f, 3.5f, 12f, 3.5f)
                close()
            }
            path(fill = PLACEHOLDER) {
                circle(8.4f, 9.2f, 1.05f)
                circle(12.2f, 7.6f, 1.05f)
                circle(16f, 9.5f, 1.05f)
                circle(7.6f, 13.4f, 1.05f)
            }
        }.build()
    }

    /** 线下见面：静谧新月。 */
    val Moon: ImageVector by lazy {
        builder("SettingsMoon").apply {
            strokePath {
                moveTo(19.6f, 13.2f)
                arcTo(7.8f, 7.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 10.8f, 4.4f)
                arcTo(6.2f, 6.2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 19.6f, 13.2f)
                close()
            }
        }.build()
    }

    /** 记忆：星芒记忆晶石（六面晶石 + 内芯星芒）。 */
    val MemoryCrystal: ImageVector by lazy {
        builder("SettingsMemoryCrystal").apply {
            strokePath {
                moveTo(12f, 3.4f)
                lineTo(18.6f, 8.8f)
                lineTo(16.4f, 18.6f)
                lineTo(12f, 20.6f)
                lineTo(7.6f, 18.6f)
                lineTo(5.4f, 8.8f)
                close()
                moveTo(12f, 8.4f)
                verticalLineTo(15.6f)
                moveTo(8.8f, 12f)
                horizontalLineTo(15.2f)
            }
        }.build()
    }

    /** 世界：地球圆 + 赤道 + 经线椭圆。 */
    val Globe: ImageVector by lazy {
        builder("SettingsGlobe").apply {
            strokePath {
                circle(12f, 12f, 8.5f)
                moveTo(3.5f, 12f)
                horizontalLineTo(20.5f)
                moveTo(12f, 3.5f)
                curveTo(14.8f, 6.2f, 15.8f, 9f, 15.8f, 12f)
                curveTo(15.8f, 15f, 14.8f, 17.8f, 12f, 20.5f)
                curveTo(9.2f, 17.8f, 8.2f, 15f, 8.2f, 12f)
                curveTo(8.2f, 9f, 9.2f, 6.2f, 12f, 3.5f)
            }
        }.build()
    }

    /** 备份与恢复：温润云朵 + 上行同步箭。 */
    val CloudBackup: ImageVector by lazy {
        builder("SettingsCloudBackup").apply {
            strokePath {
                moveTo(7.6f, 18.4f)
                horizontalLineTo(17.2f)
                arcTo(3.8f, 3.8f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.6f, 10.8f)
                arcTo(5.6f, 5.6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 6.9f, 9.2f)
                arcTo(4.6f, 4.6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.6f, 18.4f)
                close()
                moveTo(12f, 15.2f)
                verticalLineTo(10.8f)
                moveTo(9.8f, 12.8f)
                lineTo(12f, 10.6f)
                lineTo(14.2f, 12.8f)
            }
        }.build()
    }

    /** 关于：信息圆圈 + 竖笔 + 顶圆点。 */
    val InfoCircle: ImageVector by lazy {
        builder("SettingsInfoCircle").apply {
            strokePath {
                circle(12f, 12f, 8.5f)
                moveTo(12f, 11.4f)
                verticalLineTo(16.2f)
            }
            path(fill = PLACEHOLDER) { circle(12f, 8.2f, 1.05f) }
        }.build()
    }

    /** 界面语言：「文」与「A」双语字意线稿。 */
    val Language: ImageVector by lazy {
        builder("SettingsLanguage").apply {
            strokePath {
                moveTo(4.2f, 7.2f); horizontalLineTo(12.2f)
                moveTo(8.2f, 4.8f); verticalLineTo(7.2f)
                moveTo(10.6f, 7.2f); curveTo(10.2f, 10.6f, 8f, 13.4f, 4.6f, 14.8f)
                moveTo(6.2f, 9.6f); curveTo(7.4f, 11.4f, 9.2f, 13.1f, 11.2f, 14.2f)
                moveTo(13.2f, 19.2f); lineTo(16.4f, 11.2f); lineTo(19.6f, 19.2f)
                moveTo(14.3f, 16.8f); horizontalLineTo(18.5f)
            }
        }.build()
    }

    /** 通知与后台保障：防杀盾牌 + 内部微闪电。 */
    val ShieldBolt: ImageVector by lazy {
        builder("SettingsShieldBolt").apply {
            strokePath {
                moveTo(12f, 3.6f)
                lineTo(18.8f, 6.2f)
                verticalLineTo(11.6f)
                curveTo(18.8f, 15.8f, 15.8f, 18.8f, 12f, 20.4f)
                curveTo(8.2f, 18.8f, 5.2f, 15.8f, 5.2f, 11.6f)
                verticalLineTo(6.2f)
                close()
                moveTo(12.6f, 7.8f)
                lineTo(9.8f, 12.2f)
                horizontalLineTo(12.2f)
                lineTo(11.4f, 16f)
                lineTo(14.2f, 11.6f)
                horizontalLineTo(11.8f)
                close()
            }
        }.build()
    }

    /** 高级·提示词模块：拼图插件块。 */
    val Extension: ImageVector by lazy {
        builder("SettingsExtension").apply {
            strokePath {
                moveTo(5.2f, 9.2f)
                horizontalLineTo(8.8f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 13f, 9.2f)
                horizontalLineTo(15.6f)
                verticalLineTo(12.2f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.6f, 16.4f)
                verticalLineTo(19.2f)
                horizontalLineTo(5.2f)
                close()
            }
        }.build()
    }

    /** 高级·记忆提取与注入模板：文本行 + 右下斜笔。 */
    val EditNote: ImageVector by lazy {
        builder("SettingsEditNote").apply {
            strokePath {
                moveTo(4.5f, 7f); horizontalLineTo(16.5f)
                moveTo(4.5f, 11.5f); horizontalLineTo(14.5f)
                moveTo(4.5f, 16f); horizontalLineTo(10.2f)
                moveTo(14.2f, 19.2f)
                lineTo(19.4f, 14f)
                lineTo(17.4f, 12f)
                lineTo(12.2f, 17.2f)
                lineTo(11.8f, 19.6f)
                close()
            }
        }.build()
    }

    /** 高级·内容过滤规则：线性漏斗。 */
    val FilterFunnel: ImageVector by lazy {
        builder("SettingsFilterFunnel").apply {
            strokePath {
                moveTo(4.5f, 5.5f)
                horizontalLineTo(19.5f)
                lineTo(13.8f, 12.4f)
                verticalLineTo(18.6f)
                lineTo(10.2f, 17f)
                verticalLineTo(12.4f)
                close()
            }
        }.build()
    }

    /** 高级·上下文日志：小票/卷轴日志单。 */
    val LogReceipt: ImageVector by lazy {
        builder("SettingsLogReceipt").apply {
            strokePath {
                moveTo(6f, 4.2f)
                horizontalLineTo(18f)
                verticalLineTo(19.5f)
                lineTo(15.6f, 17.8f)
                lineTo(13.2f, 19.5f)
                lineTo(10.8f, 17.8f)
                lineTo(8.4f, 19.5f)
                lineTo(6f, 17.8f)
                close()
                moveTo(9f, 8.6f); horizontalLineTo(15f)
                moveTo(9f, 12f); horizontalLineTo(15f)
                moveTo(9f, 15.2f); horizontalLineTo(12.8f)
            }
        }.build()
    }

    /** 高级·性能采集：仪表盘弧 + 指针。 */
    val SpeedGauge: ImageVector by lazy {
        builder("SettingsSpeedGauge").apply {
            strokePath {
                moveTo(5.6f, 17.6f)
                arcTo(8.4f, 8.4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 18.4f, 17.6f)
                moveTo(12f, 14.2f)
                lineTo(16f, 9.6f)
                circle(12f, 14.6f, 1.3f)
            }
        }.build()
    }

    /** 状态与日志：圆角框内脉冲折线（24×24 网格，1.7px 圆头线稿）。 */
    val StatusPulse: ImageVector by lazy {
        builder("SettingsStatusPulse").apply {
            strokePath {
                moveTo(7.2f, 4.2f)
                horizontalLineTo(16.8f)
                curveTo(18.5f, 4.2f, 19.8f, 5.5f, 19.8f, 7.2f)
                verticalLineTo(16.8f)
                curveTo(19.8f, 18.5f, 18.5f, 19.8f, 16.8f, 19.8f)
                horizontalLineTo(7.2f)
                curveTo(5.5f, 19.8f, 4.2f, 18.5f, 4.2f, 16.8f)
                verticalLineTo(7.2f)
                curveTo(4.2f, 5.5f, 5.5f, 4.2f, 7.2f, 4.2f)
                close()
                moveTo(6.6f, 12.4f)
                horizontalLineTo(9.1f)
                lineTo(10.7f, 8.4f)
                lineTo(13.3f, 15.6f)
                lineTo(14.9f, 12.4f)
                horizontalLineTo(17.4f)
            }
        }.build()
    }
}
