package cn.zhanxingge.club.core.designsystem.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/* ============================================================================
   0. Stringers 60/120fps Motion Physics Constants (1:1 Ported from 10 Refs)
   SwiftUI spring(response r, dampingFraction ζ) → stiffness = (2π/r)², dampingRatio = ζ
   ============================================================================ */

object MotionSpecs {
    fun <T> swiftSpring(response: Float, dampingFraction: Float): SpringSpec<T> {
        val omega = (2.0 * PI / response).toFloat()
        return spring(
            dampingRatio = dampingFraction,
            stiffness = omega * omega
        )
    }

    // 1. Blur-Scale Modal Dialog (设计稿)
    val ModalPresent: SpringSpec<Float> = swiftSpring(0.52f, 0.68f)
    val ModalDepthIn: SpringSpec<Float> = swiftSpring(0.60f, 1.00f)
    val ModalDismiss: SpringSpec<Float> = swiftSpring(0.42f, 1.00f)
    val ModalSettle: SpringSpec<Float> = swiftSpring(0.42f, 0.78f)
    val ModalPress: SpringSpec<Float> = swiftSpring(0.16f, 0.85f)

    // 2. Multi-Detent Spring Sheet (设计稿)
    val SheetSnap: SpringSpec<Float> = swiftSpring(0.42f, 0.84f)
    val SheetDrop: SpringSpec<Float> = swiftSpring(0.44f, 0.86f)
    val SheetPress: SpringSpec<Float> = swiftSpring(0.34f, 0.82f)

    // 3. Elastic Quantity Stepper (设计稿)
    val StepperSettle: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 246.7f)
    val StepperRoll: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 273.4f)
    val StepperLayout: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 304.6f)
    val EaseOutQuad = Easing { x -> 1f - (1f - x) * (1f - x) }
    val EaseInOutQuad = Easing { x -> if (x < 0.5f) 2f * x * x else 1f - (-2f * x + 2f).pow(2) / 2f }
    val EaseOutCubic = Easing { x -> 1f - (1f - x).pow(3) }

    // 4. Grid-to-List Layout Morph (设计稿)
    // FLIGHT  = { mass: 1, stiffness: 102.7, damping: 15.0 } → ζ = 15.0 / (2 * sqrt(102.7))
    // CONTROL = { mass: 1, stiffness: 246.7, damping: 25.1 } → ζ = 25.1 / (2 * sqrt(246.7))
    // PRESS   = { mass: 1, stiffness: 584,   damping: 33.8 } → ζ = 33.8 / (2 * sqrt(584))
    val MorphFlight: SpringSpec<Float> = spring(
        dampingRatio = (15.0 / (2.0 * sqrt(102.7))).toFloat(),
        stiffness = 102.7f
    )
    val MorphControl: SpringSpec<Float> = spring(
        dampingRatio = (25.1 / (2.0 * sqrt(246.7))).toFloat(),
        stiffness = 246.7f
    )
    val MorphPress: SpringSpec<Float> = spring(
        dampingRatio = (33.8 / (2.0 * sqrt(584.0))).toFloat(),
        stiffness = 584f
    )
    const val MorphStaggerMs: Long = 55L

    // 5. Tactile Layered Violet Onboarding → Layered Page Transitions (a=8.0, w=8.2)
    val LayeredSpringEase = Easing { u ->
        val a = 8.0
        val w = 8.2
        val s = 1.0 - exp(-a * u) * (cos(w * u) + (a / w) * sin(w * u))
        val end = 1.0 - exp(-a) * (cos(w) + (a / w) * sin(w))
        (s + (1.0 - end) * u).toFloat()
    }
    val LayeredPushSpec: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 240f)

    // 6. Spring Star Rating Micro-Pop (设计稿)
    val StarPopScale: SpringSpec<Float> = swiftSpring(0.38f, 0.42f) // bounce = 0.58 → ζ = 0.42
    val StarPopTilt: SpringSpec<Float> = swiftSpring(0.42f, 0.40f)  // bounce = 0.60 → ζ = 0.40
    val StarPopLift: SpringSpec<Float> = swiftSpring(0.36f, 0.55f)  // bounce = 0.45 → ζ = 0.55
    val StarSmoothEase = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f)
    val StarSmoothOutEase = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)

    // 10. Color-Block Focus Timer Cards (color-block-focus-timer-cards.swift)
    // opening w=13.5, z=0.70 → k=182.25; closing w=14.5, z=0.86 → k=210.25; press w=30, z=0.75 → k=900
    val FocusOpen: SpringSpec<Float> = spring(dampingRatio = 0.70f, stiffness = 182.25f)
    val FocusClose: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 210.25f)
    val FocusPress: SpringSpec<Float> = spring(dampingRatio = 0.75f, stiffness = 900f)
    val FocusNudge: SpringSpec<Float> = spring(dampingRatio = 0.45f, stiffness = 256f)

    // Design Spec Region Reveal (styles.css .region-reveal)
    val RegionRevealEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
}

/* ============================================================================
   1. 分离式独立位置 SVG 下拉刷新 + 局部按需骨架屏 + 全局触感按压/视差滚动/滚动渐显
   ============================================================================ */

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

