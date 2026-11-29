package com.situ.aichat.ui.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Fable-5 底部导航双态自绘图标族（双脸底栏同心琉璃与液态透镜重构 §4.1）：
 * 4 枚精修线稿（未选态·线宽 1.75）+ 4 枚实心双态（选中态·`Filled` 后缀），统一 24×24 视口。
 *
 * 均为**单色矢量**（占位 [PLACEHOLDER] 黑），供暖陶 `ColorFilter.tint` 与琉璃 `Offscreen + SrcIn` 渐变上色。
 * 其中 [ChatFilled] 采用单路径 `PathFillType.EvenOdd` 镂空两颗呼吸圆点，透明穿透任意底色与渐变；
 * [ContactsFilled] 后景人像 `fillAlpha = 0.46f`、[MomentsFilled] 副星 `fillAlpha = 0.62f` 营造层次分量差。
 * 所有圆均采用两段半圆 `A r r 0 0 1` 画法避免 large-arc 翻转。
 */
object AppNavIcons {

    private val PLACEHOLDER = SolidColor(Color.Black)
    private const val W = 1.75f

    private fun builder(name: String) = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )

    private fun ImageVector.Builder.stroke(d: String) = addPath(
        pathData = PathParser().parsePathString(d).toNodes(),
        stroke = PLACEHOLDER,
        strokeLineWidth = W,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )

    private fun ImageVector.Builder.solid(
        d: String,
        fillAlpha: Float = 1f,
        pathFillType: PathFillType = PathFillType.NonZero,
    ) = addPath(
        pathData = PathParser().parsePathString(d).toNodes(),
        pathFillType = pathFillType,
        fill = PLACEHOLDER,
        fillAlpha = fillAlpha,
    )

    /** 聊天（未选线稿）：圆润气泡 + 左下微尾。 */
    val Chat: ImageVector by lazy {
        builder("NavChat")
            .stroke(
                "M12 4.2 C16.75 4.2 20.5 7.38 20.5 11.4 C20.5 15.42 16.75 18.6 12 18.6 " +
                    "C10.85 18.6 9.74 18.41 8.73 18.06 C8.21 17.88 7.65 17.92 7.17 18.17 " +
                    "L5.15 19.21 C4.59 19.5 3.97 18.98 4.16 18.38 L4.74 16.53 " +
                    "C4.88 16.07 4.8 15.57 4.5 15.18 C3.85 14.08 3.5 12.78 3.5 11.4 " +
                    "C3.5 7.38 7.25 4.2 12 4.2 Z",
            )
            .build()
    }

    /** 聊天（选中实心）：单路径 EvenOdd 镂空两颗呼吸圆点，真透明穿透任意底色/渐变。 */
    val ChatFilled: ImageVector by lazy {
        builder("NavChatFilled")
            .solid(
                d = "M12 3.8 C17 3.8 20.9 7.16 20.9 11.4 C20.9 15.64 17 19 12 19 " +
                    "C10.82 19 9.68 18.81 8.64 18.45 C8.16 18.29 7.64 18.32 7.19 18.55 " +
                    "L5.03 19.66 C4.41 19.98 3.73 19.4 3.94 18.74 L4.56 16.76 " +
                    "C4.69 16.35 4.61 15.9 4.34 15.55 C3.55 14.37 3.1 12.94 3.1 11.4 " +
                    "C3.1 7.16 7 3.8 12 3.8 Z " +
                    "M10.35 11.4 A1.15 1.15 0 0 1 8.05 11.4 A1.15 1.15 0 0 1 10.35 11.4 Z " +
                    "M15.95 11.4 A1.15 1.15 0 0 1 13.65 11.4 A1.15 1.15 0 0 1 15.95 11.4 Z",
                fillAlpha = 1f,
                pathFillType = PathFillType.EvenOdd,
            )
            .build()
    }

    /** 联系人（未选线稿）：前后双人像轮廓。 */
    val Contacts: ImageVector by lazy {
        builder("NavContacts")
            .stroke("M12.5 8.3 A3.1 3.1 0 0 1 6.3 8.3 A3.1 3.1 0 0 1 12.5 8.3 Z")
            .stroke("M3.8 18.8 C3.8 16.04 6.3 14.1 9.4 14.1 C12.5 14.1 15 16.04 15 18.8")
            .stroke("M19 9.4 A2.2 2.2 0 0 1 14.6 9.4 A2.2 2.2 0 0 1 19 9.4 Z")
            .stroke("M16.4 14.3 C18.5 14.55 20.2 15.95 20.2 18.2")
            .build()
    }

    /** 联系人（选中双层实心）：主实（1.0）副淡（0.46）。 */
    val ContactsFilled: ImageVector by lazy {
        builder("NavContactsFilled")
            .solid("M19.25 9.2 A2.55 2.55 0 0 1 14.15 9.2 A2.55 2.55 0 0 1 19.25 9.2 Z", fillAlpha = 0.46f)
            .solid(
                "M15.4 13.8 C18.35 13.95 20.7 15.75 20.7 18.35 C20.7 19.1 20.1 19.7 19.35 19.7 " +
                    "H15.7 C15.9 19.15 16 18.55 16 17.9 C16 16.25 15.75 14.9 15.4 13.8 Z",
                fillAlpha = 0.46f,
            )
            .solid("M12.9 8.1 A3.5 3.5 0 0 1 5.9 8.1 A3.5 3.5 0 0 1 12.9 8.1 Z", fillAlpha = 1f)
            .solid(
                "M3.3 18.35 C3.3 15.4 6.02 13.3 9.4 13.3 C12.78 13.3 15.5 15.4 15.5 18.35 " +
                    "C15.5 19.1 14.9 19.7 14.15 19.7 H4.65 C3.9 19.7 3.3 19.1 3.3 18.35 Z",
                fillAlpha = 1f,
            )
            .build()
    }

    /** 动态（未选线稿）：主副四芒星光。 */
    val Moments: ImageVector by lazy {
        builder("NavMoments")
            .stroke(
                "M10.5 4.2 C11.15 8.4 12.9 10.15 17.1 10.8 C12.9 11.45 11.15 13.2 10.5 17.4 " +
                    "C9.85 13.2 8.1 11.45 3.9 10.8 C8.1 10.15 9.85 8.4 10.5 4.2 Z",
            )
            .stroke(
                "M17.8 14.4 C18.1 16.15 18.85 16.9 20.6 17.2 C18.85 17.5 18.1 18.25 17.8 20 " +
                    "C17.5 18.25 16.75 17.5 15 17.2 C16.75 16.9 17.5 16.15 17.8 14.4 Z",
            )
            .build()
    }

    /** 动态（选中实心星光）：主星（1.0）+ 副星（0.62）。 */
    val MomentsFilled: ImageVector by lazy {
        builder("NavMomentsFilled")
            .solid(
                "M10.5 3.6 C11.22 8.15 13.15 10.08 17.7 10.8 C13.15 11.52 11.22 13.45 10.5 18 " +
                    "C9.78 13.45 7.85 11.52 3.3 10.8 C7.85 10.08 9.78 8.15 10.5 3.6 Z",
                fillAlpha = 1f,
            )
            .solid(
                "M17.9 14 C18.26 15.98 19.12 16.84 21.1 17.2 C19.12 17.56 18.26 18.42 17.9 20.4 " +
                    "C17.54 18.42 16.68 17.56 14.7 17.2 C16.68 16.84 17.54 15.98 17.9 14 Z",
                fillAlpha = 0.62f,
            )
            .build()
    }

    /** 我（未选线稿）：居中单人像。 */
    val Profile: ImageVector by lazy {
        builder("NavProfile")
            .stroke("M15.4 8.2 A3.4 3.4 0 0 1 8.6 8.2 A3.4 3.4 0 0 1 15.4 8.2 Z")
            .stroke("M5.4 18.9 C5.4 15.85 8.35 13.8 12 13.8 C15.65 13.8 18.6 15.85 18.6 18.9")
            .build()
    }

    /** 我（选中实心）：饱满圆肩实心人像。 */
    val ProfileFilled: ImageVector by lazy {
        builder("NavProfileFilled")
            .solid("M15.85 8 A3.85 3.85 0 0 1 8.15 8 A3.85 3.85 0 0 1 15.85 8 Z", fillAlpha = 1f)
            .solid(
                "M5.1 18.4 C5.1 15.25 8.2 13.15 12 13.15 C15.8 13.15 18.9 15.25 18.9 18.4 " +
                    "C18.9 19.15 18.3 19.75 17.55 19.75 H6.45 C5.7 19.75 5.1 19.15 5.1 18.4 Z",
                fillAlpha = 1f,
            )
            .build()
    }
}
