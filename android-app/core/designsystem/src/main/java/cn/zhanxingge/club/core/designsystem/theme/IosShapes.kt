package cn.zhanxingge.club.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Apple iOS 连续曲率圆角（G2 Continuous Squircle / Superellipse Corner）。
 *
 * 相比原生圆弧 RoundedCornerShape 在直边与圆弧衔接处的曲率突变，
 * 本实现采用对称双三次贝塞尔 60% Corner Smoothing（与 Figma iOS / Apple HIG 曲线一致）：
 * - 曲率从直边平滑过渡至角顶，具备 Apple 旗舰级圆润紧致质感
 * - 全闭合顺时针严格凸路径，完整兼容 Android 硬件加速裁剪与多层软阴影
 * - 当圆角半径趋近于半高/半宽（如胶囊 Pill/圆形）时自动平滑退化为标准圆弧，无任何畸变
 */
@Immutable
data class IosContinuousRoundedShape(
    val topStart: Dp = 0.dp,
    val topEnd: Dp = 0.dp,
    val bottomEnd: Dp = 0.dp,
    val bottomStart: Dp = 0.dp,
    val cornerSmoothing: Float = 0.50f
) : Shape {

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return Outline.Rectangle(Rect.Zero)

        val isLtr = layoutDirection == LayoutDirection.Ltr
        val rawTL = with(density) { (if (isLtr) topStart else topEnd).toPx() }.coerceAtLeast(0f)
        val rawTR = with(density) { (if (isLtr) topEnd else topStart).toPx() }.coerceAtLeast(0f)
        val rawBR = with(density) { (if (isLtr) bottomEnd else bottomStart).toPx() }.coerceAtLeast(0f)
        val rawBL = with(density) { (if (isLtr) bottomStart else bottomEnd).toPx() }.coerceAtLeast(0f)

        if (rawTL == 0f && rawTR == 0f && rawBR == 0f && rawBL == 0f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }

        // Standard CSS/Android proportional radius clamping so adjacent corners never collide
        val scale = minOf(
            if (rawTL + rawTR > w) w / (rawTL + rawTR) else 1f,
            if (rawBL + rawBR > w) w / (rawBL + rawBR) else 1f,
            if (rawTL + rawBL > h) h / (rawTL + rawBL) else 1f,
            if (rawTR + rawBR > h) h / (rawTR + rawBR) else 1f
        )
        val rTL = rawTL * scale
        val rTR = rawTR * scale
        val rBR = rawBR * scale
        val rBL = rawBL * scale

        val minHalf = minOf(w, h) * 0.5f
        // Full pill / circle fast-path (hardware Outline.Rounded)
        if (rTL >= minHalf - 0.5f && rTR >= minHalf - 0.5f && rBR >= minHalf - 0.5f && rBL >= minHalf - 0.5f) {
            return Outline.Rounded(RoundRect(0f, 0f, w, h, CornerRadius(minHalf, minHalf)))
        }

        val smooth = cornerSmoothing.coerceIn(0f, 1f)

        fun cornerParams(r: Float, adjH: Float, adjV: Float): CornerMetrics {
            if (r <= 0.1f) return CornerMetrics(0f, 0f, 0f, 0f)
            val maxEdgeH = if (adjH <= 0.1f) w * 0.85f else w * (r / (r + adjH))
            val maxEdgeV = if (adjV <= 0.1f) h * 0.85f else h * (r / (r + adjV))
            val budget = minOf(maxEdgeH, maxEdgeV)
            val p = minOf(r * (1f + 0.28f * smooth), budget)
            val s = ((p / r) - 1f).coerceIn(0f, 0.28f) / 0.28f
            val d = r * (0.292893f - 0.018f * s)
            val l1 = r * (0.265216f + 0.295f * s)
            val l2 = r * (0.187536f - 0.015f * s)
            return CornerMetrics(p, d, l1, l2)
        }

        val mTL = cornerParams(rTL, rTR, rBL)
        val mTR = cornerParams(rTR, rTL, rBR)
        val mBR = cornerParams(rBR, rBL, rTR)
        val mBL = cornerParams(rBL, rBR, rTL)

        val path = Path().apply {
            // Start on top edge right after TL corner
            moveTo(mTL.p, 0f)

            // Top edge -> TR corner (w, 0)
            lineTo(w - mTR.p, 0f)
            if (mTR.p > 0f) {
                cubicTo(
                    w - mTR.p + mTR.l1, 0f,
                    w - mTR.d - mTR.l2, mTR.d - mTR.l2,
                    w - mTR.d, mTR.d
                )
                cubicTo(
                    w - mTR.d + mTR.l2, mTR.d + mTR.l2,
                    w, mTR.p - mTR.l1,
                    w, mTR.p
                )
            }

            // Right edge -> BR corner (w, h)
            lineTo(w, h - mBR.p)
            if (mBR.p > 0f) {
                cubicTo(
                    w, h - mBR.p + mBR.l1,
                    w - mBR.d + mBR.l2, h - mBR.d - mBR.l2,
                    w - mBR.d, h - mBR.d
                )
                cubicTo(
                    w - mBR.d - mBR.l2, h - mBR.d + mBR.l2,
                    w - mBR.p + mBR.l1, h,
                    w - mBR.p, h
                )
            }

            // Bottom edge -> BL corner (0, h)
            lineTo(mBL.p, h)
            if (mBL.p > 0f) {
                cubicTo(
                    mBL.p - mBL.l1, h,
                    mBL.d + mBL.l2, h - mBL.d + mBL.l2,
                    mBL.d, h - mBL.d
                )
                cubicTo(
                    mBL.d - mBL.l2, h - mBL.d - mBL.l2,
                    0f, h - mBL.p + mBL.l1,
                    0f, h - mBL.p
                )
            }

            // Left edge -> TL corner (0, 0)
            lineTo(0f, mTL.p)
            if (mTL.p > 0f) {
                cubicTo(
                    0f, mTL.p - mTL.l1,
                    mTL.d - mTL.l2, mTL.d + mTL.l2,
                    mTL.d, mTL.d
                )
                cubicTo(
                    mTL.d + mTL.l2, mTL.d - mTL.l2,
                    mTL.p - mTL.l1, 0f,
                    mTL.p, 0f
                )
            }

            close()
        }
        return Outline.Generic(path)
    }

    private data class CornerMetrics(val p: Float, val d: Float, val l1: Float, val l2: Float)
}

