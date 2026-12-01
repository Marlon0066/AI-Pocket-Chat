package com.situ.aichat.ui.pet

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 宠物治愈主屏自绘线稿图标族（与 `AppActionIcons` 同范式：24×24 网格、圆头圆角、线宽 1.7f、单色占位重染）。
 */
object PetHabitatIcons {

    private val PLACEHOLDER = SolidColor(Color.Black)
    private const val W = 1.7f

    private fun builder(name: String) = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )

    val Palette: ImageVector by lazy {
        builder("PetPalette").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 4f)
                curveTo(7.4f, 4f, 4f, 7.4f, 4f, 12f)
                curveTo(4f, 16.4f, 7.6f, 20f, 12f, 20f)
                curveTo(13.8f, 20f, 14.8f, 19f, 14.8f, 17.8f)
                curveTo(14.8f, 17f, 14.4f, 16.4f, 14.4f, 15.8f)
                curveTo(14.4f, 15f, 15f, 14.5f, 15.8f, 14.5f)
                lineTo(17.4f, 14.5f)
                curveTo(19.1f, 14.5f, 20f, 13.3f, 20f, 11.6f)
                curveTo(20f, 7.3f, 16.5f, 4f, 12f, 4f)
                close()
                moveTo(8.5f, 11f); lineTo(8.51f, 11f)
                moveTo(11f, 8.2f); lineTo(11.01f, 8.2f)
                moveTo(14.8f, 8.8f); lineTo(14.81f, 8.8f)
            }
        }.build()
    }

    val ResetView: ImageVector by lazy {
        builder("PetResetView").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6.2f, 9.2f)
                arcToRelative(6.5f, 6.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, -0.4f, 4.8f)
                moveTo(5.2f, 5.8f)
                lineTo(6.1f, 9.4f)
                lineTo(9.7f, 8.6f)
                moveTo(12f, 11.9f)
                lineTo(12.01f, 11.9f)
            }
        }.build()
    }

    val TurntableLock: ImageVector by lazy {
        builder("PetTurntableLock").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(7.5f, 11f)
                lineTo(16.5f, 11f)
                quadTo(18f, 11f, 18f, 12.5f)
                lineTo(18f, 17.5f)
                quadTo(18f, 19f, 16.5f, 19f)
                lineTo(7.5f, 19f)
                quadTo(6f, 19f, 6f, 17.5f)
                lineTo(6f, 12.5f)
                quadTo(6f, 11f, 7.5f, 11f)
                close()
                moveTo(9f, 11f)
                lineTo(9f, 8.5f)
                arcToRelative(3f, 3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 6f, 0f)
                lineTo(15f, 11f)
            }
        }.build()
    }

    val TurntableUnlock: ImageVector by lazy {
        builder("PetTurntableUnlock").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(7.5f, 11f)
                lineTo(16.5f, 11f)
                quadTo(18f, 11f, 18f, 12.5f)
                lineTo(18f, 17.5f)
                quadTo(18f, 19f, 16.5f, 19f)
                lineTo(7.5f, 19f)
                quadTo(6f, 19f, 6f, 17.5f)
                lineTo(6f, 12.5f)
                quadTo(6f, 11f, 7.5f, 11f)
                close()
                moveTo(9f, 11f)
                lineTo(9f, 8.3f)
                arcToRelative(3f, 3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 5.7f, -1.2f)
            }
        }.build()
    }

    val NapMoon: ImageVector by lazy {
        builder("PetNapMoon").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(18.6f, 14.5f)
                arcToRelative(6.8f, 6.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, -9.1f, -9.1f)
                arcToRelative(5.4f, 5.4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 9.1f, 9.1f)
                close()
            }
        }.build()
    }

    val WakeSun: ImageVector by lazy {
        builder("PetWakeSun").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(15.6f, 12f)
                arcToRelative(3.6f, 3.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, -7.2f, 0f)
                arcToRelative(3.6f, 3.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 7.2f, 0f)
                moveTo(12f, 4.5f); lineTo(12f, 6.2f)
                moveTo(12f, 17.8f); lineTo(12f, 19.5f)
                moveTo(4.5f, 12f); lineTo(6.2f, 12f)
                moveTo(17.8f, 12f); lineTo(19.5f, 12f)
                moveTo(6.7f, 6.7f); lineTo(7.9f, 7.9f)
                moveTo(16.1f, 16.1f); lineTo(17.3f, 17.3f)
                moveTo(17.3f, 6.7f); lineTo(16.1f, 7.9f)
                moveTo(7.9f, 16.1f); lineTo(6.7f, 17.3f)
            }
        }.build()
    }

    val Feed: ImageVector by lazy {
        builder("PetFeed").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4.8f, 12.2f)
                lineTo(19.2f, 12.2f)
                lineTo(17.8f, 17.2f)
                quadTo(17.4f, 18.8f, 15.6f, 18.8f)
                lineTo(8.4f, 18.8f)
                quadTo(6.6f, 18.8f, 6.2f, 17.2f)
                close()
                moveTo(8.2f, 12.2f)
                quadTo(9.2f, 8.6f, 12f, 8.6f)
                quadTo(14.8f, 8.6f, 15.8f, 12.2f)
            }
        }.build()
    }

    val Clean: ImageVector by lazy {
        builder("PetClean").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 5f)
                quadTo(12f, 9.8f, 16.5f, 10.2f)
                quadTo(12f, 10.6f, 12f, 15.5f)
                quadTo(12f, 10.6f, 7.5f, 10.2f)
                quadTo(12f, 9.8f, 12f, 5f)
                close()
                moveTo(17.5f, 15f)
                lineTo(17.5f, 18.5f)
                moveTo(15.8f, 16.8f)
                lineTo(19.2f, 16.8f)
                moveTo(6.5f, 16.2f)
                lineTo(6.51f, 16.2f)
            }
        }.build()
    }

    val Play: ImageVector by lazy {
        builder("PetPlay").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(18.5f, 12f)
                arcToRelative(6.5f, 6.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, -13f, 0f)
                arcToRelative(6.5f, 6.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 13f, 0f)
                moveTo(7.4f, 7.6f)
                quadTo(12f, 11.4f, 16.8f, 8.4f)
                moveTo(6.8f, 15.6f)
                quadTo(12f, 12.6f, 17.4f, 15.4f)
            }
        }.build()
    }

    val Walk: ImageVector by lazy {
        builder("PetWalk").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 13.5f)
                curveTo(9.4f, 13.5f, 8f, 15.2f, 8.5f, 17.2f)
                curveTo(9f, 18.8f, 15f, 18.8f, 15.5f, 17.2f)
                curveTo(16f, 15.2f, 14.6f, 13.5f, 12f, 13.5f)
                close()
                moveTo(7.5f, 10.6f); lineTo(7.51f, 10.6f)
                moveTo(10.5f, 8.2f); lineTo(10.51f, 8.2f)
                moveTo(13.5f, 8.2f); lineTo(13.51f, 8.2f)
                moveTo(16.5f, 10.6f); lineTo(16.51f, 10.6f)
            }
        }.build()
    }

    val Treat: ImageVector by lazy {
        builder("PetTreat").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 19f)
                curveTo(7f, 15.4f, 4.8f, 12.6f, 4.8f, 9.4f)
                arcToRelative(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = true, 7.2f, -2.4f)
                arcToRelative(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = true, 7.2f, 2.4f)
                curveTo(19.2f, 12.6f, 17f, 15.4f, 12f, 19f)
                close()
                moveTo(12f, 10.2f); lineTo(12f, 14.2f)
                moveTo(10f, 12.2f); lineTo(14f, 12.2f)
            }
        }.build()
    }

    val Backpack: ImageVector by lazy {
        builder("PetBackpack").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(7f, 9.5f)
                quadTo(7f, 7.5f, 9f, 7.5f)
                lineTo(15f, 7.5f)
                quadTo(17f, 7.5f, 17f, 9.5f)
                lineTo(18f, 17.5f)
                quadTo(18f, 19f, 16.4f, 19f)
                lineTo(7.6f, 19f)
                quadTo(6f, 19f, 6f, 17.5f)
                close()
                moveTo(9.5f, 7.5f)
                arcToRelative(2.5f, 2.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 5f, 0f)
                moveTo(9f, 13.5f); lineTo(15f, 13.5f)
            }
        }.build()
    }

    val Shop: ImageVector by lazy {
        builder("PetShop").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6f, 9f)
                lineTo(18f, 9f)
                lineTo(17.2f, 17.8f)
                quadTo(17f, 19f, 15.6f, 19f)
                lineTo(8.4f, 19f)
                quadTo(7f, 19f, 6.8f, 17.8f)
                close()
                moveTo(9f, 9f)
                lineTo(9f, 7.5f)
                arcToRelative(3f, 3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 6f, 0f)
                lineTo(15f, 9f)
            }
        }.build()
    }

    val Detail: ImageVector by lazy {
        builder("PetDetail").apply {
            path(stroke = PLACEHOLDER, strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6.5f, 18.5f); lineTo(6.5f, 13f)
                moveTo(12f, 18.5f); lineTo(12f, 7.5f)
                moveTo(17.5f, 18.5f); lineTo(17.5f, 10.5f)
            }
        }.build()
    }
}
