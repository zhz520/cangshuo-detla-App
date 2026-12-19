package cn.zhanxingge.club.core.designsystem.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.saveable.rememberSaveable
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
import cn.zhanxingge.club.core.model.ConfirmDialogState
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.toYuan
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

    // 1. Blur-Scale Modal Dialog (blur-scale-modal-dialog.tsx)
    val ModalPresent: SpringSpec<Float> = swiftSpring(0.52f, 0.68f)
    val ModalDepthIn: SpringSpec<Float> = swiftSpring(0.60f, 1.00f)
    val ModalDismiss: SpringSpec<Float> = swiftSpring(0.42f, 1.00f)
    val ModalSettle: SpringSpec<Float> = swiftSpring(0.42f, 0.78f)
    val ModalPress: SpringSpec<Float> = swiftSpring(0.16f, 0.85f)

    // 2. Multi-Detent Spring Sheet (multi-detent-spring-sheet.tsx)
    val SheetSnap: SpringSpec<Float> = swiftSpring(0.42f, 0.84f)
    val SheetDrop: SpringSpec<Float> = swiftSpring(0.44f, 0.86f)
    val SheetPress: SpringSpec<Float> = swiftSpring(0.34f, 0.82f)

    // 3. Elastic Quantity Stepper (elastic-quantity-stepper.tsx)
    val StepperSettle: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 246.7f)
    val StepperRoll: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 273.4f)
    val StepperLayout: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 304.6f)
    val EaseOutQuad = Easing { x -> 1f - (1f - x) * (1f - x) }
    val EaseInOutQuad = Easing { x -> if (x < 0.5f) 2f * x * x else 1f - (-2f * x + 2f).pow(2) / 2f }
    val EaseOutCubic = Easing { x -> 1f - (1f - x).pow(3) }

    // 4. Grid-to-List Layout Morph (grid-to-list-layout-morph.tsx)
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

    // 6. Spring Star Rating Micro-Pop (spring-star-rating-micro-pop.tsx)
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
    // 裁剪和按压透明度共用一层，避免每张列表卡片嵌套两个 RenderNode。
    this
        .graphicsLayer {
            this.shape = shape
            clip = true
            alpha = 1f - 0.14f * pressP
        }
        .then(
            if (showHighlight) {
                Modifier.drawBehind {
                    if (pressP > 0.01f) {
                        drawRect(hiColor.copy(alpha = 0.08f * pressP))
                    }
                }
            } else Modifier
        )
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
   2. Blur-Scale Modal Dialog（居中缩放模糊弹窗）
      1:1 保留 blur-scale-modal-dialog.tsx 参数：
      SPRING_PRESENT(0.52, 0.68) · SPRING_DEPTH_IN(0.60, 1.0) · SPRING_DISMISS(0.42, 1.0)
      背景层随弹窗缩放至 0.94 + API 31+ 真机高斯模糊，弹窗支持拖拽阻尼微缩
   ============================================================================ */