/**
 * 全局触感点击反馈修饰符：
 * - 按下立即呈现清晰的按压底色高亮 + 柔和透明度回弹 + 波纹 + 触感震动，不放大变形，用户能明确感知点中了哪个按钮
 */
fun Modifier.tactileClickable(
    shape: Shape = IosShapes.Control,
    pressedScale: Float = 1f,
    showHighlight: Boolean = true,
    hapticEnabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressP by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "tactilePress"
    )
    val hiColor = AppColors.InkPrimary
    this
        .clip(shape)
        .then(
            if (showHighlight) {
                Modifier.drawBehind {
                    if (pressP > 0.01f) {
                        drawRect(hiColor.copy(alpha = 0.08f * pressP))
                    }
                }
            } else Modifier
        )
        .graphicsLayer {
            alpha = 1f - 0.14f * pressP
        }
        .clickable(
            interactionSource = interactionSource,
            indication = ripple(bounded = true, color = hiColor.copy(alpha = 0.14f)),
            onClick = {
                if (hapticEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
        )
}

/**
 * 顶部头图/背景视差滚动修饰符（纯 GPU graphicsLayer，零重组）
 */
fun Modifier.parallaxHeader(
    scrollOffsetPx: () -> Float,
    factor: Float = 0.42f
): Modifier = this.graphicsLayer {
    translationY = scrollOffsetPx() * factor
}

/**
 * 横向轮播页纯位移视差修饰符（无放大缩放，仅平滑视差位移与柔和淡入）
 */
fun Modifier.pagerParallax(
    pagerState: PagerState,
    page: Int
): Modifier = this.graphicsLayer {
    val offset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction).coerceIn(-1.2f, 1.2f)
    val absOff = abs(offset).coerceIn(0f, 1f)
    alpha = 1f - 0.18f * absOff
    translationX = offset * size.width * 0.08f
}

/**
 * 取消所有从下往上的整页/列表入场位移动画，页面打开与 Tab 切换保持稳重直出、零晃动。
 */
fun Modifier.scrollReveal(
    @Suppress("UNUSED_PARAMETER") key: Any = Unit,
    @Suppress("UNUSED_PARAMETER") index: Int = 0
): Modifier = this

/**
 * 局部按需骨架屏卡片（只替代数据区列表，绝不覆盖顶栏/Banner/金刚区/筛选栏）
 */
@Composable
fun InlineRegionSkeleton(count: Int = 3, modifier: Modifier = Modifier) {
    val infinite = rememberInfiniteTransition(label = "skelShimmer")
    val shimmer by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerX"
    )
    val base = if (AppColors.darkMode) Color(0xFF222733) else Color(0xFFEFF2F6)
    val hi = if (AppColors.darkMode) Color(0xFF2E3545) else Color(0xFFF8FAFC)
    val brush = Brush.horizontalGradient(
        colors = listOf(base, hi, base),
        startX = (shimmer - 0.5f) * 900f,
        endX = (shimmer + 0.5f) * 900f
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) {
            Surface(shape = IosShapes.Card, color = AppColors.BgSurface) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(13.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(56.dp).clip(IosShapes.Media).background(brush))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.fillMaxWidth(0.62f).height(13.dp).clip(IosRoundedShape(7.dp)).background(brush))
                        Box(modifier = Modifier.fillMaxWidth(0.42f).height(10.dp).clip(IosRoundedShape(6.dp)).background(brush))
                        Box(modifier = Modifier.fillMaxWidth(0.28f).height(12.dp).clip(IosRoundedShape(7.dp)).background(brush))
                    }
                }
            }
        }
    }
}

/* ============================================================================
   4. Elastic Quantity Stepper & Elastic Number Ticker（弹性数字滚动切换）
      1:1 保留 设计稿 参数：
      SETTLE(246.7, 0.80) · ROLL(273.4, 0.82) · LAYOUT(304.6, 0.86) · PRESS_IN(110ms)
   ============================================================================ */

@Composable
fun ElasticNumberTicker(
    text: String,
    fontSize: TextUnit = 16.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    color: Color = AppColors.InkPrimary,
    modifier: Modifier = Modifier
) {
    var prevText by remember { mutableStateOf(text) }
    val direction = remember(text) {
        val prevNum = prevText.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: 0.0
        val curNum = text.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: 0.0
        val dir = if (curNum >= prevNum) 1 else -1
        prevText = text
        dir
    }

    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (slideInVertically(
                animationSpec = MotionSpecs.swiftSpring(0.38f, 0.82f),
                initialOffsetY = { (it * 0.65f * direction).roundToInt() }
            ) + fadeIn(tween(140, easing = MotionSpecs.EaseOutQuad))).togetherWith(
                slideOutVertically(
                    animationSpec = MotionSpecs.swiftSpring(0.38f, 0.82f),
                    targetOffsetY = { (-it * 0.65f * direction).roundToInt() }
                ) + fadeOut(tween(110, easing = MotionSpecs.EaseOutQuad))
            )
        },
        modifier = modifier.clipToBounds(),
        label = "elasticNumber"
    ) { value ->
        Text(
            text = value,
            fontSize = fontSize,
            fontWeight = fontWeight,
            color = color,
            maxLines = 1
        )
    }
}