/**
 * 统一 iOS 克制连续圆角快捷工厂（自动收敛过大圆角，全 App 拒绝臃肿“过圆”气泡感）：
 * - >= 900dp 保持标准胶囊 CircleShape
 * - 其余圆角按克制精工比例收敛至 4dp ~ 14dp 精致区间
 */
fun IosRoundedShape(radius: Dp, smoothing: Float = 0.50f): Shape {
    if (radius >= 900.dp) return CircleShape
    val crisp = when {
        radius >= 20.dp -> 13.dp
        radius >= 15.dp -> 11.dp
        radius >= 12.dp -> 9.dp
        radius >= 8.dp -> 7.dp
        else -> radius
    }
    return IosContinuousRoundedShape(crisp, crisp, crisp, crisp, smoothing)
}

fun IosRoundedShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp,
    smoothing: Float = 0.50f
): Shape {
    fun refine(r: Dp): Dp = when {
        r <= 0.dp -> 0.dp
        r >= 24.dp -> 16.dp
        r >= 16.dp -> 12.dp
        r >= 12.dp -> 10.dp
        else -> r
    }
    return IosContinuousRoundedShape(
        refine(topStart),
        refine(topEnd),
        refine(bottomEnd),
        refine(bottomStart),
        smoothing
    )
}

/**
 * 克制高级的 Apple 精工连续圆角层级规范（收紧曲率、棱角利落、彻底告别过圆廉价感）：
 * - SheetTop (16dp)：底部弹性抽屉顶部
 * - Dialog (14dp)：居中缩放模糊弹窗
 * - Hero (12dp)：轮播横幅 / 旗舰主卡
 * - Card (11dp)：容器 / 贵族卡
 * - CardCompact (10dp)：双列商品卡片
 * - Media (7dp)：内嵌缩略图（同心收紧）
 * - Control (8dp)：按钮 / 搜索框 / 输入框
 * - Chip (5dp)：标签 / 徽章
 * - Pill (CircleShape)：标准胶囊按钮 / 开关 / 指示点
 */
object IosShapes {
    val SheetTop: Shape = IosContinuousRoundedShape(topStart = 16.dp, topEnd = 16.dp)
    val Dialog: Shape = IosContinuousRoundedShape(14.dp, 14.dp, 14.dp, 14.dp)
    val Hero: Shape = IosContinuousRoundedShape(12.dp, 12.dp, 12.dp, 12.dp)
    val Card: Shape = IosContinuousRoundedShape(11.dp, 11.dp, 11.dp, 11.dp)
    val CardCompact: Shape = IosContinuousRoundedShape(10.dp, 10.dp, 10.dp, 10.dp)
    val Media: Shape = IosContinuousRoundedShape(7.dp, 7.dp, 7.dp, 7.dp)
    val Control: Shape = IosContinuousRoundedShape(8.dp, 8.dp, 8.dp, 8.dp)
    val Chip: Shape = IosContinuousRoundedShape(5.dp, 5.dp, 5.dp, 5.dp)
    val Pill: Shape = CircleShape
}