@Composable
fun BlurScaleModalOverlay(
    state: ConfirmDialogState?,
    onDismiss: () -> Unit
) {
    var renderedState by remember { mutableStateOf<ConfirmDialogState?>(null) }
    val presented = remember { Animatable(0f) }
    val dragX = remember { Animatable(0f) }
    val dragY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(state) {
        if (state != null) {
            renderedState = state
            dragX.snapTo(0f)
            dragY.snapTo(0f)
            presented.animateTo(1f, MotionSpecs.ModalPresent)
        } else if (renderedState != null) {
            presented.animateTo(0f, MotionSpecs.ModalDismiss)
            renderedState = null
        }
    }

    val active = renderedState ?: return
    val p = presented.value
    if (p <= 0.005f && state == null) return

    val dragDist = hypot(dragX.value, dragY.value)
    val dragProgress = (dragDist / 360f).coerceIn(0f, 1f)
    val baseScale = 0.86f + 0.14f * p
    val dragScale = 1f - 0.06f * dragProgress

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D14).copy(alpha = (0.44f * p).coerceIn(0f, 0.5f)))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .graphicsLayer {
                    scaleX = baseScale * dragScale
                    scaleY = baseScale * dragScale
                    translationX = dragX.value
                    translationY = dragY.value + (1f - p) * 28f
                    alpha = p.coerceIn(0f, 1f)
                }
                .pointerInput(active) {
                    detectDragGestures(
                        onDragEnd = {
                            val d = hypot(dragX.value, dragY.value)
                            if (d > 220f) {
                                onDismiss()
                            } else {
                                scope.launch { dragX.animateTo(0f, MotionSpecs.ModalSettle) }
                                scope.launch { dragY.animateTo(0f, MotionSpecs.ModalSettle) }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragX.animateTo(0f, MotionSpecs.ModalSettle) }
                            scope.launch { dragY.animateTo(0f, MotionSpecs.ModalSettle) }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            dragX.snapTo(dragX.value + dragAmount.x * 0.42f)
                            dragY.snapTo(dragY.value + dragAmount.y * 0.42f)
                        }
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = IosShapes.Dialog,
            color = AppColors.BgSurface.copy(alpha = 0.97f),
            shadowElevation = 24.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.8.dp, AppColors.BorderHairline, IosShapes.Dialog)
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = if (active.danger) Icons.Rounded.Warning else Icons.Rounded.Info,
                    contentDescription = null,
                    tint = if (active.danger) AppColors.Crimson else AppColors.InkPrimary,
                    modifier = Modifier.size(34.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = active.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.InkPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = active.description,
                    fontSize = 13.5.sp,
                    color = AppColors.InkSecondary,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (active.cancelText != null) {
                        OutlineButton(
                            text = active.cancelText!!,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    PrimaryButton(
                        text = active.confirmText,
                        onClick = {
                            val cb = active.onConfirm
                            onDismiss()
                            cb?.invoke()
                        },
                        pill = true,
                        bgColor = if (active.danger) AppColors.Crimson else AppColors.Obsidian,
                        contentColor = if (active.danger) Color.White else if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * 背景景深模糊与微缩修饰符（配合 BlurScaleModalOverlay：1.0 → 0.94 + API 31+ Blur）
 */
@Composable
fun Modifier.modalDepthBlur(isModalOpen: Boolean): Modifier {
    val depth by animateFloatAsState(
        targetValue = if (isModalOpen) 1f else 0f,
        animationSpec = if (isModalOpen) MotionSpecs.ModalDepthIn else MotionSpecs.ModalDismiss,
        label = "modalDepth"
    )
    val scale = 1f - 0.06f * depth
    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && depth > 0.02f) {
        Modifier.blur((depth * 12f).dp)
    } else Modifier
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(blurMod)
}

/* ============================================================================
   3. Multi-Detent Spring Sheet（多档位吸附底部抽屉）
      1:1 保留 multi-detent-spring-sheet.tsx 参数：
      SNAP(0.42, 0.84) · DROP(0.44, 0.86) · PRESS(0.34, 0.82)
      三档位 Half(0.56) ↔ Full(0.88) ↔ Dismiss，带 0.2*velocity 预测吸附与手柄拉伸变形
   ============================================================================ */

@Composable
fun MultiDetentSpringSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val screenHpx = with(density) { config.screenHeightDp.dp.toPx() }
    val halfH = screenHpx * 0.56f
    val fullH = screenHpx * 0.88f

    val sheetH = remember { Animatable(0f) }
    val grab = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var currentDetent by remember { mutableIntStateOf(1) } // 1 = HALF, 2 = FULL

    LaunchedEffect(Unit) {
        sheetH.animateTo(halfH, MotionSpecs.SheetSnap)
    }

    fun snapToDetent(d: Int) {
        scope.launch {
            if (d <= 0) {
                grab.animateTo(0f, MotionSpecs.SheetDrop)
                sheetH.animateTo(0f, MotionSpecs.SheetDrop)
                onDismiss()
            } else {
                currentDetent = d
                val target = if (d == 2) fullH else halfH
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                launch { grab.animateTo(0f, MotionSpecs.SheetSnap) }
                sheetH.animateTo(target, MotionSpecs.SheetSnap)
            }
        }
    }

    val scrimAlpha = (sheetH.value / fullH * 0.48f).coerceIn(0f, 0.48f)
    val heightDp = with(density) { sheetH.value.coerceAtLeast(0f).toDp() }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = { snapToDetent(0) },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Height-linked Scrim (1:1 follows sheet height)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0D14).copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { snapToDetent(0) }
                    )
            )
            // Draggable Multi-Detent Sheet
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(heightDp.coerceAtLeast(1.dp)),
                shape = IosShapes.SheetTop,
                color = AppColors.BgSurface,
                shadowElevation = 20.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                ) {
                    // Interactive Bending Handle Bar (scaleX = 1 + 0.14 * grab)
                    var lastDragDelta by remember { mutableFloatStateOf(0f) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        lastDragDelta = 0f
                                        scope.launch { grab.animateTo(1f, MotionSpecs.SheetPress) }
                                    },
                                    onDragEnd = {
                                        val projected = sheetH.value - lastDragDelta * 6f
                                        val targetDetent = when {
                                            projected < halfH * 0.62f -> 0
                                            projected > (halfH + fullH) * 0.5f -> 2
                                            else -> 1
                                        }
                                        snapToDetent(targetDetent)
                                    },
                                    onDragCancel = { snapToDetent(currentDetent) }
                                ) { change, dragAmount ->
                                    change.consume()
                                    lastDragDelta = dragAmount
                                    scope.launch {
                                        val next = (sheetH.value - dragAmount).coerceIn(0f, fullH * 1.04f)
                                        sheetH.snapTo(next)
                                    }
                                }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                snapToDetent(if (currentDetent == 1) 2 else 1)
                            }
                            .padding(top = 12.dp, bottom = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.5.dp)
                                .graphicsLayer { scaleX = 1f + 0.14f * grab.value }
                                .clip(IosShapes.Pill)
                                .background(AppColors.InkMuted.copy(alpha = 0.36f))
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                        Box(
                            modifier = Modifier.size(32.dp).clip(CircleShape).clickable { snapToDetent(0) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Close, "关闭", tint = AppColors.InkMuted, modifier = Modifier.size(20.dp))
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 18.dp)
                            .padding(bottom = 18.dp),
                        content = content
                    )
                }
            }
        }
    }
}