@Composable
fun ElasticQuantityStepper(
    quantity: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val tilt = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    fun pulseSide(side: Float) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            tilt.animateTo(side, tween(110, easing = MotionSpecs.EaseOutQuad))
            tilt.animateTo(0f, MotionSpecs.StepperSettle)
        }
    }

    val t = tilt.value
    Row(
        modifier = modifier
            .graphicsLayer {
                translationX = t * 3.5f
            }
            .height(32.dp)
            .clip(IosShapes.Pill)

            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable { pulseSide(-1f); onDecrement() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Remove, "减少", tint = AppColors.InkPrimary, modifier = Modifier.size(15.dp))
        }
        Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.Center) {
            ElasticNumberTicker(
                text = "$quantity",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppColors.InkPrimary
            )
        }
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable { pulseSide(1f); onIncrement() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Add, "增加", tint = AppColors.InkPrimary, modifier = Modifier.size(15.dp))
        }
    }
}

/* ============================================================================
   5. Grid-to-List Layout Morph（网格与列表视图丝滑重排）
      1:1 完整保留 设计稿 弹簧、时序与轨迹参数：
      FLIGHT(mass=1, k=102.7, c=15.0) · CONTROL(mass=1, k=246.7, c=25.1)
      PRESS(mass=1, k=584, c=33.8) · STAGGER = 55ms（正向 0..n-1 / 逆向 n-1..0）
      封面弧线飞行（±15dp 侧摆 / -7dp 抬升 / ±3.2° 倾角 / 1.05 膨胀 / 圆角 17→13dp）
      文字视差轨迹（标题 ±15dp·-7dp / 副文 ±19dp·-5dp / 价格 ±23dp·-4dp）+ 飞行中呼吸感
   ============================================================================ */

/**
 * 单按钮网格/列表切换控件（无灰底、纯透明热区，点击一键在 2×2 网格与列表图元之间用 CONTROL 弹簧丝滑变形）
 */
@Composable
fun GridListMorphToggle(
    isGrid: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val modeP by animateFloatAsState(
        targetValue = if (isGrid) 0f else 1f,
        animationSpec = MotionSpecs.MorphControl,
        label = "morphToggleCtrl"
    )
    val pressP by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = MotionSpecs.MorphPress,
        label = "morphTogglePress"
    )
    val glyphColor = AppColors.InkPrimary

    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle(!isGrid)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(16.dp)
                .graphicsLayer {
                    alpha = 1f - 0.2f * pressP
                }
        ) {
            // Viewbox 14.0 × 13.6 matching reference GridGlyph & ListGlyph exact geometry
            val t = modeP.coerceIn(0f, 1f)
            val ux = size.width / 14f
            val uy = size.height / 13.6f

            fun lerp(a: Float, b: Float): Float = a + (b - a) * t
            fun drawGlyphRect(x: Float, y: Float, w: Float, h: Float, r: Float, alpha: Float = 1f) {
                drawRoundRect(
                    color = glyphColor.copy(alpha = alpha.coerceIn(0f, 1f)),
                    topLeft = Offset(x * ux, y * uy),
                    size = Size(w * ux, h * uy),
                    cornerRadius = CornerRadius(r * ux, r * uy)
                )
            }

            // 4 grid tiles morph seamlessly into top & bottom list rows (dot + bar)
            // Top-left tile (0.2, 0, 5.6, 5.6, r=1.7) → Row 1 dot (0, 0, 2.8, 2.8, r=1.0)
            drawGlyphRect(
                x = lerp(0.2f, 0f),
                y = lerp(0f, 0f),
                w = lerp(5.6f, 2.8f),
                h = lerp(5.6f, 2.8f),
                r = lerp(1.7f, 1.0f)
            )
            // Top-right tile (8.2, 0, 5.6, 5.6, r=1.7) → Row 1 bar (5.0, 0, 9.0, 2.8, r=1.4)
            drawGlyphRect(
                x = lerp(8.2f, 5.0f),
                y = lerp(0f, 0f),
                w = lerp(5.6f, 9.0f),
                h = lerp(5.6f, 2.8f),
                r = lerp(1.7f, 1.4f)
            )
            // Middle list row emerges smoothly from center as t → 1
            if (t > 0.02f) {
                val midH = 2.8f * t
                val midY = 5.4f + (2.8f - midH) * 0.5f
                drawGlyphRect(
                    x = 0f,
                    y = midY,
                    w = 2.8f * (0.4f + 0.6f * t),
                    h = midH,
                    r = 1.0f * t,
                    alpha = t
                )
                drawGlyphRect(
                    x = lerp(7.0f, 5.0f),
                    y = midY,
                    w = 9.0f * (0.35f + 0.65f * t),
                    h = midH,
                    r = 1.4f * t,
                    alpha = t
                )
            }
            // Bottom-left tile (0.2, 8.0, 5.6, 5.6, r=1.7) → Row 3 dot (0, 10.8, 2.8, 2.8, r=1.0)
            drawGlyphRect(
                x = lerp(0.2f, 0f),
                y = lerp(8.0f, 10.8f),
                w = lerp(5.6f, 2.8f),
                h = lerp(5.6f, 2.8f),
                r = lerp(1.7f, 1.0f)
            )
            // Bottom-right tile (8.2, 8.0, 5.6, 5.6, r=1.7) → Row 3 bar (5.0, 10.8, 9.0, 2.8, r=1.4)
            drawGlyphRect(
                x = lerp(8.2f, 5.0f),
                y = lerp(8.0f, 10.8f),
                w = lerp(5.6f, 9.0f),
                h = lerp(5.6f, 2.8f),
                r = lerp(1.7f, 1.4f)
            )
        }
    }
}

