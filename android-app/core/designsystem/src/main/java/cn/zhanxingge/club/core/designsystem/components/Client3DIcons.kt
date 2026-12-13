package cn.zhanxingge.club.core.designsystem.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 全站统一图标尺寸规范（确保同类按钮大小严格一致，杜绝大小不一与灰底块）
 */
object AppIconSizes {
    val TopBar: Dp = 22.dp
    val NavTab: Dp = 24.dp
    val Shortcut: Dp = 28.dp
    val RowLeading: Dp = 24.dp
    val Inline: Dp = 16.dp
}

enum class Client3DIconType {
    // 首页核心 5 大 3D 图标
    PRICE,
    ORDER,
    RANK,
    PRESALE,
    AFTERSALE,

    // 玩家端底部 5 Tab 3D 图标 (Active 彩釉 / Inactive 磨砂银灰)
    TAB_HOME,
    TAB_HOME_OFF,
    TAB_CAT,
    TAB_CAT_OFF,
    TAB_TALENT,
    TAB_TALENT_OFF,
    TAB_MSG,
    TAB_MSG_OFF,
    TAB_ME,
    TAB_ME_OFF,

    // T5 我的订单 5 枚 3D 图标
    ORD_PAY,
    ORD_RUN,
    ORD_CHECK,
    ORD_RATE,
    ORD_REFUND,

    // 客户端通用功能与顶栏 3D 图标
    SEARCH,
    BELL,
    CART,
    SETTINGS,
    FIRE,
    CROWN,
    SHIELD,
    COUPON,
    FAV,
    FAV_OFF,
    CLUB,
    DND,
    JOIN,

    // 消息页与“我的”页专用透明背景 SVG 动画图标
    MSG_CS,
    MSG_GUARD,
    MSG_NOTICE,
    GAME_CARD,
    FEEDBACK,
    THEME_MODE,
    PRICING_TAG,

    // T2 分类 6 款独立游戏 3D 徽章
    GAME_HOK,
    GAME_PEACE,
    GAME_DELTA,
    GAME_LOL,
    GAME_VAL,
    GAME_JCC
}

private enum class Client3DMotion {
    PAGE_FLIP,
    BAG_LIFT,
    TROPHY_GLINT,
    HEAD_NOD,
    DOT_WAVE,
    CLOCK_TICK,
    HEART_BEAT,
    SPIN_CCW,
    BELL_SWING,
    SHIELD_PULSE,
    STAR_TWIST,
    TAB_POP
}

private fun Client3DIconType.defaultMotion(): Client3DMotion = when (this) {
    Client3DIconType.PRICE, Client3DIconType.PRICING_TAG, Client3DIconType.ORD_PAY, Client3DIconType.COUPON, Client3DIconType.JOIN, Client3DIconType.FEEDBACK -> Client3DMotion.PAGE_FLIP
    Client3DIconType.ORDER, Client3DIconType.CART -> Client3DMotion.BAG_LIFT
    Client3DIconType.RANK, Client3DIconType.CROWN, Client3DIconType.GAME_CARD -> Client3DMotion.TROPHY_GLINT
    Client3DIconType.PRESALE, Client3DIconType.MSG_CS, Client3DIconType.DND -> Client3DMotion.HEAD_NOD
    Client3DIconType.AFTERSALE, Client3DIconType.TAB_MSG -> Client3DMotion.DOT_WAVE
    Client3DIconType.ORD_RUN -> Client3DMotion.CLOCK_TICK
    Client3DIconType.FAV, Client3DIconType.FAV_OFF -> Client3DMotion.HEART_BEAT
    Client3DIconType.ORD_REFUND, Client3DIconType.SETTINGS, Client3DIconType.THEME_MODE -> Client3DMotion.SPIN_CCW
    Client3DIconType.BELL, Client3DIconType.MSG_NOTICE -> Client3DMotion.BELL_SWING
    Client3DIconType.SHIELD, Client3DIconType.MSG_GUARD, Client3DIconType.ORD_CHECK -> Client3DMotion.SHIELD_PULSE
    Client3DIconType.ORD_RATE, Client3DIconType.FIRE, Client3DIconType.SEARCH -> Client3DMotion.STAR_TWIST
    Client3DIconType.TAB_HOME, Client3DIconType.TAB_HOME_OFF,
    Client3DIconType.TAB_CAT, Client3DIconType.TAB_CAT_OFF,
    Client3DIconType.TAB_TALENT, Client3DIconType.TAB_TALENT_OFF,
    Client3DIconType.TAB_MSG_OFF,
    Client3DIconType.TAB_ME, Client3DIconType.TAB_ME_OFF,
    Client3DIconType.CLUB,
    Client3DIconType.GAME_HOK, Client3DIconType.GAME_PEACE, Client3DIconType.GAME_DELTA,
    Client3DIconType.GAME_LOL, Client3DIconType.GAME_VAL, Client3DIconType.GAME_JCC -> Client3DMotion.TAB_POP
}

private val NativeSpringEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 客户端全量 3D 立体动态图标（1:1 复刻设计稿 SVG 几何与多层次光泽，严格透明底色、零灰底块）：
 * - 使用 drawWithCache 缓存所有 Path/Brush，滚动与动画期零内存分配
 * - 按图标物理隐喻自动匹配差异化点击微动效（翻页/拎袋/奖杯浮光/点头/三点波动/指针走动/心跳/反转/摇铃/脉冲/星旋/底栏回弹）
 * - 传入 trigger > 0（点击计数累加）即在 GPU 层触发 120fps 丝滑微动效，静止时 0 帧重绘
 */
@Composable
fun Client3DIcon(
    type: Client3DIconType,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier,
    trigger: Int = 0,
    ambient: Boolean = false
) {
    val motion = remember(type) { type.defaultMotion() }
    val progress = if (trigger > 0) remember(type) { Animatable(0f) } else null

    if (progress != null) {
        LaunchedEffect(progress, trigger) {
            progress.snapTo(0f)
            val duration = when (motion) {
                Client3DMotion.TAB_POP -> 280
                Client3DMotion.SPIN_CCW -> 520
                else -> 460
            }
            progress.animateTo(1f, tween(duration, easing = NativeSpringEase))
            progress.snapTo(0f)
        }
    }

    // Subtle, tailored per-icon ambient life for the 5 featured home icons (zero recomposition: read only in draw/graphicsLayer!)
    val ambientPhaseState = if (ambient) {
        val inf = rememberInfiniteTransition(label = "iconAmbient_$type")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (type) {
                        Client3DIconType.PRICE -> 3600
                        Client3DIconType.ORDER -> 3200
                        Client3DIconType.RANK -> 3800
                        Client3DIconType.PRESALE -> 1800
                        Client3DIconType.AFTERSALE -> 2400
                        Client3DIconType.ORD_PAY -> 3300
                        Client3DIconType.ORD_RUN -> 4200
                        Client3DIconType.ORD_CHECK -> 3700
                        Client3DIconType.ORD_RATE -> 3500
                        Client3DIconType.ORD_REFUND -> 4600
                        Client3DIconType.COUPON -> 3900
                        Client3DIconType.FAV -> 3100
                        Client3DIconType.CLUB -> 4400
                        Client3DIconType.SETTINGS -> 5200
                        else -> 3600
                    },
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "ambPhase"
        )
    } else null

    val animModifier = if (progress != null || ambient) {
        Modifier.graphicsLayer {
            val p = progress?.value ?: 0f
            if (p > 0f) {
                when (motion) {
                    Client3DMotion.PAGE_FLIP -> {
                        transformOrigin = TransformOrigin(0.4f, 0.72f)
                        rotationZ = if (p < 0.45f) -9f * (p / 0.45f)
                        else if (p < 0.78f) -9f + 12f * ((p - 0.45f) / 0.33f)
                        else 3f * (1f - (p - 0.78f) / 0.22f)
                        translationY = -sin(p * PI).toFloat() * 4f
                    }
                    Client3DMotion.BAG_LIFT -> {
                        transformOrigin = TransformOrigin(0.5f, 0.82f)
                        val wave = sin(p * PI).toFloat()
                        translationY = -wave * 3.5f
                    }
                    Client3DMotion.TROPHY_GLINT -> {
                        val wave = sin(p * PI).toFloat()
                        translationY = -wave * 3f
                    }
                    Client3DMotion.HEAD_NOD -> {
                        transformOrigin = TransformOrigin(0.5f, 0.6f)
                        rotationZ = sin(p * PI * 2.0).toFloat() * 7.5f
                    }
                    Client3DMotion.HEART_BEAT -> {
                        val wave = sin(p * PI * 2.0).toFloat()
                        translationY = -kotlin.math.abs(wave) * 2.5f
                    }
                    Client3DMotion.SPIN_CCW -> {
                        rotationZ = if (type == Client3DIconType.SETTINGS) 90f * p else -360f * p
                    }
                    Client3DMotion.BELL_SWING -> {
                        transformOrigin = TransformOrigin(0.5f, 0.18f)
                        rotationZ = sin(p * PI * 2.5).toFloat() * 13f * (1f - p * 0.35f)
                    }
                    Client3DMotion.SHIELD_PULSE -> {
                        val wave = sin(p * PI).toFloat()
                        translationY = -wave * 2.2f
                    }
                    Client3DMotion.STAR_TWIST -> {
                        val wave = sin(p * PI).toFloat()
                        rotationZ = wave * 20f
                    }
                    Client3DMotion.TAB_POP -> {
                        val wave = sin(p * PI).toFloat()
                        translationY = -wave * 2.5f
                    }
                    Client3DMotion.DOT_WAVE, Client3DMotion.CLOCK_TICK -> {
                        val wave = sin(p * PI).toFloat()
                        translationY = -wave * 1.8f
                    }
                }
            } else if (ambientPhaseState != null) {
                val ph = ambientPhaseState.value
                when (type) {
                    Client3DIconType.ORDER -> {
                        val w = if (ph < 0.38f) sin((ph / 0.38f) * PI).toFloat() else 0f
                        translationY = -w * 1.8f * density
                    }
                    Client3DIconType.RANK -> {
                        val w = if (ph in 0.25f..0.60f) sin(((ph - 0.25f) / 0.35f) * PI).toFloat() else 0f
                        translationY = -w * 1.6f * density
                    }
                    Client3DIconType.ORD_PAY, Client3DIconType.COUPON -> {
                        val start = if (type == Client3DIconType.ORD_PAY) 0.05f else 0.55f
                        val w = if (ph in start..(start + 0.30f)) sin(((ph - start) / 0.30f) * PI).toFloat() else 0f
                        transformOrigin = TransformOrigin(0.4f, 0.75f)
                        rotationZ = -5f * w
                    }
                    Client3DIconType.ORD_RUN -> {
                        // 时钟：内部指针在矢量绘制中转动，外框保持稳重不放大
                    }
                    Client3DIconType.ORD_CHECK -> {
                        val w = if (ph in 0.35f..0.62f) sin(((ph - 0.35f) / 0.27f) * PI).toFloat() else 0f
                        translationY = -1.4f * density * w
                    }
                    Client3DIconType.ORD_RATE -> {
                        val w = if (ph in 0.60f..0.88f) sin(((ph - 0.60f) / 0.28f) * PI).toFloat() else 0f
                        rotationZ = 14f * w
                    }
                    Client3DIconType.ORD_REFUND -> {
                        val w = if (ph in 0.10f..0.40f) ((ph - 0.10f) / 0.30f) else 0f
                        rotationZ = -180f * NativeSpringEase.transform(w)
                    }
                    Client3DIconType.FAV -> {
                        val w = if (ph in 0.45f..0.70f) sin(((ph - 0.45f) / 0.25f) * PI).toFloat() else 0f
                        translationY = -1.6f * density * w
                    }
                    Client3DIconType.CLUB -> {
                        val w = if (ph in 0.70f..0.95f) sin(((ph - 0.70f) / 0.25f) * PI).toFloat() else 0f
                        translationY = -1.6f * density * w
                    }
                    Client3DIconType.SETTINGS -> {
                        val w = if (ph in 0.30f..0.62f) ((ph - 0.30f) / 0.32f) else if (ph > 0.62f) 1f else 0f
                        rotationZ = 60f * NativeSpringEase.transform(w)
                    }
                    else -> {}
                }
            }
        }
    } else Modifier

    Spacer(
        modifier = modifier
            .requiredSize(size)
            .then(animModifier)
            .drawWithCache {
                val s = minOf(this.size.width, this.size.height)
                val key = type to s
                val cached = iconShapes.get(key) ?: buildIconCache(type, s).also { iconShapes.put(key, it) }
                onDrawBehind {
                    drawCachedIcon(type, s, cached, progress?.value ?: 0f, ambientPhaseState?.value ?: -1f)
                }
            }
    )
}