/* ============================================================================
   4. Elastic Quantity Stepper & Elastic Number Ticker（弹性数字滚动切换）
      1:1 保留 elastic-quantity-stepper.tsx 参数：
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
                scaleX = 1f + abs(t) * 0.055f
                scaleY = 1f - abs(t) * 0.035f
                translationX = t * 3.5f
            }
            .height(32.dp)
            .clip(IosShapes.Pill)
            .background(AppColors.BgInput)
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
      1:1 完整保留 grid-to-list-layout-morph.tsx 弹簧、时序与轨迹参数：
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
                    val s = sin(PI * modeP).toFloat()
                    val sc = (1f + 0.08f * abs(s)) * (1f - 0.10f * pressP)
                    scaleX = sc
                    scaleY = sc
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
    val image: ImageKey,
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
 * 每个 LazyColumn 分组独立绘制封面和文字，保留横扫、按压及错峰弹簧形变。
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

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isDark = AppColors.darkMode

    val targetVal = if (isGrid) 0f else 1f
    val ids = remember(items) { items.map { it.id } }
    val modeP = remember(ids) { Animatable(targetVal) }
    val flights = remember(ids) { List(items.size) { Animatable(targetVal) } }
    val presses = remember(ids) { List(items.size) { Animatable(0f) } }

    // 首次挂载直接使用当前布局，滚动创建新组时不启动入场动画或逐项 snapTo。
    LaunchedEffect(ids, isGrid) {
        if (modeP.value == targetVal && flights.all { it.value == targetVal }) return@LaunchedEffect
        launch { modeP.animateTo(targetVal, MotionSpecs.MorphControl) }
        flights.forEachIndexed { i, flight ->
            launch {
                delay((if (isGrid) flights.lastIndex - i else i) * MotionSpecs.MorphStaggerMs)
                flight.animateTo(targetVal, MotionSpecs.MorphFlight)
            }
        }
    }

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

    // 可见性由 LazyColumn 管理，无需每个分组每帧回查窗口坐标。
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stageWPx = with(density) { maxWidth.toPx() }
        val cellWPx = (stageWPx - gridGapPx) / 2f
        val gridRows = (items.size + 1) / 2
        val gridStageHPx = gridRows * cellHPx + (gridRows - 1).coerceAtLeast(0) * gridGapPx
        val listStageHPx = items.size * rowHPx
        // 两个布局使用相同分组高度，切换时避免逐帧重新测量。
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

        // 每个可见分组独立持有位图。缓存淘汰不影响正在显示的图片，刷新换图按 URL 失效。
        val urls = remember(items) { items.map { it.imageUrl } }
        val covers = remember(urls) { urls.map { mutableStateOf(AppImageCache.preview(it)) } }
        if (LocalTabActive.current) LaunchedEffect(urls) {
            urls.forEachIndexed { i, url ->
                if (covers[i].value == null && url.isNotBlank()) {
                    launch { covers[i].value = AppImageCache.loadRemote(url, 360) }
                }
            }
        }
        val skelBaseColor = if (isDark) Color(0xFF1F2430) else Color(0xFFF1F3F6)
        val skelHiColor = if (isDark) Color(0xFF2D3546) else Color(0xFFF8FAFC)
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
                .pointerInput(items, isGrid, stageWPx) {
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

                        val pressedAnim = presses.getOrNull(hitIdx)
                        // 先分辨滚动与按压，不为每次甩动启动整组封面和文字的回弹。
                        val pressJob = pressedAnim?.let { anim ->
                            scope.launch {
                                delay(80)
                                anim.animateTo(1f, MotionSpecs.MorphPress)
                            }
                        }

                        val touchSlop = viewConfiguration.touchSlop
                        var horizontalLocked = false
                        var canceledByScroll = false
                        var totalDx = 0f
                        var totalDy = 0f

                        try {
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
                        } finally {
                            pressJob?.cancel()
                            if (pressedAnim != null && pressedAnim.value != 0f) {
                                scope.launch { pressedAnim.animateTo(0f, MotionSpecs.MorphPress) }
                            }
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
            Canvas(modifier = Modifier.fillMaxSize()) {
                val mc = modeP.value.coerceIn(0f, 1f)
                for (i in items.indices) {
                    val rowTop = i * rowHPx
                    val tc = flights[i].value.coerceIn(0f, 1f)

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

                for (i in items.indices) {
                    val geo = geos[i]
                    val t = flights[i].value
                    val fy = geo.coverG.y + (geo.coverL.y - geo.coverG.y) * t
                    val bmp = covers[i].value
                    val pr = presses[i].value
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
                                        drawRect(
                                            brush = Brush.linearGradient(
                                                colors = listOf(skelBaseColor, skelHiColor, skelBaseColor),
                                                start = Offset(-fw / 2f, -fh / 2f),
                                                end = Offset(fw / 2f, fh / 2f)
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
                val readT: () -> Float = { flights[i].value }
                val readPress: () -> Float = { presses[i].value }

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
                if (item.detail.isNotBlank()) MorphStageText(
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

@Composable
fun rememberProductLimit(services: List<ServiceItem>): MutableIntState =
    rememberSaveable(services.size, services.firstOrNull()?.id) { mutableIntStateOf(20) }

// 原生 Compose 2列网格 / 1列列表商品卡片：价格与销量清晰左对齐展示，永不裁切跑偏。
fun LazyListScope.serviceMorphRows(
    services: List<ServiceItem>,
    limit: MutableIntState,
    isGrid: Boolean,
    onServiceClick: (ServiceItem) -> Unit,
    savedIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
    onSwipeToggle: (Boolean) -> Unit
) {
    val count = min(limit.intValue, services.size)
    val visible = services.take(count)
    if (isGrid) {
        val rows = visible.chunked(2)
        items(
            count = rows.size,
            key = { "grid:${rows[it].first().id}" },
            contentType = { "product-grid-row" }
        ) { rowIdx ->
            val pair = rows[rowIdx]
            Row(
                modifier = modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { s ->
                    NativeProductGridCard(
                        service = s,
                        saved = s.id in savedIds,
                        onClick = { onServiceClick(s) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    } else {
        items(
            count = visible.size,
            key = { "list:${visible[it].id}" },
            contentType = { "product-list-row" }
        ) { idx ->
            val s = visible[idx]
            NativeProductListCard(
                service = s,
                saved = s.id in savedIds,
                onClick = { onServiceClick(s) },
                modifier = modifier.padding(bottom = 10.dp)
            )
        }
    }
    if (count < services.size) item(key = "more-products") {
        Box(
            modifier = modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp)
                .height(40.dp).clip(IosShapes.Pill).background(AppColors.BgSoftField)
                .tactileClickable(shape = IosShapes.Pill, pressedScale = 1f) { limit.intValue = min(count + 24, services.size) },
            contentAlignment = Alignment.Center
        ) {
            Text("加载更多商品（$count/${services.size}）", fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold, color = AppColors.InkSecondary)
        }
    }
}

@Composable
private fun NativeProductGridCard(
    service: ServiceItem,
    saved: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.BgSurface)
            .border(1.dp, AppColors.BorderHairline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.38f)
                .background(AppColors.BgInput)
        ) {
            AppImage(
                key = service.image,
                contentDescription = service.title,
                imageUrl = service.imageUrl,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                thumbnail = true
            )
            if (service.platform.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB314161A))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(service.platform, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1)
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = service.title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = if (saved) "已收藏 · ${service.desc}" else service.desc
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = AppColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = "¥${service.price.toYuan()}",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppColors.Crimson,
                    maxLines = 1,
                    softWrap = false
                )
                if (service.salesCount > 0) {
                    Text(
                        text = "已售 ${service.salesCount}",
                        fontSize = 10.5.sp,
                        color = AppColors.InkMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun NativeProductListCard(
    service: ServiceItem,
    saved: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.BgSurface)
            .border(1.dp, AppColors.BorderHairline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AppColors.BgInput)
        ) {
            AppImage(
                key = service.image,
                contentDescription = service.title,
                imageUrl = service.imageUrl,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                thumbnail = true
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = service.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (service.platform.isNotBlank()) {
                    Text(service.platform, fontSize = 10.5.sp, color = AppColors.InkMuted, maxLines = 1)
                }
            }
            val subtitle = if (saved) "已收藏 · ${service.desc}" else service.desc
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = AppColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = "¥${service.price.toYuan()}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppColors.Crimson,
                    maxLines = 1,
                    softWrap = false
                )
                if (service.salesCount > 0) {
                    Text(
                        text = "已售 ${service.salesCount}",
                        fontSize = 11.sp,
                        color = AppColors.InkMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/* ============================================================================
   6. Spring Star Rating Micro-Pop（五星评分微弹跳与星屑）
      1:1 保留 spring-star-rating-micro-pop.tsx 参数：
      dip(70ms→0.78) → snap(150ms→1.30/1.42) → SPRING_POP_SCALE(0.38, 0.42) + 4尖星屑爆发
   ============================================================================ */