data class MorphStageItem(
    val id: String,
    val title: String,
    val detail: String,
    val tag: String,
    val tagHighlight: Boolean = true,
    val imageUrl: String = ""
)

private data class MorphFrame(val x: Float, val y: Float, val w: Float, val h: Float)
private data class MorphAnchor(val x: Float, val cy: Float)
private data class MorphItemGeo(
    val coverG: MorphFrame,
    val coverL: MorphFrame,
    val titleG: MorphAnchor,
    val titleL: MorphAnchor,
    val detailG: MorphAnchor,
    val detailL: MorphAnchor,
    val tagG: MorphAnchor,
    val tagL: MorphAnchor
)

/**
 * 1:1 复刻 设计稿 的无盒子 120fps 连续布局形变舞台：
 * - 无任何白色外层套盒，内容直接平铺于纯白页面之上，封面采用克制自然的 10→8dp 圆角
 * - 零帧内文字重测（固定字宽 + 纯 GPU graphicsLayer 变换）+ Canvas 视口裁剪 + 零逐帧对象分配，彻底消除卡顿
 * - 完整保留 FLIGHT(102.7, 15.0) / CONTROL(246.7, 25.1) / PRESS(584, 33.8) / STAGGER(55ms) 弹簧、对称弧线、视差文字呼吸感与轻扫手势
 */