// 相同尺寸的矢量几何和画刷只读复用；动效进度仍属于每个独立图标。
private val iconShapes = android.util.LruCache<Pair<Client3DIconType, Float>, IconDrawCache>(64)

private class IconDrawCache(
    val brush1: Brush,
    val brush2: Brush? = null,
    val path1: Path? = null,
    val path2: Path? = null,
    val path3: Path? = null
)

private fun buildIconCache(type: Client3DIconType, s: Float): IconDrawCache {
    fun u(v: Float, base: Float = 64f) = s * (v / base)

    return when (type) {
        Client3DIconType.PRICE, Client3DIconType.PRICING_TAG -> {
            val yen = Path().apply {
                moveTo(u(42.8f), u(39.8f)); lineTo(u(46f), u(43.5f)); lineTo(u(49.2f), u(39.8f))
                moveTo(u(42.8f), u(44.2f)); lineTo(u(49.2f), u(44.2f))
                moveTo(u(42.8f), u(46.8f)); lineTo(u(49.2f), u(46.8f))
                moveTo(u(46f), u(43.5f)); lineTo(u(46f), u(49.2f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF87B8FF), Color(0xFF487EF8), Color(0xFF2850C8)), Offset(u(10f), u(8f)), Offset(u(52f), u(56f))),
                brush2 = Brush.linearGradient(listOf(Color(0xFFFFE285), Color(0xFFF59E0B)), Offset(u(36f), u(34f)), Offset(u(58f), u(56f))),
                path1 = yen
            )
        }

        Client3DIconType.ORDER -> {
            val bag = Path().apply {
                moveTo(u(12f), u(24f))
                quadraticTo(u(12f), u(19.5f), u(17f), u(19.5f))
                lineTo(u(47f), u(19.5f))
                quadraticTo(u(52f), u(19.5f), u(52f), u(24f))
                lineTo(u(54f), u(46.5f))
                quadraticTo(u(54.3f), u(54.5f), u(46.5f), u(54.5f))
                lineTo(u(17.5f), u(54.5f))
                quadraticTo(u(9.7f), u(54.5f), u(10f), u(46.5f))
                close()
            }
            val check = Path().apply {
                moveTo(u(22f), u(38f)); lineTo(u(28.5f), u(44.2f)); lineTo(u(41f), u(32f))
            }
            val bolt = Path().apply {
                moveTo(u(49.5f), u(37.5f)); lineTo(u(45.1f), u(43.3f)); lineTo(u(48.4f), u(43.3f))
                lineTo(u(47.5f), u(48.5f)); lineTo(u(51.9f), u(42.7f)); lineTo(u(48.6f), u(42.7f))
                close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF5CF2DC), Color(0xFF0EC5AC), Color(0xFF058A7D)), Offset(u(10f), u(18f)), Offset(u(54f), u(56f))),
                brush2 = Brush.linearGradient(listOf(Color(0xFFFFF099), Color(0xFFFF8C3A)), Offset(u(39f), u(30f)), Offset(u(57f), u(52f))),
                path1 = bag,
                path2 = check,
                path3 = bolt
            )
        }

        Client3DIconType.RANK -> {
            val cup = Path().apply {
                moveTo(u(15.5f), u(13.5f))
                quadraticTo(u(15.5f), u(10.5f), u(18.8f), u(10.5f))
                lineTo(u(45.2f), u(10.5f))
                quadraticTo(u(48.5f), u(10.5f), u(48.5f), u(13.5f))
                lineTo(u(48.5f), u(24.5f))
                cubicTo(u(48.5f), u(33.2f), u(41.2f), u(39.8f), u(32f), u(39.8f))
                cubicTo(u(22.8f), u(39.8f), u(15.5f), u(33.2f), u(15.5f), u(24.5f))
                close()
            }
            val handles = Path().apply {
                moveTo(u(16f), u(17.5f)); lineTo(u(9.5f), u(17.5f))
                cubicTo(u(9.5f), u(25.8f), u(13f), u(30.4f), u(18.8f), u(31.8f))
                moveTo(u(48f), u(17.5f)); lineTo(u(54.5f), u(17.5f))
                cubicTo(u(54.5f), u(25.8f), u(51f), u(30.4f), u(45.2f), u(31.8f))
            }
            val star = buildStarPath(u(32f), u(23.5f), u(7.4f), u(3.3f))
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFFFF0A6), Color(0xFFFFC138), Color(0xFFDB7B0A)), Offset(u(14f), u(10f)), Offset(u(50f), u(44f))),
                brush2 = Brush.linearGradient(listOf(Color(0xFF3C4353), Color(0xFF151820)), Offset(u(18f), u(46f)), Offset(u(46f), u(56f))),
                path1 = cup,
                path2 = handles,
                path3 = star
            )
        }

        Client3DIconType.PRESALE, Client3DIconType.MSG_CS -> {
            val micBoom = Path().apply {
                moveTo(u(50f), u(44.5f))
                cubicTo(u(50f), u(49.6f), u(44.2f), u(52.8f), u(36f), u(52.8f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF8CC9FF), Color(0xFF3A89FF), Color(0xFF1D54D4)), Offset(u(10f), u(10f)), Offset(u(54f), u(44f))),
                brush2 = Brush.linearGradient(listOf(Color(0xFF69B3FF), Color(0xFF1E5AD6)), Offset(u(8f), u(28f)), Offset(u(24f), u(48f))),
                path1 = micBoom
            )
        }

        Client3DIconType.AFTERSALE -> {
            val bubble = Path().apply {
                moveTo(u(13f), u(20f))
                cubicTo(u(13f), u(14.8f), u(17.2f), u(10.5f), u(22.5f), u(10.5f))
                lineTo(u(41.5f), u(10.5f))
                cubicTo(u(46.8f), u(10.5f), u(51f), u(14.8f), u(51f), u(20f))
                lineTo(u(51f), u(35.5f))
                cubicTo(u(51f), u(40.8f), u(46.8f), u(45f), u(41.5f), u(45f))
                lineTo(u(26.5f), u(45f))
                lineTo(u(16.8f), u(52f))
                quadraticTo(u(14f), u(53f), u(14f), u(50f))
                lineTo(u(14f), u(44.2f))
                cubicTo(u(13.2f), u(42.2f), u(13f), u(39.4f), u(13f), u(35.5f))
                close()
            }
            val shield = Path().apply {
                moveTo(u(47f), u(33f)); lineTo(u(55.5f), u(36.4f)); lineTo(u(55.5f), u(43.2f))
                cubicTo(u(55.5f), u(48.6f), u(51.8f), u(52.8f), u(47f), u(54.8f))
                cubicTo(u(42.2f), u(52.8f), u(38.5f), u(48.6f), u(38.5f), u(43.2f))
                lineTo(u(38.5f), u(36.4f)); close()
            }
            val chk = Path().apply {
                moveTo(u(43.8f), u(43.8f)); lineTo(u(46.1f), u(46.2f)); lineTo(u(50.5f), u(41.6f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFD5A6FF), Color(0xFFA254F7), Color(0xFF6926D4)), Offset(u(12f), u(10f)), Offset(u(52f), u(50f))),
                brush2 = Brush.linearGradient(listOf(Color(0xFF6EE7B7), Color(0xFF10B981)), Offset(u(38f), u(32f)), Offset(u(56f), u(54f))),
                path1 = bubble,
                path2 = shield,
                path3 = chk
            )
        }

        // --- Bottom Bar 5 Bespoke 3D Tab Icons (36x36 viewBox) ---
        Client3DIconType.TAB_HOME, Client3DIconType.TAB_HOME_OFF -> {
            val active = type == Client3DIconType.TAB_HOME
            val house = Path().apply {
                moveTo(u(6f, 36f), u(16.5f, 36f))
                lineTo(u(18f, 36f), u(6.5f, 36f))
                lineTo(u(30f, 36f), u(16.5f, 36f))
                lineTo(u(30f, 36f), u(27.5f, 36f))
                quadraticTo(u(30f, 36f), u(31f, 36f), u(26.5f, 36f), u(31f, 36f))
                lineTo(u(9.5f, 36f), u(31f, 36f))
                quadraticTo(u(6f, 36f), u(31f, 36f), u(6f, 36f), u(27.5f, 36f))
                close()
            }
            IconDrawCache(
                brush1 = if (active) Brush.linearGradient(listOf(Color(0xFF3F4656), Color(0xFF14161A)))
                else Brush.linearGradient(listOf(Color(0xFFD2D8E4), Color(0xFF9AA3B2))),
                path1 = house
            )
        }

        Client3DIconType.TAB_CAT, Client3DIconType.TAB_CAT_OFF -> {
            val active = type == Client3DIconType.TAB_CAT
            IconDrawCache(
                brush1 = if (active) Brush.linearGradient(listOf(Color(0xFF60A5FA), Color(0xFF2563EB)))
                else Brush.linearGradient(listOf(Color(0xFFD2D8E4), Color(0xFF9AA3B2))),
                brush2 = if (active) Brush.linearGradient(listOf(Color(0xFF333947), Color(0xFF14161A)))
                else Brush.linearGradient(listOf(Color(0xFFBFC7D6), Color(0xFF9AA3B2)))
            )
        }

        Client3DIconType.TAB_TALENT, Client3DIconType.TAB_TALENT_OFF -> {
            val active = type == Client3DIconType.TAB_TALENT
            val body = Path().apply {
                moveTo(u(7.5f, 36f), u(29.5f, 36f))
                cubicTo(u(8.5f, 36f), u(23.2f, 36f), u(12.6f, 36f), u(20f, 36f), u(18f, 36f), u(20f, 36f))
                cubicTo(u(23.4f, 36f), u(20f, 36f), u(27.5f, 36f), u(23.2f, 36f), u(28.5f, 36f), u(29.5f, 36f))
                quadraticTo(u(28.7f, 36f), u(31.5f, 36f), u(26.6f, 36f), u(31.5f, 36f))
                lineTo(u(9.4f, 36f), u(31.5f, 36f))
                quadraticTo(u(7.3f, 36f), u(31.5f, 36f), u(7.5f, 36f), u(29.5f, 36f))
                close()
            }
            IconDrawCache(
                brush1 = if (active) Brush.linearGradient(listOf(Color(0xFFFCD34D), Color(0xFFEA8C0C)))
                else Brush.linearGradient(listOf(Color(0xFFD2D8E4), Color(0xFF9AA3B2))),
                brush2 = if (active) Brush.linearGradient(listOf(Color(0xFF2B303C), Color(0xFF14161A)))
                else Brush.linearGradient(listOf(Color(0xFFC4CCD9), Color(0xFF949DAD))),
                path1 = body
            )
        }

        Client3DIconType.TAB_MSG, Client3DIconType.TAB_MSG_OFF -> {
            val active = type == Client3DIconType.TAB_MSG
            val bubble = Path().apply {
                moveTo(u(6f, 36f), u(16.5f, 36f))
                cubicTo(u(6f, 36f), u(10.7f, 36f), u(11.4f, 36f), u(6f, 36f), u(18f, 36f), u(6f, 36f))
                cubicTo(u(24.6f, 36f), u(6f, 36f), u(30f, 36f), u(10.7f, 36f), u(30f, 36f), u(16.5f, 36f))
                cubicTo(u(30f, 36f), u(22.3f, 36f), u(24.6f, 36f), u(27f, 36f), u(18f, 36f), u(27f, 36f))
                cubicTo(u(16.2f, 36f), u(27f, 36f), u(14.5f, 36f), u(26.6f, 36f), u(13f, 36f), u(26f, 36f))
                lineTo(u(7.5f, 36f), u(29.2f, 36f))
                lineTo(u(8.9f, 36f), u(23.8f, 36f))
                cubicTo(u(7.1f, 36f), u(21.8f, 36f), u(6f, 36f), u(19.3f, 36f), u(6f, 36f), u(16.5f, 36f))
                close()
            }
            IconDrawCache(
                brush1 = if (active) Brush.linearGradient(listOf(Color(0xFF60A5FA), Color(0xFF2563EB)))
                else Brush.linearGradient(listOf(Color(0xFFD2D8E4), Color(0xFF9AA3B2))),
                path1 = bubble
            )
        }

        Client3DIconType.TAB_ME, Client3DIconType.TAB_ME_OFF -> {
            val active = type == Client3DIconType.TAB_ME
            val arc = Path().apply {
                moveTo(u(11.5f, 36f), u(25.5f, 36f))
                cubicTo(u(12.8f, 36f), u(22.2f, 36f), u(15.2f, 36f), u(20.8f, 36f), u(18f, 36f), u(20.8f, 36f))
                cubicTo(u(20.8f, 36f), u(20.8f, 36f), u(23.2f, 36f), u(22.2f, 36f), u(24.5f, 36f), u(25.5f, 36f))
            }
            IconDrawCache(
                brush1 = if (active) Brush.linearGradient(listOf(Color(0xFF3C4354), Color(0xFF14161A)))
                else Brush.linearGradient(listOf(Color(0xFFD2D8E4), Color(0xFF9AA3B2))),
                path1 = arc
            )
        }

        // --- T5 My Orders 5 Dedicated 3D Icons (44x44 viewBox) ---
        Client3DIconType.ORD_PAY -> IconDrawCache(
            brush1 = Brush.linearGradient(listOf(Color(0xFF60A5FA), Color(0xFF2563EB)))
        )

        Client3DIconType.ORD_RUN -> IconDrawCache(
            brush1 = Brush.linearGradient(listOf(Color(0xFF5EEAD4), Color(0xFF0D9488)))
        )

        Client3DIconType.ORD_CHECK -> {
            val chk = Path().apply {
                moveTo(u(15.5f, 44f), u(22.5f, 44f)); lineTo(u(20f, 44f), u(27f, 44f)); lineTo(u(29f, 44f), u(17.5f, 44f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF6EE7B7), Color(0xFF16A34A))),
                path1 = chk
            )
        }

        Client3DIconType.ORD_RATE -> IconDrawCache(
            brush1 = Brush.linearGradient(listOf(Color(0xFFFEF08A), Color(0xFFF59E0B))),
            path1 = buildStarPath(u(22f, 44f), u(22.5f, 44f), u(15.5f, 44f), u(7.1f, 44f))
        )

        Client3DIconType.ORD_REFUND -> {
            val arrow = Path().apply {
                moveTo(u(17.5f, 44f), u(18f, 44f)); lineTo(u(13.5f, 44f), u(18f, 44f)); lineTo(u(13.5f, 44f), u(14f, 44f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFFCA5A5), Color(0xFFE11D48))),
                path1 = arrow
            )
        }

        // --- General Client 3D Icons ---
        Client3DIconType.SEARCH -> IconDrawCache(
            brush1 = Brush.linearGradient(listOf(Color(0xFF93C5FD), Color(0xFF2563EB)))
        )

        Client3DIconType.BELL, Client3DIconType.MSG_NOTICE -> {
            val bell = Path().apply {
                moveTo(u(9f, 36f), u(15.5f, 36f))
                cubicTo(u(9f, 36f), u(10.5f, 36f), u(13f, 36f), u(6.5f, 36f), u(18f, 36f), u(6.5f, 36f))
                cubicTo(u(23f, 36f), u(6.5f, 36f), u(27f, 36f), u(10.5f, 36f), u(27f, 36f), u(15.5f, 36f))
                cubicTo(u(27f, 36f), u(21f, 36f), u(29.5f, 36f), u(23f, 36f), u(30f, 36f), u(24.5f, 36f))
                lineTo(u(6f, 36f), u(24.5f, 36f))
                cubicTo(u(6.5f, 36f), u(23f, 36f), u(9f, 36f), u(21f, 36f), u(9f, 36f), u(15.5f, 36f))
                close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFFDE68A), Color(0xFFF59E0B))),
                path1 = bell
            )
        }

        Client3DIconType.CART -> {
            val body = Path().apply {
                moveTo(u(10.5f, 36f), u(12f, 36f)); lineTo(u(31.5f, 36f), u(12f, 36f))
                lineTo(u(29.2f, 36f), u(22.8f, 36f)); lineTo(u(12.2f, 36f), u(22.8f, 36f)); close()
            }
            val handle = Path().apply {
                moveTo(u(5f, 36f), u(8f, 36f)); lineTo(u(9f, 36f), u(8f, 36f))
                lineTo(u(12f, 36f), u(22.8f, 36f)); lineTo(u(27.5f, 36f), u(22.8f, 36f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF5EEAD4), Color(0xFF0D9488))),
                path1 = body,
                path2 = handle
            )
        }

        Client3DIconType.SETTINGS -> {
            val gear = Path().apply {
                val cx = s * 0.5f; val cy = s * 0.5f
                val outer = s * 0.41f; val inner = s * 0.30f
                for (i in 0 until 16) {
                    val ang = i * (2.0 * PI / 16.0)
                    val r = if (i % 2 == 0) outer else inner
                    val x = cx + (r * cos(ang)).toFloat()
                    val y = cy + (r * sin(ang)).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF94A3B8), Color(0xFF334155))),
                path1 = gear
            )
        }

        Client3DIconType.FIRE -> {
            val flame = Path().apply {
                moveTo(u(19.2f, 36f), u(4.5f, 36f))
                cubicTo(u(20.6f, 36f), u(9.8f, 36f), u(16.4f, 36f), u(12.2f, 36f), u(16.4f, 36f), u(16f, 36f))
                cubicTo(u(16.4f, 36f), u(18.2f, 36f), u(18f, 36f), u(19.6f, 36f), u(19.8f, 36f), u(19.6f, 36f))
                cubicTo(u(22.2f, 36f), u(19.6f, 36f), u(23.6f, 36f), u(17.4f, 36f), u(23.2f, 36f), u(14.5f, 36f))
                cubicTo(u(26.8f, 36f), u(17.2f, 36f), u(29f, 36f), u(21f, 36f), u(29f, 36f), u(24.8f, 36f))
                cubicTo(u(29f, 36f), u(29.8f, 36f), u(24.2f, 36f), u(33f, 36f), u(18.2f, 36f), u(33f, 36f))
                cubicTo(u(12f, 36f), u(33f, 36f), u(7.5f, 36f), u(28.8f, 36f), u(7.5f, 36f), u(23.4f, 36f))
                cubicTo(u(7.5f, 36f), u(17.6f, 36f), u(11.4f, 36f), u(12.4f, 36f), u(19.2f, 36f), u(4.5f, 36f))
                close()
            }
            IconDrawCache(
                brush1 = Brush.verticalGradient(listOf(Color(0xFFFDE047), Color(0xFFFB923C), Color(0xFFE11D48))),
                path1 = flame
            )
        }

        Client3DIconType.CROWN -> {
            val crown = Path().apply {
                moveTo(u(6f, 36f), u(25f, 36f)); lineTo(u(4f, 36f), u(12f, 36f)); lineTo(u(12.5f, 36f), u(17.5f, 36f))
                lineTo(u(18f, 36f), u(9f, 36f)); lineTo(u(23.5f, 36f), u(17.5f, 36f)); lineTo(u(32f, 36f), u(12f, 36f))
                lineTo(u(30f, 36f), u(25f, 36f)); close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFFEF08A), Color(0xFFD97706))),
                path1 = crown
            )
        }

        Client3DIconType.SHIELD, Client3DIconType.MSG_GUARD -> {
            val shield = Path().apply {
                moveTo(u(22f, 44f), u(6f, 44f)); lineTo(u(35f, 44f), u(11.2f, 44f)); lineTo(u(35f, 44f), u(21.6f, 44f))
                cubicTo(u(35f, 44f), u(29.8f, 44f), u(29.4f, 44f), u(35.8f, 44f), u(22f, 44f), u(38.5f, 44f))
                cubicTo(u(14.6f, 44f), u(35.8f, 44f), u(9f, 44f), u(29.8f, 44f), u(9f, 44f), u(21.6f, 44f))
                lineTo(u(9f, 44f), u(11.2f, 44f)); close()
            }
            val chk = Path().apply {
                moveTo(u(17f, 44f), u(22.2f, 44f)); lineTo(u(20.5f, 44f), u(25.6f, 44f)); lineTo(u(27.5f, 44f), u(18.5f, 44f))
            }
            IconDrawCache(
                brush1 = if (type == Client3DIconType.MSG_GUARD) Brush.linearGradient(listOf(Color(0xFF6EE7B7), Color(0xFF059669)))
                else Brush.linearGradient(listOf(Color(0xFF93C5FD), Color(0xFF1D4ED8))),
                path1 = shield,
                path2 = chk
            )
        }

        Client3DIconType.GAME_CARD -> {
            val pad = Path().apply {
                moveTo(u(10f, 44f), u(15f, 44f))
                quadraticTo(u(10f, 44f), u(11f, 44f), u(14.5f, 44f), u(11f, 44f))
                lineTo(u(29.5f, 44f), u(11f, 44f))
                quadraticTo(u(34f, 44f), u(11f, 44f), u(34f, 44f), u(15f, 44f))
                lineTo(u(36.5f, 44f), u(27.5f, 44f))
                cubicTo(u(37.2f, 44f), u(32f, 44f), u(33.5f, 44f), u(34.5f, 44f), u(30f, 44f), u(32f, 44f))
                lineTo(u(26.2f, 44f), u(28.5f, 44f))
                lineTo(u(17.8f, 44f), u(28.5f, 44f))
                lineTo(u(14f, 44f), u(32f, 44f))
                cubicTo(u(10.5f, 44f), u(34.5f, 44f), u(6.8f, 44f), u(32f, 44f), u(7.5f, 44f), u(27.5f, 44f))
                close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFA78BFA), Color(0xFF6366F1))),
                path1 = pad
            )
        }

        Client3DIconType.FEEDBACK -> {
            val pen = Path().apply {
                moveTo(u(26f, 44f), u(11f, 44f))
                lineTo(u(33f, 44f), u(18f, 44f))
                lineTo(u(21f, 44f), u(30f, 44f))
                lineTo(u(14f, 44f), u(30f, 44f))
                lineTo(u(14f, 44f), u(23f, 44f))
                close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF2563EB))),
                brush2 = Brush.linearGradient(listOf(Color(0xFFFDE68A), Color(0xFFF59E0B))),
                path1 = pen
            )
        }

        Client3DIconType.THEME_MODE -> {
            val moon = Path().apply {
                moveTo(u(28.5f, 36f), u(22.5f, 36f))
                cubicTo(u(24.5f, 36f), u(28.5f, 36f), u(15.5f, 36f), u(29.5f, 36f), u(10.5f, 36f), u(24.5f, 36f))
                cubicTo(u(6f, 36f), u(20f, 36f), u(7f, 36f), u(11.5f, 36f), u(13f, 36f), u(8f, 36f))
                cubicTo(u(14f, 36f), u(7.5f, 36f), u(15f, 36f), u(8.2f, 36f), u(14.6f, 36f), u(9.2f, 36f))
                cubicTo(u(13.4f, 36f), u(14.5f, 36f), u(17f, 36f), u(20.5f, 36f), u(23f, 36f), u(21.5f, 36f))
                cubicTo(u(25f, 36f), u(21.8f, 36f), u(27f, 36f), u(21.6f, 36f), u(28.5f, 36f), u(22.5f, 36f))
                close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF334155), Color(0xFF0F172A))),
                brush2 = Brush.linearGradient(listOf(Color(0xFFFDE68A), Color(0xFFF59E0B))),
                path1 = moon
            )
        }

        Client3DIconType.COUPON -> {
            val yen = Path().apply {
                moveTo(u(23.5f, 44f), u(17f, 44f)); lineTo(u(27.2f, 44f), u(21.2f, 44f)); lineTo(u(30.9f, 44f), u(17f, 44f))
                moveTo(u(23.5f, 44f), u(22.2f, 44f)); lineTo(u(30.9f, 44f), u(22.2f, 44f))
                moveTo(u(23.5f, 44f), u(25.2f, 44f)); lineTo(u(30.9f, 44f), u(25.2f, 44f))
                moveTo(u(27.2f, 44f), u(21.2f, 44f)); lineTo(u(27.2f, 44f), u(27.8f, 44f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFFDA4AF), Color(0xFFEF4444))),
                path1 = yen
            )
        }

        Client3DIconType.FAV, Client3DIconType.FAV_OFF -> {
            val heart = Path().apply {
                moveTo(u(22f, 44f), u(36f, 44f))
                cubicTo(u(22f, 44f), u(36f, 44f), u(8f, 44f), u(27.2f, 44f), u(8f, 44f), u(17.2f, 44f))
                cubicTo(u(8f, 44f), u(12.6f, 44f), u(11.6f, 44f), u(9.2f, 44f), u(15.8f, 44f), u(9.2f, 44f))
                cubicTo(u(18.5f, 44f), u(9.2f, 44f), u(20.8f, 44f), u(10.6f, 44f), u(22f, 44f), u(12.6f, 44f))
                cubicTo(u(23.2f, 44f), u(10.6f, 44f), u(25.5f, 44f), u(9.2f, 44f), u(28.2f, 44f), u(9.2f, 44f))
                cubicTo(u(32.4f, 44f), u(9.2f, 44f), u(36f, 44f), u(12.6f, 44f), u(36f, 44f), u(17.2f, 44f))
                cubicTo(u(36f, 44f), u(27.2f, 44f), u(22f, 44f), u(36f, 44f), u(22f, 44f), u(36f, 44f))
                close()
            }
            IconDrawCache(
                brush1 = if (type == Client3DIconType.FAV) Brush.linearGradient(listOf(Color(0xFFFDA4AF), Color(0xFFE11D48)))
                else Brush.linearGradient(listOf(Color(0xFFD2D8E4), Color(0xFFA6B0C2))),
                path1 = heart
            )
        }

        Client3DIconType.CLUB -> IconDrawCache(
            brush1 = Brush.linearGradient(listOf(Color(0xFF7DD3FC), Color(0xFF2563EB)))
        )

        Client3DIconType.DND -> {
            val moon = Path().apply {
                moveTo(u(32.5f, 44f), u(27.5f, 44f))
                cubicTo(u(27.8f, 44f), u(34.5f, 44f), u(17.5f, 44f), u(35.8f, 44f), u(11.8f, 44f), u(29.8f, 44f))
                cubicTo(u(6.4f, 44f), u(24.2f, 44f), u(7.6f, 44f), u(14.2f, 44f), u(14.6f, 44f), u(9.8f, 44f))
                cubicTo(u(15.6f, 44f), u(9.2f, 44f), u(16.8f, 44f), u(9.8f, 44f), u(16.5f, 44f), u(11f, 44f))
                cubicTo(u(15.1f, 44f), u(17.5f, 44f), u(19.5f, 44f), u(24.8f, 44f), u(26.5f, 44f), u(26.2f, 44f))
                cubicTo(u(28.5f, 44f), u(26.6f, 44f), u(30.6f, 44f), u(26.4f, 44f), u(32.5f, 44f), u(27.5f, 44f))
                close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFA5B4FC), Color(0xFF4F46E5))),
                path1 = moon
            )
        }

        Client3DIconType.JOIN -> {
            val shoulder = Path().apply {
                moveTo(u(11.5f, 44f), u(27.5f, 44f))
                cubicTo(u(12.3f, 44f), u(25.3f, 44f), u(13.8f, 44f), u(24.4f, 44f), u(15.5f, 44f), u(24.4f, 44f))
                cubicTo(u(17.2f, 44f), u(24.4f, 44f), u(18.7f, 44f), u(25.3f, 44f), u(19.5f, 44f), u(27.5f, 44f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF67E8F9), Color(0xFF0891B2))),
                path1 = shoulder
            )
        }

        // --- 6 Distinct Game 3D Badges (32x32 viewBox, 1:1 matching icons.js) ---
        Client3DIconType.GAME_HOK -> {
            val sword = Path().apply {
                moveTo(u(22f, 32f), u(9f, 32f)); lineTo(u(12f, 32f), u(19f, 32f))
                moveTo(u(17f, 32f), u(9f, 32f)); lineTo(u(22f, 32f), u(9f, 32f)); lineTo(u(22f, 32f), u(14f, 32f))
                moveTo(u(10f, 32f), u(17f, 32f)); lineTo(u(15f, 32f), u(22f, 32f))
                moveTo(u(8.5f, 32f), u(23f, 32f)); lineTo(u(11.5f, 32f), u(20f, 32f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF60A5FA), Color(0xFF1D4ED8))),
                path1 = sword
            )
        }

        Client3DIconType.GAME_PEACE -> {
            val ticks = Path().apply {
                moveTo(u(16f, 32f), u(7.8f, 32f)); lineTo(u(16f, 32f), u(11.5f, 32f))
                moveTo(u(16f, 32f), u(20.5f, 32f)); lineTo(u(16f, 32f), u(24.2f, 32f))
                moveTo(u(7.8f, 32f), u(16f, 32f)); lineTo(u(11.5f, 32f), u(16f, 32f))
                moveTo(u(20.5f, 32f), u(16f, 32f)); lineTo(u(24.2f, 32f), u(16f, 32f))
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFFDE047), Color(0xFFD97706))),
                path1 = ticks
            )
        }

        Client3DIconType.GAME_DELTA -> {
            val delta = Path().apply {
                moveTo(u(16f, 32f), u(8.5f, 32f)); lineTo(u(23.5f, 32f), u(22f, 32f)); lineTo(u(8.5f, 32f), u(22f, 32f)); close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFF34D399), Color(0xFF047857))),
                path1 = delta
            )
        }

        Client3DIconType.GAME_LOL -> {
            val crest = Path().apply {
                moveTo(u(16f, 32f), u(8f, 32f)); lineTo(u(22.5f, 32f), u(11.2f, 32f)); lineTo(u(22.5f, 32f), u(17.4f, 32f))
                cubicTo(u(22.5f, 32f), u(21.4f, 32f), u(19.6f, 32f), u(24f, 32f), u(16f, 32f), u(25.2f, 32f))
                cubicTo(u(12.4f, 32f), u(24f, 32f), u(9.5f, 32f), u(21.4f, 32f), u(9.5f, 32f), u(17.4f, 32f))
                lineTo(u(9.5f, 32f), u(11.2f, 32f)); close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFA78BFA), Color(0xFF6D28D9))),
                path1 = crest
            )
        }

        Client3DIconType.GAME_VAL -> {
            val valo = Path().apply {
                moveTo(u(9.2f, 32f), u(10.8f, 32f)); lineTo(u(15.3f, 32f), u(22f, 32f))
                lineTo(u(19.2f, 32f), u(22f, 32f)); lineTo(u(13.1f, 32f), u(10.8f, 32f)); close()
                moveTo(u(22.8f, 32f), u(10.8f, 32f)); lineTo(u(18.6f, 32f), u(18.2f, 32f))
                lineTo(u(22.8f, 32f), u(18.2f, 32f)); close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFFB7185), Color(0xFFBE123C))),
                path1 = valo
            )
        }

        Client3DIconType.GAME_JCC -> {
            val crown = Path().apply {
                moveTo(u(10f, 32f), u(19f, 32f)); lineTo(u(12.2f, 32f), u(11.5f, 32f))
                lineTo(u(16f, 32f), u(15f, 32f)); lineTo(u(19.8f, 32f), u(11.5f, 32f))
                lineTo(u(22f, 32f), u(19f, 32f)); close()
            }
            IconDrawCache(
                brush1 = Brush.linearGradient(listOf(Color(0xFFF9A8D4), Color(0xFFDB2777))),
                path1 = crown
            )
        }
    }
}