@Composable
fun SpringStarRating(
    rating: Int,
    onRatingChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    starSize: Dp = 36.dp,
    showLabel: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val labels = remember { listOf("较差", "一般", "不错", "很满意", "超赞神级带飞") }
    val burstTrigger = remember { mutableIntStateOf(0) }

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 1..5) {
                val filled = i <= rating
                val isFinale = rating == 5 && i == 5
                val scale = remember { Animatable(1f) }
                val tilt = remember { Animatable(0f) }
                val sparkP = remember { Animatable(0f) }

                LaunchedEffect(rating, burstTrigger.intValue) {
                    if (filled && burstTrigger.intValue > 0) {
                        val staggerMs = (i - 1) * 42L
                        delay(staggerMs)
                        launch {
                            scale.animateTo(0.78f, tween(70, easing = MotionSpecs.EaseInOutQuad))
                            scale.animateTo(if (isFinale) 1.42f else 1.30f, tween(150, easing = MotionSpecs.EaseOutCubic))
                            scale.animateTo(1f, MotionSpecs.StarPopScale)
                        }
                        launch {
                            val sign = if (i % 2 == 0) 1f else -1f
                            tilt.animateTo(4f * sign, tween(70, easing = MotionSpecs.EaseInOutQuad))
                            tilt.animateTo(-14f * sign, tween(150, easing = MotionSpecs.EaseOutCubic))
                            tilt.animateTo(0f, MotionSpecs.StarPopTilt)
                        }
                        launch {
                            sparkP.snapTo(0f)
                            sparkP.animateTo(1f, tween(520, easing = MotionSpecs.EaseOutCubic))
                            sparkP.snapTo(0f)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(starSize + 10.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onRatingChange(i)
                            burstTrigger.intValue += 1
                        },
                    contentAlignment = Alignment.Center
                ) {
                    // 4-point starburst sparkles
                    val sp = sparkP.value
                    if (sp > 0.01f && sp < 0.99f) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val count = if (isFinale) 8 else 5
                            val maxR = size.minDimension * 0.56f
                            for (k in 0 until count) {
                                val ang = (k * 2.0 * PI / count) + (i * 0.35)
                                val dist = maxR * (0.28f + 0.72f * sp)
                                val px = cx + (cos(ang) * dist).toFloat()
                                val py = cy + (sin(ang) * dist).toFloat()
                                val r = (if (isFinale) 4.4f else 3.4f) * (1f - sp) * density
                                val col = if (k % 2 == 0) Color(0xFFFFC107) else Color(0xFFFFE082)
                                drawFourPointSparkle(px, py, r, col.copy(alpha = (1f - sp).coerceIn(0f, 1f)))
                            }
                        }
                    }

                    // 3D Glossy Star without zoom magnification
                    Canvas(
                        modifier = Modifier
                            .size(starSize)
                            .graphicsLayer {
                                rotationZ = tilt.value
                            }
                    ) {
                        val s = min(size.width, size.height)
                        val starPath = Path().apply {
                            val cx = s / 2f; val cy = s / 2f
                            val outer = s * 0.45f; val inner = s * 0.21f
                            for (k in 0 until 10) {
                                val ang = -PI / 2.0 + k * (PI / 5.0)
                                val rad = if (k % 2 == 0) outer else inner
                                val x = cx + (rad * cos(ang)).toFloat()
                                val y = cy + (rad * sin(ang)).toFloat()
                                if (k == 0) moveTo(x, y) else lineTo(x, y)
                            }
                            close()
                        }
                        if (filled) {
                            drawPath(
                                starPath,
                                brush = Brush.verticalGradient(listOf(Color(0xFFFFF08A), Color(0xFFF59E0B)))
                            )
                        } else {
                            drawPath(starPath, color = AppColors.InkMuted.copy(alpha = 0.26f))
                        }
                    }
                }
            }
        }
        if (showLabel && rating in 1..5) {
            Spacer(Modifier.height(6.dp))
            AnimatedContent(
                targetState = labels[rating - 1],
                transitionSpec = {
                    (slideInVertically(tween(420, easing = MotionSpecs.StarSmoothEase)) { it / 2 } +
                        fadeIn(tween(420, easing = MotionSpecs.StarSmoothEase))).togetherWith(
                        slideOutVertically(tween(260, easing = MotionSpecs.StarSmoothOutEase)) { -it / 2 } +
                            fadeOut(tween(260, easing = MotionSpecs.StarSmoothOutEase))
                    )
                },
                label = "starLabel"
            ) { text ->
                Text(
                    text = text,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.GoldText
                )
            }
        }
    }
}