@Composable
fun GridToListMorphStage(
    items: List<MorphStageItem>,
    isGrid: Boolean,
    onItemClick: (MorphStageItem) -> Unit,
    modifier: Modifier = Modifier,
    onSwipeToggle: ((Boolean) -> Unit)? = null
) {
    if (items.isEmpty()) return

    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isDark = AppColors.darkMode

    val targetVal = if (isGrid) 0f else 1f
    val modeP = remember { Animatable(targetVal) }

    val flights = remember { mutableMapOf<String, Animatable<Float, AnimationVector1D>>() }
    val presses = remember { mutableMapOf<String, Animatable<Float, AnimationVector1D>>() }
    items.forEach { item ->
        if (!flights.containsKey(item.id)) flights[item.id] = Animatable(targetVal)
        if (!presses.containsKey(item.id)) presses[item.id] = Animatable(0f)
    }

    // Store window Y in non-State FloatArray so scroll updates NEVER trigger recomposition!
    val stageWindowYRef = remember { FloatArray(1) }
    val screenHeightPx = with(density) { config.screenHeightDp.dp.toPx() }

    // Geometry constants (2 * ROW_H == CELL_H + GRID_GAP so grid & list bands stay vertically locked!)
    val gridGapPx = with(density) { 12.dp.toPx() }
    val coverHPx = with(density) { 100.dp.toPx() }
    val textGapPx = with(density) { 7.dp.toPx() }
    val textBlockHPx = with(density) { 51.dp.toPx() }
    val cellHPx = coverHPx + textGapPx + textBlockHPx // 158dp
    val rowHPx = (cellHPx + gridGapPx) / 2f // 85dp
    val listCoverPx = with(density) { 64.dp.toPx() }
    val listTextXPx = with(density) { 76.dp.toPx() }
    val swipeThresholdPx = with(density) { 36.dp.toPx() }

    var hasInitialized by remember { mutableStateOf(false) }
    var isMorphAnimating by remember { mutableStateOf(false) }
    val activeScrollBucket = remember { mutableIntStateOf(0) }

    val itemIdsKey = remember(items) { items.map { it.id } }
    LaunchedEffect(itemIdsKey) {
        val idSet = itemIdsKey.toHashSet()
        flights.keys.retainAll(idSet)
        presses.keys.retainAll(idSet)
        items.forEach { item ->
            val anim = flights[item.id]
            if (anim != null && !anim.isRunning && abs(anim.value - targetVal) > 0.001f) {
                anim.snapTo(targetVal)
            }
        }
    }

    // Interruptible staggered FLIGHT spring orchestration (exact 55ms forward / reverse wave across visible items)
    LaunchedEffect(isGrid) {
        if (!hasInitialized) {
            hasInitialized = true
            modeP.snapTo(targetVal)
            items.forEach { flights[it.id]?.snapTo(targetVal) }
            return@LaunchedEffect
        }
        isMorphAnimating = true
        val toList = !isGrid
        val target = if (toList) 1f else 0f

        val winY = stageWindowYRef[0]
        val visTop = (-winY - rowHPx * 1.5f).coerceAtLeast(0f)
        val visBottom = (screenHeightPx - winY + rowHPx * 1.5f).coerceAtLeast(rowHPx * 6f)
        val visibleIndices = mutableListOf<Int>()
        val offscreenIndices = mutableListOf<Int>()
        items.indices.forEach { i ->
            val itemY = if (toList) {
                floor(i / 2f) * (cellHPx + gridGapPx)
            } else {
                i * rowHPx
            }
            if (items.size <= 8 || (itemY + cellHPx >= visTop && itemY <= visBottom)) {
                visibleIndices.add(i)
            } else {
                offscreenIndices.add(i)
            }
        }
        if (visibleIndices.isEmpty()) {
            visibleIndices.addAll(items.indices.take(8))
        }

        val ordered = if (toList) visibleIndices else visibleIndices.asReversed()
        coroutineScope {
            launch { modeP.animateTo(target, MotionSpecs.MorphControl) }
            ordered.forEachIndexed { waveIdx, itemIdx ->
                val item = items.getOrNull(itemIdx) ?: return@forEachIndexed
                val anim = flights[item.id] ?: return@forEachIndexed
                val delayMs = waveIdx.coerceAtMost(8) * MotionSpecs.MorphStaggerMs
                launch {
                    if (delayMs > 0L) delay(delayMs)
                    anim.animateTo(target, MotionSpecs.MorphFlight)
                }
            }
            offscreenIndices.forEach { itemIdx ->
                val item = items.getOrNull(itemIdx) ?: return@forEach
                val anim = flights[item.id] ?: return@forEach
                launch { anim.snapTo(target) }
            }
        }
        // Only flips to false when the latest toggle settles completely, recording the full HWUI RenderNode once
        isMorphAnimating = false
    }

    // Borderless stage directly on pure white canvas (ZERO outer white box!)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                val y = coords.positionInWindow().y
                stageWindowYRef[0] = y
                if (isMorphAnimating) {
                    val b = (y / (cellHPx * 1.5f)).toInt()
                    if (activeScrollBucket.intValue != b) activeScrollBucket.intValue = b
                }
            }
    ) {
        val stageWPx = with(density) { maxWidth.toPx() }
        val cellWPx = (stageWPx - gridGapPx) / 2f
        val gridRows = (items.size + 1) / 2
        val gridStageHPx = gridRows * cellHPx + (gridRows - 1).coerceAtLeast(0) * gridGapPx
        val listStageHPx = items.size * rowHPx
        // Fixed stable stage height eliminates per-frame layout passes across all 60 items!
        val fixedStageHDp = with(density) { max(gridStageHPx, listStageHPx).toDp() }

        val pad2Px = with(density) { 2.dp.toPx() }
        val titleGridOffsetY = with(density) { 9.dp.toPx() }
        val detailGridOffsetY = with(density) { 27.dp.toPx() }
        val tagGridOffsetY = with(density) { 44.dp.toPx() }
        val titleListOffsetY = with(density) { -11.dp.toPx() }
        val detailListOffsetY = with(density) { 11.dp.toPx() }
        val tagListRightInset = with(density) { 18.dp.toPx() }

        val geos = remember(items.size, stageWPx) {
            List(items.size) { i ->
                val cx = (i % 2) * (cellWPx + gridGapPx)
                val cy = (i / 2) * (cellHPx + gridGapPx)
                val textTop = cy + coverHPx + textGapPx
                val rowTop = i * rowHPx
                val rowMid = rowTop + rowHPx / 2f
                MorphItemGeo(
                    coverG = MorphFrame(cx, cy, cellWPx, coverHPx),
                    coverL = MorphFrame(0f, rowMid - listCoverPx / 2f, listCoverPx, listCoverPx),
                    titleG = MorphAnchor(cx + pad2Px, textTop + titleGridOffsetY),
                    titleL = MorphAnchor(listTextXPx, rowMid + titleListOffsetY),
                    detailG = MorphAnchor(cx + pad2Px, textTop + detailGridOffsetY),
                    detailL = MorphAnchor(listTextXPx, rowMid + detailListOffsetY),
                    tagG = MorphAnchor(cx + cellWPx - pad2Px, textTop + tagGridOffsetY),
                    tagL = MorphAnchor(stageWPx - tagListRightInset, rowMid)
                )
            }
        }

        val session = LocalWorkspace.current
        val resolvedUrls = remember(items) { items.map { it.imageUrl } }
        val covers = remember(resolvedUrls,session) { mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>() }
        val failures = remember(resolvedUrls,session) { mutableStateMapOf<String, Boolean>() }
        LaunchedEffect(resolvedUrls, session, session.revision) {
            resolvedUrls.distinct().forEach { url ->
                if (covers[url] == null) launch {
                    try {
                        covers[url] = session.bitmap(url, 480)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        failures[url] = true
                    }
                }
            }
        }
        val hasPendingCovers = resolvedUrls.any { it !in covers && it !in failures }
        val skelShiftState = if (hasPendingCovers) {
            val inf = rememberInfiniteTransition(label = "morphCoverShimmer")
            inf.animateFloat(
                initialValue = -0.6f,
                targetValue = 1.6f,
                animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
                label = "skelX"
            )
        } else null
        val skelBaseColor = if (isDark) Color(0xFF1F2430) else Color(0xFFF1F3F6)
        val skelHiColor = if (isDark) Color(0xFF2D3546) else Color(0xFFFFFFFF)
        val clipPathObj = remember { Path() }
        val chevPathObj = remember { Path() }

        val coverSwingPx = with(density) { 15.dp.toPx() }
        val coverLiftPx = with(density) { 7.dp.toPx() }
        val detailSwingPx = with(density) { 19.dp.toPx() }
        val detailLiftPx = with(density) { 5.dp.toPx() }
        val tagSwingPx = with(density) { 23.dp.toPx() }
        val tagLiftPx = with(density) { 4.dp.toPx() }
        // Natural modest corner radius: 10dp (Grid) → 8dp (List)
        val rGridPx = with(density) { 10.dp.toPx() }
        val rListPx = with(density) { 8.dp.toPx() }
        val minCoverPx = with(density) { 8.dp.toPx() }
        val hairStrokePx = with(density) { 0.5.dp.toPx() }
        val chevStrokePx = with(density) { 1.4.dp.toPx() }
        val chevWPx = with(density) { 7.dp.toPx() }
        val chevHPx = with(density) { 12.dp.toPx() }
        val chevSlidePx = with(density) { 6.dp.toPx() }
        val shadowLiftYPx = with(density) { 5.dp.toPx() }
        val dp1Px = with(density) { 1.dp.toPx() }

        val dividerBaseColor = if (isDark) Color.White.copy(alpha = 0.08f) else AppColors.DividerSubtle
        val chevBaseColor = if (isDark) Color.White.copy(alpha = 0.32f) else AppColors.InkMuted.copy(alpha = 0.55f)
        val coverHairColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color(0x0D14161A)
        val inkPrimary = AppColors.InkPrimary
        val inkSecondary = AppColors.InkMuted
        val accentPriceColor = AppColors.Crimson

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(fixedStageHDp)
                .pointerInput(itemIdsKey, isGrid, stageWPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val hitIdx = if (isGrid) {
                            val col = if (down.position.x < stageWPx / 2f) 0 else 1
                            val row = floor(down.position.y / (cellHPx + gridGapPx)).toInt().coerceAtLeast(0)
                            val idx = row * 2 + col
                            if (idx in items.indices) idx else -1
                        } else {
                            val idx = floor(down.position.y / rowHPx).toInt()
                            if (idx in items.indices) idx else -1
                        }

                        val pressedAnim = items.getOrNull(hitIdx)?.let { presses[it.id] }
                        if (pressedAnim != null) {
                            scope.launch { pressedAnim.animateTo(1f, MotionSpecs.MorphPress) }
                        }

                        val touchSlop = viewConfiguration.touchSlop
                        var horizontalLocked = false
                        var canceledByScroll = false
                        var totalDx = 0f
                        var totalDy = 0f

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            totalDx = change.position.x - down.position.x
                            totalDy = change.position.y - down.position.y

                            if (!horizontalLocked) {
                                if (change.isConsumed || abs(totalDy) > touchSlop) {
                                    canceledByScroll = true
                                    break
                                }
                                if (onSwipeToggle != null && abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.25f) {
                                    horizontalLocked = true
                                    change.consume()
                                }
                            } else {
                                change.consume()
                            }
                        }

                        if (pressedAnim != null) {
                            scope.launch { pressedAnim.animateTo(0f, MotionSpecs.MorphPress) }
                        }

                        if (horizontalLocked && abs(totalDx) > swipeThresholdPx && onSwipeToggle != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSwipeToggle(!isGrid)
                        } else if (!canceledByScroll && !horizontalLocked && hitIdx in items.indices && hypot(totalDx, totalDy) <= touchSlop) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onItemClick(items[hitIdx])
                        }
                    }
                }
        ) {
            // Layer 1 & 2: Idle full-list HWUI RenderNode + Flight-only viewport culling (zero blank scroll & 120fps morph!)
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE")
                val animating = isMorphAnimating
                if (animating) {
                    @Suppress("UNUSED_VARIABLE")
                    val scrollTick = activeScrollBucket.intValue
                }
                val mc = modeP.value.coerceIn(0f, 1f)
                val winY = stageWindowYRef[0]
                val visTop = -winY - cellHPx * 2f
                val visBottom = screenHeightPx - winY + cellHPx * 2f

                // Dividers & Chevrons (viewport culled during flight; full HWUI RenderNode at rest)
                for (i in items.indices) {
                    val rowTop = i * rowHPx
                    if (animating && (rowTop + rowHPx < visTop || rowTop > visBottom)) continue
                    val item = items[i]
                    val t = flights[item.id]?.value ?: targetVal
                    val tc = t.coerceIn(0f, 1f)

                    if (i < items.lastIndex && mc > 0.01f) {
                        val yLine = rowTop + rowHPx - hairStrokePx
                        drawLine(
                            color = dividerBaseColor.copy(alpha = dividerBaseColor.alpha * mc),
                            start = Offset(listTextXPx, yLine),
                            end = Offset(stageWPx, yLine),
                            strokeWidth = hairStrokePx
                        )
                    }

                    if (tc > 0.01f) {
                        val left = stageWPx - pad2Px - chevWPx - chevSlidePx * (1f - tc)
                        val top = rowTop + rowHPx / 2f - chevHPx / 2f
                        chevPathObj.rewind()
                        chevPathObj.moveTo(left + dp1Px, top + dp1Px)
                        chevPathObj.lineTo(left + chevWPx - dp1Px, top + chevHPx / 2f)
                        chevPathObj.lineTo(left + dp1Px, top + chevHPx - dp1Px)
                        drawPath(
                            path = chevPathObj,
                            color = chevBaseColor.copy(alpha = chevBaseColor.alpha * tc),
                            style = Stroke(width = chevStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                // Flying covers (viewport culled during flight; full HWUI RenderNode at rest so scrolling never drops images!)
                for (i in items.indices) {
                    val item = items[i]
                    val geo = geos[i]
                    val t = flights[item.id]?.value ?: targetVal
                    val fy = geo.coverG.y + (geo.coverL.y - geo.coverG.y) * t
                    if (animating && (fy + coverHPx < visTop || fy > visBottom)) continue

                    val bmp = covers[resolvedUrls[i]]
                    val pr = presses[item.id]?.value ?: 0f
                    val dir = if (i % 2 == 0) 1f else -1f
                    val s = sin(PI * t).toFloat()

                    val fx = geo.coverG.x + (geo.coverL.x - geo.coverG.x) * t
                    val fw = (geo.coverG.w + (geo.coverL.w - geo.coverG.w) * t).coerceAtLeast(minCoverPx)
                    val fh = (geo.coverG.h + (geo.coverL.h - geo.coverG.h) * t).coerceAtLeast(minCoverPx)
                    val fr = (rGridPx + (rListPx - rGridPx) * t).coerceAtLeast(0f)

                    val centerX = fx + fw / 2f + dir * coverSwingPx * s
                    val centerY = fy + fh / 2f - coverLiftPx * s
                    val tiltDeg = dir * 3.2f * s
                    val totalScale = (1f + 0.05f * s) * (1f - 0.06f * pr)

                    translate(left = centerX, top = centerY) {
                        rotate(degrees = tiltDeg, pivot = Offset.Zero) {
                            scale(scale = totalScale, pivot = Offset.Zero) {
                                // Subtle lift shadow ONLY during mid-flight arc (keeps resting white layout ultra-clean!)
                                val flightLift = abs(s).coerceIn(0f, 1f)
                                if (flightLift > 0.02f) {
                                    val pad = 2.5f * dp1Px
                                    drawRoundRect(
                                        color = Color.Black.copy(alpha = (0.14f * flightLift * (1f - 0.25f * pr)).coerceIn(0f, 0.2f)),
                                        topLeft = Offset(-fw / 2f - pad, -fh / 2f + shadowLiftYPx * flightLift),
                                        size = Size(fw + pad * 2f, fh + pad),
                                        cornerRadius = CornerRadius(fr + pad * 0.4f, fr + pad * 0.4f)
                                    )
                                }

                                clipPathObj.rewind()
                                clipPathObj.addRoundRect(
                                    RoundRect(
                                        left = -fw / 2f,
                                        top = -fh / 2f,
                                        right = fw / 2f,
                                        bottom = fh / 2f,
                                        cornerRadius = CornerRadius(fr, fr)
                                    )
                                )
                                clipPath(clipPathObj) {
                                    if (bmp != null) {
                                        val bmpRatio = bmp.width.toFloat() / bmp.height.toFloat()
                                        val dstRatio = fw / fh
                                        val srcW: Int
                                        val srcH: Int
                                        val srcX: Int
                                        val srcY: Int
                                        if (bmpRatio > dstRatio) {
                                            srcH = bmp.height
                                            srcW = (bmp.height * dstRatio).roundToInt().coerceIn(1, bmp.width)
                                            srcX = (bmp.width - srcW) / 2
                                            srcY = 0
                                        } else {
                                            srcW = bmp.width
                                            srcH = (bmp.width / dstRatio).roundToInt().coerceIn(1, bmp.height)
                                            srcX = 0
                                            srcY = (bmp.height - srcH) / 2
                                        }
                                        drawImage(
                                            image = bmp,
                                            srcOffset = IntOffset(srcX, srcY),
                                            srcSize = IntSize(srcW, srcH),
                                            dstOffset = IntOffset((-fw / 2f).roundToInt(), (-fh / 2f).roundToInt()),
                                            dstSize = IntSize(fw.roundToInt().coerceAtLeast(1), fh.roundToInt().coerceAtLeast(1)),
                                            filterQuality = FilterQuality.Low
                                        )
                                    } else {
                                        val sh = skelShiftState?.value ?: 0.5f
                                        val sx = -fw / 2f + fw * sh
                                        drawRect(
                                            brush = Brush.linearGradient(
                                                colors = listOf(skelBaseColor, skelHiColor, skelBaseColor),
                                                start = Offset(sx - fw * 0.45f, -fh / 2f),
                                                end = Offset(sx + fw * 0.45f, fh / 2f)
                                            ),
                                            topLeft = Offset(-fw / 2f, -fh / 2f),
                                            size = Size(fw, fh)
                                        )
                                    }
                                }

                                val inset = hairStrokePx * 0.5f
                                val hr = (fr - inset).coerceAtLeast(0f)
                                drawRoundRect(
                                    color = coverHairColor,
                                    topLeft = Offset(-fw / 2f + inset, -fh / 2f + inset),
                                    size = Size((fw - inset * 2f).coerceAtLeast(1f), (fh - inset * 2f).coerceAtLeast(1f)),
                                    cornerRadius = CornerRadius(hr, hr),
                                    style = Stroke(width = hairStrokePx)
                                )
                            }
                        }
                    }
                }
            }

            // Layer 3: Zero-relayout GPU-only Morphing Typography
            val titleFixedMaxWDp = with(density) {
                min(cellWPx / (13.5f / 15.5f), (stageWPx - listTextXPx - 74.dp.toPx())).coerceAtLeast(100f).toDp()
            }
            val detailFixedMaxWDp = with(density) {
                min(cellWPx / (11.5f / 12.5f), (stageWPx - listTextXPx - 74.dp.toPx())).coerceAtLeast(96f).toDp()
            }
            val tagFixedMaxWDp = 84.dp

            items.forEachIndexed { i, item ->
                val geo = geos[i]
                val dir = if (i % 2 == 0) 1f else -1f
                val flightAnim = flights[item.id]
                val pressAnim = presses[item.id]
                val readT: () -> Float = { flightAnim?.value ?: targetVal }
                val readPress: () -> Float = { pressAnim?.value ?: 0f }

                MorphStageText(
                    text = item.title,
                    progress = readT,
                    press = readPress,
                    gridAnchor = geo.titleG,
                    listAnchor = geo.titleL,
                    fixedMaxWidth = titleFixedMaxWDp,
                    fromSp = 13.5f,
                    toSp = 15.5f,
                    fontWeight = FontWeight.Bold,
                    color = inkPrimary,
                    alignRight = false,
                    sidePx = dir * coverSwingPx,
                    liftPx = -coverLiftPx,
                    dimOnPress = true
                )
                MorphStageText(
                    text = item.detail,
                    progress = readT,
                    press = readPress,
                    gridAnchor = geo.detailG,
                    listAnchor = geo.detailL,
                    fixedMaxWidth = detailFixedMaxWDp,
                    fromSp = 11.5f,
                    toSp = 12.5f,
                    fontWeight = FontWeight.Normal,
                    color = inkSecondary,
                    alignRight = false,
                    sidePx = dir * detailSwingPx,
                    liftPx = -detailLiftPx,
                    dimOnPress = true
                )
                MorphStageText(
                    text = item.tag,
                    progress = readT,
                    press = readPress,
                    gridAnchor = geo.tagG,
                    listAnchor = geo.tagL,
                    fixedMaxWidth = tagFixedMaxWDp,
                    fromSp = 14f,
                    toSp = 15.5f,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (item.tagHighlight) accentPriceColor else inkSecondary,
                    alignRight = true,
                    sidePx = dir * tagSwingPx,
                    liftPx = -tagLiftPx,
                    dimOnPress = false,
                    tabular = true
                )
            }
        }
    }
}

/**
 * 120fps 纯 GPU 连续缩放飞行文字：
 * - 固定测量宽度（动画全程零 re-measure、零重组、零 Brush 分配）
 * - 全部位置、缩放与中段呼吸感(opacity = 1 - 0.42·|sin(πt)|)仅在 graphicsLayer 矩阵更新
 */
@Composable
private fun MorphStageText(
    text: String,
    progress: () -> Float,
    press: () -> Float,
    gridAnchor: MorphAnchor,
    listAnchor: MorphAnchor,
    fixedMaxWidth: Dp,
    fromSp: Float,
    toSp: Float,
    fontWeight: FontWeight,
    color: Color,
    alignRight: Boolean,
    sidePx: Float,
    liftPx: Float,
    dimOnPress: Boolean,
    tabular: Boolean = false
) {
    val dimFactor = if (dimOnPress) 0.3f else 0f
    Text(
        text = text,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontSize = toSp.sp,
            fontWeight = fontWeight,
            color = color,
            letterSpacing = if (fontWeight == FontWeight.Bold) (-0.2).sp else 0.05.sp,
            fontFeatureSettings = if (tabular) "tnum" else null
        ),
        modifier = Modifier
            .widthIn(max = fixedMaxWidth)
            .graphicsLayer {
                val t = progress()
                val s = sin(PI * t).toFloat()
                val breath = abs(s).coerceIn(0f, 1f)
                val sc = ((fromSp + (toSp - fromSp) * t) / toSp).coerceAtLeast(0.3f)
                val ax = gridAnchor.x + (listAnchor.x - gridAnchor.x) * t + sidePx * s
                val cy = gridAnchor.cy + (listAnchor.cy - gridAnchor.cy) * t + liftPx * s
                transformOrigin = TransformOrigin(if (alignRight) 1f else 0f, 0.5f)
                scaleX = sc
                scaleY = sc
                translationX = if (alignRight) ax - size.width else ax
                translationY = cy - size.height / 2f
                alpha = ((1f - 0.42f * breath) * (1f - dimFactor * press())).coerceIn(0f, 1f)
            }
    )
}