private fun DrawScope.drawCachedIcon(type: Client3DIconType, s: Float, c: IconDrawCache, animP: Float, amb: Float = -1f) {
    fun u(v: Float, base: Float = 64f) = s * (v / base)

    when (type) {
        Client3DIconType.PRICE, Client3DIconType.PRICING_TAG -> {
            val clickWave = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            val peek = if (clickWave > 0f) clickWave else if (amb >= 0f && amb < 0.42f) sin((amb / 0.42f) * PI).toFloat() else 0f
            rotate(7f + peek * 9.5f, pivot = Offset(u(34f), u(31f))) {
                drawRoundRect(Color(0xB8C8DDFF), Offset(u(17f), u(10f - peek * 3.5f)), Size(u(34f), u(42f)), CornerRadius(u(10f)))
            }
            drawRoundRect(c.brush1, Offset(u(12f), u(10f)), Size(u(36f), u(43f)), CornerRadius(u(10f)))
            drawRoundRect(Color.White.copy(alpha = 0.5f), Offset(u(13.5f), u(11.5f)), Size(u(33f), u(40f)), CornerRadius(u(8.5f)), style = Stroke(u(1.4f)))
            drawRoundRect(Color.White, Offset(u(19f), u(21f)), Size(u(15f + peek * 4f), u(3.2f)), CornerRadius(u(1.6f)))
            drawRoundRect(Color.White.copy(alpha = 0.82f), Offset(u(19f), u(28.5f)), Size(u(21f - peek * 2f), u(3f)), CornerRadius(u(1.5f)))
            drawRoundRect(Color.White.copy(alpha = 0.62f), Offset(u(19f), u(36f)), Size(u(16f + peek * 3f), u(3f)), CornerRadius(u(1.5f)))
            val coinR = u(10.5f + peek * 1.5f)
            val coinY = u(44f - clickWave * 3.2f)
            drawCircle(c.brush2!!, coinR, Offset(u(46f), coinY))
            drawCircle(Color.White, coinR, Offset(u(46f), coinY), style = Stroke(u(1.8f)))
            translate(top = -clickWave * u(3.2f)) {
                drawPath(c.path1!!, Color.White, style = Stroke(u(1.9f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        Client3DIconType.ORDER -> {
            val clickWave = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            val boltPulse = if (clickWave > 0f) clickWave else if (amb >= 0f && amb in 0.45f..0.85f) sin(((amb - 0.45f) / 0.40f) * PI).toFloat() else 0f
            drawArc(Color(0xFF0FB59D), 180f, 180f, false, Offset(u(21.5f), u(9.5f - clickWave * 3.2f)), Size(u(21f), u(18f)), style = Stroke(u(4.4f), cap = StrokeCap.Round))
            drawPath(c.path1!!, c.brush1)
            drawPath(c.path1, Color.White.copy(alpha = 0.35f), style = Stroke(u(1.4f)))
            clipRect(right = if (animP > 0f) u(20f + 24f * animP.coerceIn(0f, 1f)) else size.width) {
                drawPath(c.path2!!, Color.White, style = Stroke(u(3.5f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            val badgeR = u(9.5f + boltPulse * 1.6f)
            drawCircle(c.brush2!!, badgeR, Offset(u(48.5f), u(43f)))
            drawCircle(Color.White, badgeR, Offset(u(48.5f), u(43f)), style = Stroke(u(1.8f)))
            drawPath(c.path3!!, Color.White)
        }

        Client3DIconType.RANK -> {
            val clickWave = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            val starSpin = if (animP > 0f) animP * 72f else if (amb >= 0f && amb in 0.25f..0.62f) sin(((amb - 0.25f) / 0.37f) * PI).toFloat() * 18f else 0f
            drawPath(c.path2!!, Color(0xFFF5A51C), style = Stroke(u(3.6f), cap = StrokeCap.Round))
            drawPath(c.path1!!, c.brush1)
            drawLine(Color.White.copy(alpha = 0.65f), Offset(u(20.5f), u(15.5f)), Offset(u(22f), u(28.5f)), strokeWidth = u(2.2f), cap = StrokeCap.Round)
            drawRoundRect(Color(0xFFE2880F), Offset(u(28.5f), u(39f)), Size(u(7f), u(8f)), CornerRadius(u(1.8f)))
            drawRoundRect(c.brush2!!, Offset(u(18.5f), u(46f)), Size(u(27f), u(8.5f)), CornerRadius(u(3.8f)))
            rotate(starSpin, pivot = Offset(u(32f), u(23.5f))) {
                drawPath(c.path3!!, Color.White.copy(alpha = 0.96f))
            }
            if (clickWave > 0.05f) {
                drawCircle(Color(0xFFFFE082).copy(alpha = clickWave), u(2.4f), Offset(u(12f - clickWave * 3f), u(11f - clickWave * 3f)))
                drawCircle(Color(0xFFFFE082).copy(alpha = clickWave), u(2.4f), Offset(u(52f + clickWave * 3f), u(11f - clickWave * 3f)))
            }
        }

        Client3DIconType.PRESALE, Client3DIconType.MSG_CS -> {
            val phase = if (animP > 0f) animP * 2f else if (amb >= 0f) amb else -1f
            val b1 = if (phase >= 0f) 0.55f + 0.65f * (0.5f + 0.5f * sin(phase * 2.0 * PI).toFloat()) else 1f
            val b2 = if (phase >= 0f) 0.50f + 0.70f * (0.5f + 0.5f * sin((phase + 0.33f) * 2.0 * PI).toFloat()) else 1f
            val b3 = if (phase >= 0f) 0.55f + 0.65f * (0.5f + 0.5f * sin((phase + 0.66f) * 2.0 * PI).toFloat()) else 1f
            drawArc(c.brush1, 180f, 180f, false, Offset(u(11.5f), u(12.5f)), Size(u(41f), u(36f)), style = Stroke(u(5.2f), cap = StrokeCap.Round))
            drawRoundRect(c.brush2!!, Offset(u(8f), u(29f)), Size(u(11.2f), u(18f)), CornerRadius(u(5.6f)))
            drawRoundRect(c.brush2, Offset(u(44.8f), u(29f)), Size(u(11.2f), u(18f)), CornerRadius(u(5.6f)))
            drawPath(c.path1!!, Color(0xFF2563EB), style = Stroke(u(3f), cap = StrokeCap.Round))
            drawRoundRect(Color(0xFF182032), Offset(u(29.5f), u(49.8f)), Size(u(8.8f), u(5.4f)), CornerRadius(u(2.7f)))
            val h1 = u(8f) * b1; val h2 = u(14f) * b2; val h3 = u(8.5f) * b3
            val midY = u(37.5f)
            drawRoundRect(Color(0xFF60A5FA), Offset(u(25f), midY - h1 / 2f), Size(u(3.2f), h1), CornerRadius(u(1.6f)))
            drawRoundRect(Color(0xFF2563EB), Offset(u(30.4f), midY - h2 / 2f), Size(u(3.2f), h2), CornerRadius(u(1.6f)))
            drawRoundRect(Color(0xFF60A5FA), Offset(u(35.8f), midY - h3 / 2f), Size(u(3.2f), h3), CornerRadius(u(1.6f)))
        }

        Client3DIconType.AFTERSALE -> {
            drawPath(c.path1!!, c.brush1)
            val effP = if (animP > 0f) animP else if (amb >= 0f && amb < 0.58f) amb / 0.58f else 0f
            val d1 = dotBounceOffset(effP, 0f) * u(3.2f)
            val d2 = dotBounceOffset(effP, 0.22f) * u(3.2f)
            val d3 = dotBounceOffset(effP, 0.44f) * u(3.2f)
            drawCircle(Color.White, u(2.8f), Offset(u(24f), u(28f) - d1))
            drawCircle(Color.White.copy(alpha = 0.9f), u(2.8f), Offset(u(32f), u(28f) - d2))
            drawCircle(Color.White.copy(alpha = 0.78f), u(2.8f), Offset(u(40f), u(28f) - d3))
            drawPath(c.path2!!, c.brush2!!)
            drawPath(c.path2, Color.White, style = Stroke(u(1.7f)))
            drawPath(c.path3!!, Color.White, style = Stroke(u(2.2f), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        // --- Bottom Bar 5 Bespoke 3D Tab Icons ---
        Client3DIconType.TAB_HOME, Client3DIconType.TAB_HOME_OFF -> {
            drawPath(c.path1!!, c.brush1)
            drawRoundRect(Color.White.copy(alpha = 0.92f), Offset(u(14f, 36f), u(20.5f, 36f)), Size(u(8f, 36f), u(10.5f, 36f)), CornerRadius(u(2.5f, 36f)))
        }

        Client3DIconType.TAB_CAT, Client3DIconType.TAB_CAT_OFF -> {
            val r = CornerRadius(u(3.6f, 36f))
            val sz = Size(u(11.3f, 36f), u(11.3f, 36f))
            drawRoundRect(c.brush1, Offset(u(5.2f, 36f), u(5.2f, 36f)), sz, r)
            drawRoundRect(c.brush2!!, Offset(u(19.5f, 36f), u(5.2f, 36f)), sz, r)
            drawRoundRect(c.brush2, Offset(u(5.2f, 36f), u(19.5f, 36f)), sz, r)
            drawRoundRect(c.brush1, Offset(u(19.5f, 36f), u(19.5f, 36f)), sz, r)
        }

        Client3DIconType.TAB_TALENT, Client3DIconType.TAB_TALENT_OFF -> {
            drawCircle(c.brush1, u(6f, 36f), Offset(u(18f, 36f), u(12f, 36f)))
            drawPath(c.path1!!, c.brush2!!)
        }

        Client3DIconType.TAB_MSG, Client3DIconType.TAB_MSG_OFF -> {
            drawPath(c.path1!!, c.brush1)
            val d1 = dotBounceOffset(animP, 0f) * u(2.4f, 36f)
            val d2 = dotBounceOffset(animP, 0.22f) * u(2.4f, 36f)
            val d3 = dotBounceOffset(animP, 0.44f) * u(2.4f, 36f)
            val r = u(1.7f, 36f)
            drawCircle(Color.White, r, Offset(u(13.5f, 36f), u(16.8f, 36f) - d1))
            drawCircle(Color.White, r, Offset(u(18f, 36f), u(16.8f, 36f) - d2))
            drawCircle(Color.White, r, Offset(u(22.5f, 36f), u(16.8f, 36f) - d3))
        }

        Client3DIconType.TAB_ME, Client3DIconType.TAB_ME_OFF -> {
            val active = type == Client3DIconType.TAB_ME
            val fg = if (active) Color(0xFFF3D79B) else Color.White
            drawCircle(c.brush1, u(12.5f, 36f), Offset(u(18f, 36f), u(18f, 36f)))
            drawCircle(fg, u(3.7f, 36f), Offset(u(18f, 36f), u(14f, 36f)))
            drawPath(c.path1!!, fg, style = Stroke(u(2.6f, 36f), cap = StrokeCap.Round))
        }

        // --- T5 My Orders 5 Dedicated 3D Icons ---
        Client3DIconType.ORD_PAY -> {
            drawRoundRect(c.brush1, Offset(u(6f, 44f), u(10f, 44f)), Size(u(32f, 44f), u(24f, 44f)), CornerRadius(u(7f, 44f)))
            drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(u(7.5f, 44f), u(11.5f, 44f)), Size(u(29f, 44f), u(21f, 44f)), CornerRadius(u(5.5f, 44f)), style = Stroke(u(1.2f, 44f)))
            drawRoundRect(Color(0xFFFDE68A), Offset(u(25f, 44f), u(18.5f, 44f)), Size(u(13f, 44f), u(7f, 44f)), CornerRadius(u(3.5f, 44f)))
            drawCircle(Color(0xFF181B22), u(1.6f, 44f), Offset(u(29f, 44f), u(22f, 44f)))
        }

        Client3DIconType.ORD_RUN -> {
            drawCircle(c.brush1, u(15f, 44f), Offset(u(22f, 44f), u(22f, 44f)))
            drawCircle(Color.White.copy(alpha = 0.48f), u(13.5f, 44f), Offset(u(22f, 44f), u(22f, 44f)), style = Stroke(u(1.2f, 44f)))
            rotate(degrees = if (animP > 0f) animP * 75f else if (amb >= 0f) amb * 360f else 0f, pivot = Offset(u(22f, 44f), u(22f, 44f))) {
                drawLine(Color.White, Offset(u(22f, 44f), u(14f, 44f)), Offset(u(22f, 44f), u(22f, 44f)), strokeWidth = u(2.8f, 44f), cap = StrokeCap.Round)
                drawLine(Color.White, Offset(u(22f, 44f), u(22f, 44f)), Offset(u(27.5f, 44f), u(25f, 44f)), strokeWidth = u(2.8f, 44f), cap = StrokeCap.Round)
            }
        }

        Client3DIconType.ORD_CHECK -> {
            drawCircle(c.brush1, u(15f, 44f), Offset(u(22f, 44f), u(22f, 44f)))
            drawCircle(Color.White.copy(alpha = 0.48f), u(13.5f, 44f), Offset(u(22f, 44f), u(22f, 44f)), style = Stroke(u(1.2f, 44f)))
            clipRect(right = if (animP > 0f) u(14f + 17f * animP.coerceIn(0f, 1f), 44f) else size.width) {
                drawPath(c.path1!!, Color.White, style = Stroke(u(3f, 44f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        Client3DIconType.ORD_RATE -> {
            val w = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            drawPath(c.path1!!, c.brush1)
            if (w > 0.05f) {
                val dist = u(17.5f + w * 3f, 44f)
                val cx = u(22f, 44f); val cy = u(22.5f, 44f)
                for (i in 0..3) {
                    val ang = (45.0 + i * 90.0) * PI / 180.0
                    drawCircle(Color(0xFFF59E0B).copy(alpha = w), u(1.8f, 44f), Offset(cx + cos(ang).toFloat() * dist, cy + sin(ang).toFloat() * dist))
                }
            }
        }

        Client3DIconType.ORD_REFUND -> {
            val sweep = if (animP > 0f) (45f + 230f * animP.coerceIn(0f, 1f)) else 275f
            drawCircle(c.brush1, u(15f, 44f), Offset(u(22f, 44f), u(22f, 44f)))
            drawArc(Color.White, 215f, sweep, false, Offset(u(13.5f, 44f), u(13.5f, 44f)), Size(u(17f, 44f), u(17f, 44f)), style = Stroke(u(2.5f, 44f), cap = StrokeCap.Round))
            drawPath(c.path1!!, Color.White, style = Stroke(u(2.5f, 44f), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        // --- General Client 3D Icons ---
        Client3DIconType.SEARCH -> {
            val w = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            drawCircle(c.brush1, u(9.5f, 36f), Offset(u(16f, 36f), u(16f, 36f)))
            drawCircle(Color(0xFFEFF6FF), u(5.8f, 36f), Offset(u(16f, 36f), u(16f, 36f)))
            if (w > 0.05f) {
                drawLine(Color.White.copy(alpha = 0.85f * w), Offset(u(12f + w * 4f, 36f), u(12.5f, 36f)), Offset(u(14.5f + w * 4f, 36f), u(19.5f, 36f)), strokeWidth = u(2f, 36f), cap = StrokeCap.Round)
            }
            drawLine(Color(0xFF1E293B), Offset(u(23.5f, 36f), u(23.5f, 36f)), Offset(u(29.5f, 36f), u(29.5f, 36f)), strokeWidth = u(3.6f, 36f), cap = StrokeCap.Round)
        }

        Client3DIconType.BELL, Client3DIconType.MSG_NOTICE -> {
            val w = if (animP > 0f) sin(animP * PI * 2.0).toFloat() else 0f
            val waveAlpha = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            drawPath(c.path1!!, c.brush1)
            drawCircle(Color(0xFFD97706), u(3.2f, 36f), Offset(u(18f - w * 2.8f, 36f), u(28f, 36f)))
            if (waveAlpha > 0.05f) {
                drawArc(Color(0xFFF59E0B).copy(alpha = waveAlpha * 0.85f), 145f, 70f, false, Offset(u(2f, 36f), u(6f, 36f)), Size(u(10f, 36f), u(14f, 36f)), style = Stroke(u(1.8f, 36f), cap = StrokeCap.Round))
                drawArc(Color(0xFFF59E0B).copy(alpha = waveAlpha * 0.85f), -35f, 70f, false, Offset(u(24f, 36f), u(6f, 36f)), Size(u(10f, 36f), u(14f, 36f)), style = Stroke(u(1.8f, 36f), cap = StrokeCap.Round))
            }
        }

        Client3DIconType.CART -> {
            val hop = if (animP > 0f) sin(animP * PI).toFloat() * u(2.6f, 36f) else 0f
            translate(top = -hop) {
                drawPath(c.path1!!, c.brush1)
                drawPath(c.path2!!, Color(0xFF0F766E), style = Stroke(u(2.2f, 36f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            val spin = animP * 360f
            rotate(spin, Offset(u(15f, 36f), u(29.5f, 36f))) {
                drawCircle(Color(0xFF14161A), u(2.3f, 36f), Offset(u(15f, 36f), u(29.5f, 36f)))
                drawCircle(Color.White, u(0.7f, 36f), Offset(u(15.8f, 36f), u(29.5f, 36f)))
            }
            rotate(spin, Offset(u(25.5f, 36f), u(29.5f, 36f))) {
                drawCircle(Color(0xFF14161A), u(2.3f, 36f), Offset(u(25.5f, 36f), u(29.5f, 36f)))
                drawCircle(Color.White, u(0.7f, 36f), Offset(u(26.3f, 36f), u(29.5f, 36f)))
            }
        }

        Client3DIconType.SETTINGS -> {
            val w = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            drawPath(c.path1!!, c.brush1)
            drawCircle(Color.White, s * (0.145f + 0.03f * w), Offset(s * 0.5f, s * 0.5f))
        }

        Client3DIconType.FIRE -> drawPath(c.path1!!, c.brush1)

        Client3DIconType.CROWN -> {
            drawPath(c.path1!!, c.brush1)
            drawRoundRect(Color(0xFFEAB308), Offset(u(6f, 36f), u(27f, 36f)), Size(u(24f, 36f), u(3.2f, 36f)), CornerRadius(u(1.6f, 36f)))
        }

        Client3DIconType.SHIELD, Client3DIconType.MSG_GUARD -> {
            drawPath(c.path1!!, c.brush1)
            clipRect(right = if (animP > 0f) u(16f + 13f * animP.coerceIn(0f, 1f), 44f) else size.width) {
                drawPath(c.path2!!, Color.White, style = Stroke(u(2.8f, 44f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        Client3DIconType.GAME_CARD -> {
            val w = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            drawPath(c.path1!!, c.brush1)
            // D-pad on left
            drawLine(Color.White, Offset(u(13.5f, 44f), u(20.5f, 44f)), Offset(u(19.5f, 44f), u(20.5f, 44f)), strokeWidth = u(2.3f, 44f), cap = StrokeCap.Round)
            drawLine(Color.White, Offset(u(16.5f, 44f), u(17.5f, 44f)), Offset(u(16.5f, 44f), u(23.5f, 44f)), strokeWidth = u(2.3f, 44f), cap = StrokeCap.Round)
            // A/B action buttons blink on click
            drawCircle(if (w > 0.3f) Color(0xFFFDE047) else Color.White, u(1.9f, 44f), Offset(u(26.5f, 44f), u(22f, 44f)))
            drawCircle(if (w > 0.6f) Color(0xFF6EE7B7) else Color.White.copy(alpha = 0.88f), u(1.9f, 44f), Offset(u(30.2f, 44f), u(18.5f, 44f)))
        }

        Client3DIconType.FEEDBACK -> {
            val w = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            drawRoundRect(c.brush1, Offset(u(8f, 44f), u(9f, 44f)), Size(u(26f, 44f), u(26f, 44f)), CornerRadius(u(6.5f, 44f)))
            drawLine(Color.White.copy(alpha = 0.8f), Offset(u(13f, 44f), u(18f, 44f)), Offset(u(23f + w * 4f, 44f), u(18f, 44f)), strokeWidth = u(2.2f, 44f), cap = StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.65f), Offset(u(13f, 44f), u(24.5f, 44f)), Offset(u(21f + w * 5f, 44f), u(24.5f, 44f)), strokeWidth = u(2.2f, 44f), cap = StrokeCap.Round)
            translate(left = w * u(2.2f, 44f), top = -w * u(2.2f, 44f)) {
                drawPath(c.path1!!, c.brush2!!)
            }
        }

        Client3DIconType.THEME_MODE -> {
            val w = if (animP > 0f) sin(animP * PI).toFloat() else 0f
            drawPath(c.path1!!, c.brush1)
            val starX = u(26.5f, 36f); val starY = u(10.5f, 36f)
            rotate(w * 90f, Offset(starX, starY)) {
                drawCircle(c.brush2!!, u(2.8f + w * 0.9f, 36f), Offset(starX, starY))
            }
        }

        Client3DIconType.COUPON -> {
            drawRoundRect(c.brush1, Offset(u(7f, 44f), u(10f, 44f)), Size(u(30f, 44f), u(23f, 44f)), CornerRadius(u(5f, 44f)))
            drawCircle(Color.White, u(3.4f, 44f), Offset(u(7f, 44f), u(21.5f, 44f)))
            drawCircle(Color.White, u(3.4f, 44f), Offset(u(37f, 44f), u(21.5f, 44f)))
            drawLine(
                Color.White.copy(alpha = 0.85f),
                Offset(u(18f, 44f), u(14.5f, 44f)),
                Offset(u(18f, 44f), u(28.5f, 44f)),
                strokeWidth = u(1.8f, 44f),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(u(2.4f, 44f), u(2.4f, 44f)))
            )
            drawPath(c.path1!!, Color.White, style = Stroke(u(1.8f, 44f), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        Client3DIconType.FAV, Client3DIconType.FAV_OFF -> drawPath(c.path1!!, c.brush1)

        Client3DIconType.CLUB -> {
            drawRoundRect(c.brush1, Offset(u(8f, 44f), u(8f, 44f)), Size(u(28f, 44f), u(28f, 44f)), CornerRadius(u(8f, 44f)))
            val st = Stroke(u(2f, 44f))
            val cr = CornerRadius(u(1.6f, 44f))
            val bsz = Size(u(6.5f, 44f), u(6.5f, 44f))
            drawRoundRect(Color.White, Offset(u(13f, 44f), u(13f, 44f)), bsz, cr, style = st)
            drawRoundRect(Color.White, Offset(u(24.5f, 44f), u(13f, 44f)), bsz, cr, style = st)
            drawRoundRect(Color.White, Offset(u(13f, 44f), u(24.5f, 44f)), bsz, cr, style = st)
            drawRoundRect(Color(0xFFFDE047), Offset(u(24.5f, 44f), u(24.5f, 44f)), bsz, cr)
        }

        Client3DIconType.DND -> {
            drawPath(c.path1!!, c.brush1)
            drawCircle(Color(0xFFFDE047), u(2.5f, 44f), Offset(u(30.5f, 44f), u(13f, 44f)))
        }

        Client3DIconType.JOIN -> {
            drawRoundRect(c.brush1, Offset(u(6f, 44f), u(10f, 44f)), Size(u(32f, 44f), u(24f, 44f)), CornerRadius(u(6.5f, 44f)))
            drawCircle(Color.White, u(3.2f, 44f), Offset(u(15.5f, 44f), u(20f, 44f)))
            drawPath(c.path1!!, Color.White, style = Stroke(u(2f, 44f), cap = StrokeCap.Round))
            drawRoundRect(Color.White, Offset(u(23f, 44f), u(17.5f, 44f)), Size(u(10f, 44f), u(2.6f, 44f)), CornerRadius(u(1.3f, 44f)))
            drawRoundRect(Color.White.copy(alpha = 0.8f), Offset(u(23f, 44f), u(23f, 44f)), Size(u(7f, 44f), u(2.6f, 44f)), CornerRadius(u(1.3f, 44f)))
        }

        // --- 6 Distinct Game 3D Badges ---
        Client3DIconType.GAME_HOK -> {
            drawGameSquircle(s, c.brush1)
            drawPath(c.path1!!, Color.White, style = Stroke(u(2.1f, 32f), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        Client3DIconType.GAME_PEACE -> {
            drawGameSquircle(s, c.brush1)
            drawCircle(Color.White, u(5.8f, 32f), Offset(u(16f, 32f), u(16f, 32f)), style = Stroke(u(2f, 32f)))
            drawPath(c.path1!!, Color.White, style = Stroke(u(2f, 32f), cap = StrokeCap.Round))
        }

        Client3DIconType.GAME_DELTA -> {
            drawGameSquircle(s, c.brush1)
            drawPath(c.path1!!, Color.White, style = Stroke(u(2.1f, 32f), join = StrokeJoin.Round))
        }

        Client3DIconType.GAME_LOL -> {
            drawGameSquircle(s, c.brush1)
            drawPath(c.path1!!, Color.White, style = Stroke(u(2f, 32f), join = StrokeJoin.Round))
        }

        Client3DIconType.GAME_VAL -> {
            drawGameSquircle(s, c.brush1)
            drawPath(c.path1!!, Color.White)
        }

        Client3DIconType.GAME_JCC -> {
            drawGameSquircle(s, c.brush1)
            drawPath(c.path1!!, Color.White)
            drawRoundRect(Color.White, Offset(u(10f, 32f), u(21f, 32f)), Size(u(12f, 32f), u(2.4f, 32f)), CornerRadius(u(1.2f, 32f)))
        }
    }
}

private fun DrawScope.drawGameSquircle(s: Float, brush: Brush) {
    drawRoundRect(brush, Offset(s * 0.09f, s * 0.09f), Size(s * 0.82f, s * 0.82f), CornerRadius(s * 0.25f))
}

private fun buildStarPath(cx: Float, cy: Float, outerR: Float, innerR: Float): Path {
    return Path().apply {
        for (i in 0 until 10) {
            val ang = -PI / 2.0 + i * (PI / 5.0)
            val r = if (i % 2 == 0) outerR else innerR
            val x = cx + (r * cos(ang)).toFloat()
            val y = cy + (r * sin(ang)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

private fun dotBounceOffset(p: Float, delay: Float): Float {
    if (p <= delay) return 0f
    val local = ((p - delay) / 0.45f).coerceIn(0f, 1f)
    return sin(local * PI).toFloat()
}

/* ============================================================================
   KOOK 风格底部导航栏弹性动效图标（1:1 复刻视频参考：压缩蓄力 → 粗黑描边跳起 → 彩釉填色绽放 → 细节星闪回弹）
   ============================================================================ */

enum class NavTabIconKind { HOME, CATEGORY, TALENT, MESSAGE, MINE }

@Composable
fun KookStyleNavIcon(
    kind: NavTabIconKind,
    active: Boolean,
    trigger: Int,
    size: Dp = 26.dp,
    darkMode: Boolean = false
) {
    val offsetYAnim = remember { Animatable(0f) }
    val fillAnim = remember { Animatable(if (active) 1f else 0f) }
    val sparkAnim = remember { Animatable(0f) }

    LaunchedEffect(active, trigger) {
        if (active) {
            // 纯内部 SVG 矢量路径动画（自下而上渐变填充 + 内部元素绘制/波浪/星芒，零整体放大变形）
            fillAnim.snapTo(0f)
            sparkAnim.snapTo(0f)
            coroutineScope {
                launch { fillAnim.animateTo(1f, tween(210, easing = CubicBezierEasing(0.18f, 0.9f, 0.25f, 1f))) }
                launch { offsetYAnim.animateTo(-1.4f, tween(110, easing = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f))) }
            }
            coroutineScope {
                launch { sparkAnim.animateTo(1f, tween(260, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) }
                launch { offsetYAnim.animateTo(0f, tween(160, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) }
            }
        } else {
            coroutineScope {
                launch { fillAnim.animateTo(0f, tween(140)) }
                launch { sparkAnim.snapTo(0f) }
                launch { offsetYAnim.animateTo(0f, tween(120)) }
            }
        }
    }

    val activeStroke = if (darkMode) Color(0xFFF4F6FA) else Color(0xFF151822)
    val inactiveStroke = if (darkMode) Color(0xFF6B7385) else Color(0xFF9EA6B6)
    val fillTint = when (kind) {
        NavTabIconKind.HOME -> Color(0xFF93E255)      // KOOK signature vibrant mint-lime fill
        NavTabIconKind.CATEGORY -> Color(0xFF7DD3FC)  // Crisp sky-ice fill
        NavTabIconKind.TALENT -> Color(0xFF9BE85C)    // Fresh lime-gold star fill
        NavTabIconKind.MESSAGE -> Color(0xFF86E870)   // Fresh vibrant bubble fill
        NavTabIconKind.MINE -> Color(0xFFF7D57E)      // Warm champagne-gold fill
    }

    Spacer(
        modifier = Modifier
            .requiredSize(size)
            .graphicsLayer {
                translationY = offsetYAnim.value * density
            }
            .drawWithCache {
                val s = minOf(this.size.width, this.size.height)
                fun u(v: Float) = s * (v / 32f)
                val sw = u(2.35f)
                val strokeStyle = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val thinStroke = Stroke(width = u(1.9f), cap = StrokeCap.Round, join = StrokeJoin.Round)

                val homePath = Path().apply {
                    moveTo(u(5.5f), u(14.5f))
                    lineTo(u(16f), u(5.5f))
                    lineTo(u(26.5f), u(14.5f))
                    lineTo(u(26.5f), u(24.5f))
                    quadraticTo(u(26.5f), u(27.5f), u(23.5f), u(27.5f))
                    lineTo(u(8.5f), u(27.5f))
                    quadraticTo(u(5.5f), u(27.5f), u(5.5f), u(24.5f))
                    close()
                }
                val star4Path = Path().apply {
                    moveTo(u(16f), u(4.2f))
                    quadraticTo(u(16.8f), u(14.2f), u(27.8f), u(16f))
                    quadraticTo(u(16.8f), u(17.8f), u(16f), u(27.8f))
                    quadraticTo(u(15.2f), u(17.8f), u(4.2f), u(16f))
                    quadraticTo(u(15.2f), u(14.2f), u(16f), u(4.2f))
                    close()
                }
                val msgPath = Path().apply {
                    moveTo(u(5.2f), u(14.8f))
                    cubicTo(u(5.2f), u(9.2f), u(10f), u(5.2f), u(16f), u(5.2f))
                    cubicTo(u(22f), u(5.2f), u(26.8f), u(9.2f), u(26.8f), u(14.8f))
                    cubicTo(u(26.8f), u(20.4f), u(22f), u(24.4f), u(16f), u(24.4f))
                    cubicTo(u(14.2f), u(24.4f), u(12.5f), u(24f), u(11f), u(23.3f))
                    lineTo(u(6.4f), u(26.6f))
                    lineTo(u(7.6f), u(21.6f))
                    cubicTo(u(6f), u(19.7f), u(5.2f), u(17.4f), u(5.2f), u(14.8f))
                    close()
                }
                val mineArc = Path().apply {
                    moveTo(u(10.5f), u(23.5f))
                    cubicTo(u(11.6f), u(20.2f), u(13.6f), u(19f), u(16f), u(19f))
                    cubicTo(u(18.4f), u(19f), u(20.4f), u(20.2f), u(21.5f), u(23.5f))
                }
                val miniSpark = Path().apply {
                    val cx = u(26.2f); val cy = u(7.2f); val r = u(3.3f)
                    moveTo(cx, cy - r)
                    quadraticTo(cx + r * 0.2f, cy - r * 0.2f, cx + r, cy)
                    quadraticTo(cx + r * 0.2f, cy + r * 0.2f, cx, cy + r)
                    quadraticTo(cx - r * 0.2f, cy + r * 0.2f, cx - r, cy)
                    quadraticTo(cx - r * 0.2f, cy - r * 0.2f, cx, cy - r)
                    close()
                }

                onDrawBehind {
                    val f = fillAnim.value.coerceIn(0f, 1f)
                    val stColor = if (active) activeStroke else inactiveStroke
                    val fillCol = fillTint.copy(alpha = f)

                    when (kind) {
                        NavTabIconKind.HOME -> {
                            val sp = sparkAnim.value.coerceIn(0f, 1f)
                            val lift = if (active) -sin(sp * PI).toFloat() * u(1.8f) else 0f
                            translate(top = lift) {
                                if (f > 0.01f) {
                                    clipRect(top = u(27.5f) - u(22f) * f) {
                                        drawPath(homePath, color = fillCol)
                                    }
                                }
                                drawPath(homePath, color = stColor, style = strokeStyle)
                                val doorHalf = u(2.8f) * (if (active) (0.35f + 0.65f * f) else 1f)
                                drawLine(
                                    color = stColor,
                                    start = Offset(u(16f) - doorHalf, u(20.5f)),
                                    end = Offset(u(16f) + doorHalf, u(20.5f)),
                                    strokeWidth = u(2.3f),
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        NavTabIconKind.CATEGORY -> {
                            val sp = sparkAnim.value.coerceIn(0f, 1f)
                            val spinDeg = if (active) (1f - sp) * -90f else 0f
                            val spread = if (active) sin(sp * PI).toFloat() * u(1.2f) else 0f
                            val r = CornerRadius(u(3.2f))
                            val sz = Size(u(9.6f), u(9.6f))
                            val offsets = listOf(
                                Offset(u(5.2f) - spread, u(5.2f) - spread),
                                Offset(u(17.2f) + spread, u(5.2f) - spread),
                                Offset(u(5.2f) - spread, u(17.2f) + spread),
                                Offset(u(17.2f) + spread, u(17.2f) + spread)
                            )
                            rotate(spinDeg, pivot = Offset(u(16f), u(16f))) {
                                offsets.forEachIndexed { i, off ->
                                    if (f > 0.01f && (i == 0 || i == 3)) {
                                        drawRoundRect(fillCol, off, sz, r)
                                    } else if (f > 0.01f) {
                                        drawRoundRect(fillTint.copy(alpha = f * 0.45f), off, sz, r)
                                    }
                                    drawRoundRect(stColor, off, sz, r, style = thinStroke)
                                }
                            }
                        }

                        NavTabIconKind.TALENT -> {
                            val sp = sparkAnim.value.coerceIn(0f, 1f)
                            val rotDeg = if (active) (1f - sp) * 45f else 0f
                            rotate(rotDeg, pivot = Offset(u(16f), u(16f))) {
                                if (f > 0.01f) {
                                    scale(scale = 0.4f + 0.6f * f, pivot = Offset(u(16f), u(16f))) {
                                        drawPath(star4Path, color = fillCol)
                                    }
                                }
                                drawPath(star4Path, color = stColor, style = strokeStyle)
                            }
                            if (active && sp > 0.05f) {
                                val pop = 0.6f + 0.4f * sp
                                scale(pop, Offset(u(26.2f), u(7.2f))) {
                                    drawPath(miniSpark, color = stColor.copy(alpha = sp))
                                }
                                translate(left = -u(20.4f), top = u(18.2f)) {
                                    scale(pop * 0.72f, Offset(u(26.2f), u(7.2f))) {
                                        drawPath(miniSpark, color = stColor.copy(alpha = sp * 0.85f))
                                    }
                                }
                            }
                        }

                        NavTabIconKind.MESSAGE -> {
                            val sp = sparkAnim.value.coerceIn(0f, 1f)
                            val wag = if (active) sin(sp * PI * 2.0).toFloat() * 7f * (1f - sp * 0.4f) else 0f
                            rotate(wag, pivot = Offset(u(8f), u(24f))) {
                                if (f > 0.01f) drawPath(msgPath, color = fillCol)
                                drawPath(msgPath, color = stColor, style = strokeStyle)
                                val d1 = if (active) dotBounceOffset(sp, 0f) * u(2.4f) else 0f
                                val d2 = if (active) dotBounceOffset(sp, 0.22f) * u(2.4f) else 0f
                                val d3 = if (active) dotBounceOffset(sp, 0.44f) * u(2.4f) else 0f
                                drawCircle(stColor, u(1.45f), Offset(u(11.6f), u(14.8f) - d1))
                                drawCircle(stColor, u(1.45f), Offset(u(16f), u(14.8f) - d2))
                                drawCircle(stColor, u(1.45f), Offset(u(20.4f), u(14.8f) - d3))
                            }
                        }

                        NavTabIconKind.MINE -> {
                            val sp = sparkAnim.value.coerceIn(0f, 1f)
                            val nod = if (active) -sin(sp * PI).toFloat() * u(1.8f) else 0f
                            if (f > 0.01f) {
                                clipRect(top = u(27f) - u(22f) * f) {
                                    drawCircle(fillCol, u(11f), Offset(u(16f), u(16f)))
                                }
                            }
                            drawCircle(stColor, u(11f), Offset(u(16f), u(16f)), style = strokeStyle)
                            drawCircle(stColor, u(3.2f), Offset(u(16f), u(12.6f) + nod), style = thinStroke)
                            clipRect(right = if (active) u(10.5f) + u(12f) * sp.coerceAtLeast(f) else u(32f)) {
                                drawPath(mineArc, color = stColor, style = thinStroke)
                            }
                        }
                    }
                }
            }
    )
}