private fun DrawScope.drawFourPointSparkle(cx: Float, cy: Float, r: Float, color: Color) {
    if (r <= 0.3f) return
    val inner = r * 0.28f
    val p = Path().apply {
        moveTo(cx, cy - r)
        quadraticTo(cx + inner * 0.4f, cy - inner * 0.4f, cx + r, cy)
        quadraticTo(cx + inner * 0.4f, cy + inner * 0.4f, cx, cy + r)
        quadraticTo(cx - inner * 0.4f, cy + inner * 0.4f, cx - r, cy)
        quadraticTo(cx - inner * 0.4f, cy - inner * 0.4f, cx, cy - r)
        close()
    }
    drawPath(p, color)
}

/* ============================================================================
   7. Heart Particle Spray Burst（红心粒子喷射点赞反馈）
      1:1 保留 heart-particle-spray-burst.tsx 物理模型：
      26 粒子扇形向上喷射（18 颗红心 + 8 颗光点）、drag=3.3、ang∈[-0.95,0.95]、
      pop = 1 + 0.42*exp(-6.5*dt)*sin(17*dt)、0.55s 扩散光环
   ============================================================================ */

private data class HeartParticle(
    val isDot: Boolean,
    val ang: Float,
    val speed: Float,
    val delay: Float,
    val life: Float,
    val base: Float,
    val rot0: Float,
    val wobF: Float,
    val wobP: Float,
    val swayA: Float,
    val grav: Float,
    val color: Color
)

