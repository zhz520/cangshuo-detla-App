package cn.zhanxingge.club.core.designsystem.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnDemandRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val state = rememberPullToRefreshState()
    val density = LocalDensity.current
    val headerH = 54.dp
    val headerHPx = with(density) { headerH.toPx() }
    val bgColor = AppColors.BgCanvas
    val dividerColor = AppColors.DividerSubtle
    val inkSecondary = AppColors.InkSecondary

    // Only flip state when threshold bucket changes -> ZERO per-pixel recomposition of list content!
    val showHeader by remember(isRefreshing) {
        derivedStateOf { isRefreshing || state.distanceFraction > 0.01f }
    }
    val statusText by remember(isRefreshing) {
        derivedStateOf {
            when {
                isRefreshing -> "正在刷新"
                state.distanceFraction >= 1f -> "松手刷新"
                else -> "下拉刷新"
            }
        }
    }

    // 关键设计：
    // 1. 列表内容固定全尺寸布局（永不在拖拽中改 height，彻底杜绝指针坐标反转导致列表自己往下翻）
    // 2. 下拉时内容区仅在 GPU graphicsLayer 层向下平移 0..54dp，平滑露出顶部独立纯白刷新区，绝不遮盖轮播图或首条商品
    // 3. 松手刷新结束时由 PullToRefreshState 驱动 distanceFraction 1 -> 0 顺滑回弹，全程零卡顿零闪烁
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = modifier
            .background(bgColor)
            .clipToBounds(),
        indicator = {
            if (showHeader) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .zIndex(0f)
                        .fillMaxWidth()
                        .height(headerH)
                        .background(bgColor)
                        .graphicsLayer {
                            val raw = state.distanceFraction.coerceIn(0f, 1.25f)
                            val eased = if (raw <= 1f) raw else 1f + (raw - 1f) * 0.35f
                            // Keep spinner centered inside the exact gap opened above the shifted content
                            translationY = ((eased.coerceAtMost(1f) - 1f) * headerHPx) * 0.5f
                            alpha = if (isRefreshing) 1f else (raw * 1.45f).coerceIn(0f, 1f)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SvgRefreshSpinnerIcon(
                            pullFractionProvider = { state.distanceFraction },
                            isRefreshing = isRefreshing,
                            size = 22.dp
                        )
                        Text(
                            text = statusText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = inkSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(dividerColor)
                    )
                }
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .graphicsLayer {
                    val raw = state.distanceFraction.coerceIn(0f, 1.25f)
                    val eased = if (raw <= 1f) raw else 1f + (raw - 1f) * 0.35f
                    translationY = eased * headerHPx
                }
                .background(bgColor),
            content = content
        )
    }
}

/**
 * 纯矢量 SVG 路径加载图标：
 * - 下拉期：三段星轨弧线随下拉比例 0..1 渐进描绘并顺时针展开，中心四芒星同步显现（全在 DrawScope 读取进度，零重组）
 * - 刷新期：外环顺时针、内环逆时针双轨旋转 + 中心四芒星呼吸旋转（全 GPU 绘制，零重组）
 */
@Composable
fun SvgRefreshSpinnerIcon(
    pullFractionProvider: () -> Float,
    isRefreshing: Boolean,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    val inf = if (isRefreshing) rememberInfiniteTransition(label = "svgRefreshSpin") else null
    val spinState = inf?.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(920, easing = LinearEasing), RepeatMode.Restart),
        label = "spinDeg"
    )
    val starPath = remember { Path() }
    val primaryCol = AppColors.InkPrimary
    val accentCol = AppColors.Gold

    Canvas(modifier = modifier.size(size)) {
        val s = minOf(this.size.width, this.size.height)
        val cx = s * 0.5f
        val cy = s * 0.5f
        val f = if (isRefreshing) 1f else pullFractionProvider().coerceIn(0f, 1f)
        val rotOuter = if (isRefreshing) (spinState?.value ?: 0f) else f * 180f
        val rotInner = if (isRefreshing) -(spinState?.value ?: 0f) * 1.35f else -f * 120f

        val outerR = s * 0.42f
        val innerR = s * 0.27f
        val outerStroke = Stroke(width = s * 0.085f, cap = StrokeCap.Round)
        val innerStroke = Stroke(width = s * 0.068f, cap = StrokeCap.Round)

        // Outer orbital arc (240° sweep)
        rotate(rotOuter, pivot = Offset(cx, cy)) {
            drawArc(
                color = primaryCol.copy(alpha = 0.88f * f.coerceAtLeast(0.2f)),
                startAngle = -90f,
                sweepAngle = 240f * f,
                useCenter = false,
                topLeft = Offset(cx - outerR, cy - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = outerStroke
            )
        }
        // Inner counter-rotating gold arc (150° sweep)
        rotate(rotInner, pivot = Offset(cx, cy)) {
            drawArc(
                color = accentCol.copy(alpha = 0.92f * f),
                startAngle = 35f,
                sweepAngle = 150f * f,
                useCenter = false,
                topLeft = Offset(cx - innerR, cy - innerR),
                size = Size(innerR * 2f, innerR * 2f),
                style = innerStroke
            )
        }
        // Central breathing 4-point star
        val pulse = if (isRefreshing) 0.82f + 0.24f * sin((rotOuter * PI / 180.0) * 2.0).toFloat() else (0.5f + 0.5f * f)
        val sr = s * 0.14f * pulse
        starPath.rewind()
        starPath.moveTo(cx, cy - sr)
        starPath.quadraticTo(cx + sr * 0.2f, cy - sr * 0.2f, cx + sr, cy)
        starPath.quadraticTo(cx + sr * 0.2f, cy + sr * 0.2f, cx, cy + sr)
        starPath.quadraticTo(cx - sr * 0.2f, cy + sr * 0.2f, cx - sr, cy)
        starPath.quadraticTo(cx - sr * 0.2f, cy - sr * 0.2f, cx, cy - sr)
        starPath.close()
        rotate(if (isRefreshing) rotOuter * 0.5f else f * 90f, pivot = Offset(cx, cy)) {
            drawPath(starPath, color = primaryCol.copy(alpha = (0.35f + 0.65f * f).coerceIn(0f, 1f)))
        }
    }
}