private fun generateHeartParticles(seed: Int): List<HeartParticle> {
    var x = (seed.toLong() xor 0x9E3779B9L) and 0xFFFFFFFFL
    fun nextFloat(): Float {
        x = (x * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return (x and 0xFFFFFFL).toFloat() / 0x1000000.toFloat()
    }
    fun range(lo: Float, hi: Float) = lo + (hi - lo) * nextFloat()

    val coral = Color(0xFFFF6B81)
    val red = Color(0xFFF43F5E)
    val deep = Color(0xFFE11D48)

    return List(26) { i ->
        val isDot = i >= 18
        val tint = nextFloat()
        HeartParticle(
            isDot = isDot,
            ang = range(-0.95f, 0.95f) + range(-0.2f, 0.2f),
            speed = if (isDot) range(150f, 365f) else range(135f, 335f),
            delay = range(0f, 0.09f),
            life = if (isDot) range(0.9f, 1.7f) else range(1.25f, 2.15f),
            base = if (isDot) range(1.4f, 2.5f) else range(3.6f, 7.6f),
            rot0 = range(-0.45f, 0.45f),
            wobF = range(2.0f, 4.5f),
            wobP = range(0f, 6.28f),
            swayA = range(2f, 7f),
            grav = range(10f, 34f),
            color = when {
                tint < 0.34f -> coral
                tint < 0.80f -> red
                else -> deep
            }
        )
    }
}

@Composable
fun HeartParticleBurstButton(
    liked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp
) {
    val haptic = LocalHapticFeedback.current
    var burstSeq by remember { mutableIntStateOf(0) }
    // 列表初次组装不生成粒子；点击后才运行计时，逐帧只让 Canvas 重绘。
    val elapsedSec = remember { mutableFloatStateOf(0f) }
    val playing = burstSeq > 0 && liked && LocalTabActive.current
    if (playing) {
        LaunchedEffect(burstSeq) {
            val startNanos = withFrameNanos { it }
            do {
                elapsedSec.floatValue = (withFrameNanos { it } - startNanos) / 1_000_000_000f
            } while (elapsedSec.floatValue < 2.15f)
            burstSeq = 0
        }
    }

    Box(
        modifier = modifier
            .size(iconSize + 12.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val willLike = !liked
                onToggle()
                elapsedSec.floatValue = 0f
                burstSeq = if (willLike) burstSeq + 1 else 0
            },
        contentAlignment = Alignment.Center
    ) {
        // Particle burst + ring ripple drawn freely outside button bounds
        if (playing) {
            val particles = remember(burstSeq) { generateHeartParticles(burstSeq * 97 + 77) }
            Canvas(modifier = Modifier.size(iconSize + 12.dp)) {
                val dt = elapsedSec.floatValue
                val cx = size.width / 2f
                val cy = size.height / 2f
                val u = density * 0.42f

                // Ring ripple (0.55s)
                if (dt < 0.55f) {
                    val rp = 1f - (1f - dt / 0.55f).pow(3)
                    val rr = (10f + 18f * rp) * density * 0.85f
                    drawCircle(
                        color = Color(0xFFFF6B81).copy(alpha = (0.7f * (1f - rp)).coerceIn(0f, 1f)),
                        radius = rr,
                        center = Offset(cx, cy),
                        style = Stroke(width = (2.6f * (1f - rp) + 0.3f) * density)
                    )
                }

                // 26 fan-spraying heart & dot particles (drag = 3.3)
                val drag = 3.3f
                for (pt in particles) {
                    val a = dt - pt.delay
                    if (a <= 0f || a >= pt.life) continue
                    val e = 1f - exp(-drag * a)
                    val vx = sin(pt.ang) * pt.speed
                    val vy = -cos(pt.ang) * pt.speed
                    var x = (vx / drag) * e
                    var y = (vy / drag) * e + pt.grav * (a / drag - e / (drag * drag)) * drag
                    val sw = (a / 0.8f).coerceIn(0f, 1f)
                    x += sin(a * pt.wobF + pt.wobP) * pt.swayA * (sw * sw * (3f - 2f * sw))
                    y -= 6f * a
                    val p = a / pt.life
                    val grow = 1f - (1f - (a / 0.1f).coerceIn(0f, 1f)).pow(3)
                    val shrink = if (pt.isDot) 1f - 0.6f * p else max(0.12f, (1f - p).pow(1.15f))
                    val r = pt.base * grow * shrink * density * 0.62f
                    val alpha = min(1f, (1f - p) * 3.2f) * if (pt.isDot) 0.85f else 1f
                    val px = cx + x * u
                    val py = cy + y * u

                    if (pt.isDot || r < 1.5f * density) {
                        drawCircle(pt.color.copy(alpha = alpha), max(r, 1f), Offset(px, py))
                    } else {
                        val rotDeg = ((pt.rot0 + sin(a * pt.wobF * 0.8f + pt.wobP) * 0.22f) * 180f / PI).toFloat()
                        drawMiniHeart(px, py, r, rotDeg, pt.color.copy(alpha = alpha))
                    }
                }
            }
        }

        Client3DIcon(
            type = if (liked) Client3DIconType.FAV else Client3DIconType.FAV_OFF,
            size = iconSize
        )
    }
}

private fun DrawScope.drawMiniHeart(cx: Float, cy: Float, r: Float, rotDeg: Float, color: Color) {
    rotate(rotDeg, pivot = Offset(cx, cy)) {
        val p = Path().apply {
            moveTo(cx, cy + r * 0.85f)
            cubicTo(cx - r * 1.1f, cy + r * 0.1f, cx - r * 1.15f, cy - r * 0.8f, cx - r * 0.5f, cy - r * 0.85f)
            cubicTo(cx - r * 0.15f, cy - r * 0.88f, cx, cy - r * 0.55f, cx, cy - r * 0.35f)
            cubicTo(cx, cy - r * 0.55f, cx + r * 0.15f, cy - r * 0.88f, cx + r * 0.5f, cy - r * 0.85f)
            cubicTo(cx + r * 1.15f, cy - r * 0.8f, cx + r * 1.1f, cy + r * 0.1f, cx, cy + r * 0.85f)
            close()
        }
        drawPath(p, color)
    }
}

/* ============================================================================
   8. Geometric Petal Onboarding Wheel（几何花瓣环绕引导轮盘）
      1:1 保留 geometric-petal-onboarding-wheel.tsx 参数：
      花瓣 spring(omega=15..17, zeta=0.46..0.58) 交错绽放、scale=0.15+0.85*b、轮盘旋停
   ============================================================================ */

private fun dampedPetalSpring(t: Float, omega: Float, zeta: Float): Float {
    if (t <= 0f) return 0f
    val wd = omega * kotlin.math.sqrt(max(0.01f, 1f - zeta * zeta))
    val env = exp(-zeta * omega * t)
    return (1f - env * (cos(wd * t) + (zeta * omega / wd) * sin(wd * t))).coerceIn(0f, 1.35f)
}

@Composable
fun GeometricPetalOnboardingWheel(
    activeIndex: Int,
    labels: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val wheelAngle by animateFloatAsState(
        targetValue = -activeIndex * (360f / labels.size.coerceAtLeast(1)),
        animationSpec = spring(dampingRatio = 0.60f, stiffness = 225f), // omega=15, zeta=0.6
        label = "petalWheelRot"
    )
    var bloomTime by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(activeIndex) {
        val start = withFrameNanos { it }
        while (true) {
            val dt = (withFrameNanos { it } - start) / 1_000_000_000f
            bloomTime = dt
            if (dt >= 1.2f) break
        }
    }

    val accentColors = remember {
        listOf(
            Color(0xFFE5C07B) to Color(0xFFB7791F),
            Color(0xFF60A5FA) to Color(0xFF2563EB),
            Color(0xFF34D399) to Color(0xFF059669),
            Color(0xFFA78BFA) to Color(0xFF6D28D9)
        )
    }
    val (c1, c2) = accentColors[activeIndex % accentColors.size]

    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier = Modifier.size(168.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val orbitR = size.minDimension * 0.36f

                // Outer dashed halo ring
                drawCircle(
                    color = c1.copy(alpha = 0.22f),
                    radius = orbitR + 12f * density,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.2f * density)
                )

                // 6 Geometric petals blooming with staggered spring(omega=17, zeta=0.46)
                for (k in 0 until 6) {
                    val delay = k * 0.055f
                    val b = dampedPetalSpring(bloomTime - delay, omega = 17f, zeta = 0.46f)
                    val sc = max(0.001f, 0.15f + 0.85f * b)
                    val deg = wheelAngle + k * 60f
                    val rad = deg * PI / 180.0
                    val px = cx + (cos(rad) * orbitR).toFloat()
                    val py = cy + (sin(rad) * orbitR).toFloat()
                    val petalR = (if (k % 2 == 0) 15f else 11f) * density * sc

                    rotate(deg + 45f, pivot = Offset(px, py)) {
                        when (k % 3) {
                            0 -> { // Diamond petal
                                val dp = Path().apply {
                                    moveTo(px, py - petalR)
                                    lineTo(px + petalR * 0.72f, py)
                                    lineTo(px, py + petalR)
                                    lineTo(px - petalR * 0.72f, py)
                                    close()
                                }
                                drawPath(dp, brush = Brush.linearGradient(listOf(c1, c2), Offset(px - petalR, py - petalR), Offset(px + petalR, py + petalR)))
                            }
                            1 -> { // Ring petal
                                drawCircle(
                                    color = c1.copy(alpha = 0.85f),
                                    radius = petalR * 0.72f,
                                    center = Offset(px, py),
                                    style = Stroke(width = 3.2f * density)
                                )
                            }
                            else -> { // Leaf petal
                                drawRoundRect(
                                    brush = Brush.linearGradient(listOf(c1.copy(alpha = 0.9f), c2)),
                                    topLeft = Offset(px - petalR * 0.65f, py - petalR * 0.65f),
                                    size = Size(petalR * 1.3f, petalR * 1.3f),
                                    cornerRadius = CornerRadius(petalR * 0.55f)
                                )
                            }
                        }
                    }
                }

                // Center medallion blooming with spring(omega=15, zeta=0.58)
                val baseB = dampedPetalSpring(bloomTime, omega = 15f, zeta = 0.58f)
                val baseScale = max(0.001f, 0.35f + 0.65f * baseB)
                drawCircle(
                    brush = Brush.radialGradient(listOf(c1.copy(alpha = 0.32f), Color.Transparent), Offset(cx, cy), 44f * density * baseScale),
                    radius = 44f * density * baseScale,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    brush = Brush.linearGradient(listOf(c1, c2), Offset(cx - 26f * density, cy - 26f * density), Offset(cx + 26f * density, cy + 26f * density)),
                    radius = 27f * density * baseScale,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.6f),
                    radius = 24f * density * baseScale,
                    center = Offset(cx, cy),
                    style = Stroke(1.3f * density)
                )
            }
            Text(
                text = labels.getOrElse(activeIndex) { "" }.take(2),
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF14161A)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.forEachIndexed { idx, lbl ->
                val active = idx == activeIndex
                Box(
                    modifier = Modifier
                        .clip(IosShapes.Pill)
                        .background(if (active) c1 else Color.White.copy(alpha = 0.12f))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(idx)
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        lbl,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) Color(0xFF14161A) else Color.White.copy(alpha = 0.78f)
                    )
                }
            }
        }
    }
}

/* ============================================================================
   9. Ink Drop Circular Theme Flip（墨滴破屏暗黑模式切换）
      1:1 参考 ink-drop-circular-theme-flip.tsx 墨滴扩散覆盖时序（POUR_DUR 1.02s smoothstep）
      从触发点坐标向全屏圆形破屏扩散，零依赖纯 Canvas + 状态无缝切换暗黑/亮色主题
   ============================================================================ */

@Composable
fun InkDropThemeOverlay(
    triggerSeq: Int,
    originX: Float,
    originY: Float,
    targetDark: Boolean,
    onApplyTheme: () -> Unit
) {
    val progress = remember { Animatable(0f) }
    var animating by remember { mutableStateOf(false) }

    LaunchedEffect(triggerSeq) {
        if (triggerSeq > 0) {
            animating = true
            progress.snapTo(0f)
            // Phase 1: Ink drop pours outward covering screen (smoothstep 460ms)
            progress.animateTo(1f, tween(480, easing = CubicBezierEasing(0.32f, 0.04f, 0.22f, 1f)))
            onApplyTheme()
            // Phase 2: Soft radial fade revealing newly flipped theme (280ms)
            progress.animateTo(2f, tween(280, easing = MotionSpecs.EaseOutQuad))
            animating = false
            progress.snapTo(0f)
        }
    }

    if (!animating) return

    val p = progress.value
    val inkColor = if (targetDark) Color(0xFF0D0F14) else Color(0xFFFFFFFF)
    val rimColor = if (targetDark) AppColors.Gold else Color(0xFF15171C)

    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = if (originX >= 0f) originX else size.width * 0.85f
        val cy = if (originY >= 0f) originY else size.height * 0.12f
        val maxR = hypot(max(cx, size.width - cx), max(cy, size.height - cy)) * 1.12f

        if (p <= 1f) {
            val s = p * p * (3f - 2f * p)
            val r = maxR * s
            drawCircle(color = inkColor, radius = r, center = Offset(cx, cy))
            drawCircle(
                color = rimColor.copy(alpha = (0.45f * (1f - p)).coerceIn(0f, 0.45f)),
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = 6f * density * (1f - p * 0.6f))
            )
        } else {
            val fadeOutAlpha = (2f - p).coerceIn(0f, 1f)
            drawRect(color = inkColor.copy(alpha = fadeOutAlpha))
        }
    }
}

/* ============================================================================
   10. Color-Block Focus Timer Cards（商品详情页展开与规格卡弹性切卡动效）
       1:1 保留 color-block-focus-timer-cards.swift 弹簧引擎：
       FocusOpen(w=13.5, z=0.70) · FocusPress(w=30, z=0.75, scale=1-0.055*press)
   ============================================================================ */

@Composable
fun FocusExpandEntrance(
    key: Any,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // 遵循页面过渡规范：进入详情页不做整体放大动效，保持干净利落的原生滑入体验
    Box(modifier = modifier) {
        content()
    }
}

@Composable
fun FocusBlockPressCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = IosRoundedShape(12.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) AppColors.Obsidian.copy(alpha = if (AppColors.darkMode) 0.16f else 0.06f) else AppColors.BgSoftField)
            .tactileClickable(shape = shape, onClick = onClick),
        content = content
    )
}
