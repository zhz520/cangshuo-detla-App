package cn.zhanxingge.club.core.designsystem.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import cn.zhanxingge.club.core.model.AccountRole
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.ServiceSortMode
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.ConfirmDialogState
import cn.zhanxingge.club.core.model.ToastState
import cn.zhanxingge.club.core.model.ToastTone

/* ============================================================================
   1. Native Flagship Top App Bar (Generous Status Bar Breathing Room!)
   ============================================================================ */

@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    grayBg: Boolean = false,
    bordered: Boolean = true,
    largeTitle: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val bg = if (grayBg) AppColors.BgCanvas else AppColors.BgSurface
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .statusBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp)
                .padding(start = if (onBack == null) 16.dp else 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回",
                    tint = AppColors.InkPrimary,
                    modifier = Modifier.size(48.dp).clickable(role = Role.Button, onClick = onBack).padding(10.dp)
                )
            }
            Text(
                title, fontSize = if (largeTitle) 22.sp else 18.sp,
                fontWeight = if (largeTitle) FontWeight.Bold else FontWeight.SemiBold,
                color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp).semantics { heading() }
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = trailing
            )
        }
        if (bordered) {
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.BorderHairline)
        }
    }
}

/* ============================================================================
   2. Native Buttons (Clean Ripple, Zero Scale Distortion)
   ============================================================================ */

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pill: Boolean = false,
    compact: Boolean = false,
    bgColor: Color = AppColors.Obsidian,
    contentColor: Color = when (bgColor) {
        AppColors.Gold, AppColors.GoldSoft -> AppColors.ObsidianOnDark
        AppColors.Obsidian -> AppColors.Gold
        else -> Color.White
    }
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = if (pill || compact) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .heightIn(min = if (compact) 36.dp else 48.dp)
            .clip(shape)
            .background(bgColor)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.18f)),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(horizontal = if (compact) 12.dp else 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = contentColor,
                fontSize = if (compact) 13.sp else 15.sp,
                fontWeight = FontWeight.SemiBold,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    textColor: Color = AppColors.InkPrimary,
    borderColor: Color = Color(0xFFDCDFE6)
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = if (compact) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .heightIn(min = if (compact) 36.dp else 48.dp)
            .clip(shape)
            .background(AppColors.BgSurface)
            .border(0.8.dp, if (AppColors.darkMode) AppColors.BorderHairline else borderColor, shape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            .padding(horizontal = if (compact) 12.dp else 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = if (compact) 13.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun HotActionButton(
    text: String = "立即抢 ›",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = CircleShape
    val bgColor = if (AppColors.darkMode) Color(0xFFE5C07B) else Color(0xFF14161A)
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(shape)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.18f)),
                onClick = onClick
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color(0xFFF7E4B8),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun CompactOrderButton(
    text: String = "去下单",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(31.dp)
            .clip(CircleShape)
            .background(AppColors.Obsidian)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.18f)),
                onClick = onClick
            )
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1
        )
    }
}

/* ============================================================================
   3. Crisp White-on-Gray Surface Cards (WeUI / TDesign Mobile Layering)
   ============================================================================ */

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    accentTint: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(),
                    onClick = onClick
                ) else Modifier
            ),
        shape = shape,
        color = AppColors.BgSurface,
        border = BorderStroke(1.dp, accentTint?.copy(alpha = 0.32f) ?: AppColors.BorderHairline),
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun SettingRowItem(
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    trailingColor: Color = AppColors.InkSecondary,
    showChevron: Boolean = true,
    titleColor: Color = AppColors.InkPrimary,
    leading: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(),
                    onClick = onClick
                ) else Modifier
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = titleColor)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, fontSize = 13.sp, lineHeight = 19.sp, color = AppColors.InkSecondary, modifier = Modifier.padding(top = 3.dp))
            }
        }
        if (trailingContent != null) {
            trailingContent()
        } else {
            if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    modifier = Modifier.widthIn(max = 148.dp),
                    fontSize = 14.sp,
                    color = trailingColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showChevron && onClick != null) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = AppColors.InkMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/* ============================================================================
   4. Borderless Native Form Fields (Zero Harsh Black Outlines!)
   ============================================================================ */

@Composable
fun UnderlineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    password:Boolean=false, modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val lineColor = if (focused) AppColors.FocusBlue else Color(0x1814161A)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(10.dp))
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 15.sp, color = AppColors.InkMuted)
                }
                BasicTextField(
                    visualTransformation=if(password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.5.sp, color = AppColors.InkPrimary),
                    cursorBrush = SolidColor(AppColors.FocusBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
        HorizontalDivider(thickness = if (focused) 1.5.dp else 0.8.dp, color = lineColor)
    }
}

@Composable
fun SoftTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val fieldShape = IosShapes.Control
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(fieldShape)
            .background(if (focused) AppColors.BgSurface else AppColors.BgSoftField)
            .then(
                if (focused) Modifier.border(1.dp, AppColors.FocusBlue.copy(alpha = 0.75f), fieldShape)
                else Modifier
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, fontSize = 14.sp, color = AppColors.InkMuted)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.5.sp, color = AppColors.InkPrimary),
                cursorBrush = SolidColor(AppColors.FocusBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun SearchPillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(IosShapes.Pill)
            .background(AppColors.BgSurface)
            .border(1.dp, if (focused) AppColors.FocusBlue else AppColors.BorderHairline, IosShapes.Pill)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = AppColors.InkMuted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, fontSize = 14.sp, color = AppColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { focus.clearFocus(); onSearch() }),
                textStyle = TextStyle(fontSize = 14.sp, color = AppColors.InkPrimary),
                cursorBrush = SolidColor(AppColors.FocusBlue),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            )
        }
        if (trailing == null && value.isNotEmpty()) {
            Icon(Icons.Rounded.Close, "清空搜索", tint = AppColors.InkSecondary,
                modifier = Modifier.size(40.dp).clickable(role = Role.Button) { onValueChange("") }.padding(10.dp))
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun ChoiceStrip(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { label ->
            val active = selected == label
            Box(
                Modifier.heightIn(min = 44.dp)
                    .selectable(selected = active, role = Role.RadioButton) { onSelect(label) }
                    .padding(vertical = 4.dp)
                    .background(if (active) AppColors.TintBlue else AppColors.BgSurface, IosShapes.Pill)
                    .border(1.dp, if (active) AppColors.FocusBlue else AppColors.BorderHairline, IosShapes.Pill)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontSize = 13.sp, maxLines = 1,
                    color = if (active) AppColors.VoiceBlue else AppColors.InkSecondary,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
fun EmptyResult(title: String, detail: String = "", action: String = "", onAction: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = AppColors.InkPrimary, textAlign = TextAlign.Center)
        if (detail.isNotBlank()) Text(detail, color = AppColors.InkSecondary, fontSize = 13.sp,
            lineHeight = 20.sp, textAlign = TextAlign.Center)
        if (onAction != null && action.isNotBlank()) OutlineButton(action, onAction, compact = true)
    }
}

@Composable
fun SoftTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    minHeight: Dp = 104.dp
) {
    var focused by remember { mutableStateOf(false) }
    val areaShape = IosRoundedShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(areaShape)
            .background(if (focused) Color.White else AppColors.BgSoftField)
            .then(
                if (focused) Modifier.border(1.dp, AppColors.FocusBlue.copy(alpha = 0.35f), areaShape)
                else Modifier
            )
            .padding(14.dp)
    ) {
        if (value.isEmpty()) {
            Text(placeholder, fontSize = 14.sp, color = Color(0xFFA1A8B5))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(fontSize = 14.5.sp, color = AppColors.InkPrimary, lineHeight = 22.sp),
            cursorBrush = SolidColor(AppColors.FocusBlue),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
        )
    }
}

/* ============================================================================
   5. Minimalist Precision Pill Switch (With Haptic Feedback)
   ============================================================================ */

@Composable
fun PrecisionSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    checkedTrackColor: Color = AppColors.Gold
) {
    val haptic = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "switchThumb"
    )
    Box(
        modifier = modifier
            .width(46.dp)
            .height(26.dp)
            .clip(IosShapes.Pill)
            .background(if (checked) checkedTrackColor else Color(0xFFDFE3EC))
            .toggleable(value = checked, role = Role.Switch) { next ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(next)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/* ============================================================================
   6. Big-Tech Sliding Underline Tab Bar (Smooth Gliding Indicator!)
   ============================================================================ */

@Composable
fun SlidingUnderlineTabs(
    tabs: List<String>,
    selectedTab: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    goldGradient: Boolean = false,
    showBottomDivider: Boolean = false,
    trailingFadeColor: Color? = null
) {
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    var viewportWidth by remember { mutableIntStateOf(0) }
    val positions = remember(tabs) { mutableStateMapOf<String, Pair<Float, Float>>() }
    val selectedPos = positions[selectedTab]
    val indicatorWidth by animateDpAsState(
        targetValue = with(density) { ((selectedPos?.second ?: 44f) * 0.54f).toDp().coerceAtLeast(20.dp) },
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "inkW"
    )
    val indicatorOffset by animateDpAsState(
        targetValue = with(density) {
            val left = selectedPos?.first ?: 0f
            val w = selectedPos?.second ?: 44f
            val barPx = (w * 0.54f).coerceAtLeast(with(density) { 20.dp.toPx() })
            (left + (w - barPx) / 2f).toDp()
        },
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "inkX"
    )

    // Auto-scroll tapped/selected tab smoothly to horizontal center
    LaunchedEffect(selectedTab, viewportWidth, selectedPos) {
        val pos = selectedPos ?: return@LaunchedEffect
        if (viewportWidth <= 0) return@LaunchedEffect
        val padPx = with(density) { 16.dp.toPx() }
        val tabCenter = padPx + pos.first + pos.second / 2f
        val target = (tabCenter - viewportWidth / 2f).roundToInt().coerceIn(0, scrollState.maxValue)
        scrollState.animateScrollTo(target, tween(320, easing = FastOutSlowInEasing))
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { viewportWidth = it.width }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(start = 16.dp, end = if (trailingFadeColor != null) 28.dp else 16.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.height(44.dp)
                ) {
                    tabs.forEach { tab ->
                        val active = tab == selectedTab
                        Text(
                            text = tab,
                            fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                            color = if (active) AppColors.InkPrimary else AppColors.InkMuted,
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    positions[tab] = coords.positionInParent().x to coords.size.width.toFloat()
                                }
                                .selectable(
                                    selected = active, role = Role.Tab,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { onSelect(tab) }
                                .padding(vertical = 8.dp)
                        )
                    }
                }
                if (selectedPos != null) {
                    val inkModifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = indicatorOffset, y = (-3).dp)
                        .width(indicatorWidth)
                        .height(3.dp)
                        .clip(IosShapes.Pill)
                    if (goldGradient) {
                        Box(inkModifier.background(Brush.horizontalGradient(listOf(AppColors.Obsidian, Color(0xFFC89D4C)))))
                    } else {
                        Box(inkModifier.background(AppColors.Obsidian))
                    }
                }
            }
            if (trailingFadeColor != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(26.dp)
                        .height(44.dp)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, trailingFadeColor)))
                )
            }
        }
        if (showBottomDivider) {
            HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        }
    }
}

/* ============================================================================
   7. Bespoke Acoustic Waveform Voice Player (Mint-Obsidian Equalizer + Live Sweep)
   ============================================================================ */

@Composable
fun NaturalVoiceBar(
    seconds: Int,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    compact: Boolean = false,
    label: String? = null
) {
    val heights = remember(compact, large) {
        when {
            compact -> floatArrayOf(0.32f, 0.65f, 0.92f, 0.54f, 1.0f, 0.48f, 0.78f, 0.60f, 0.36f)
            large -> floatArrayOf(0.28f, 0.55f, 0.84f, 0.62f, 0.96f, 0.45f, 0.72f, 1.0f, 0.68f, 0.42f, 0.88f, 0.58f, 0.76f, 0.48f, 0.92f, 0.64f, 0.38f, 0.52f)
            else -> floatArrayOf(0.32f, 0.58f, 0.88f, 0.64f, 1.0f, 0.46f, 0.74f, 0.92f, 0.54f, 0.78f, 0.42f, 0.62f)
        }
    }
    val inf = if (playing) rememberInfiniteTransition(label = "voiceEq") else null
    val wavePhase = inf?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(920, easing = LinearEasing), RepeatMode.Restart),
        label = "eqPhase"
    )
    val sweepProgress = inf?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween((seconds.coerceAtLeast(4)) * 1000, easing = LinearEasing), RepeatMode.Restart),
        label = "eqSweep"
    )

    val barH = when {
        large -> 48.dp
        compact -> 28.dp
        else -> 36.dp
    }
    val shape = if (large) IosRoundedShape(14.dp) else IosShapes.Pill
    val activeBg = Color(0xFF141923)
    val idleBg = if (AppColors.darkMode) Color(0xFF1E2330) else Color(0xFFF3F6F8)
    val accentMint = Color(0xFF2DD4BF)

    Box(
        modifier = modifier
            .height(barH)
            .clip(shape)
            .background(if (playing) activeBg else idleBg)
            .tactileClickable(shape = shape, showHighlight = false, onClick = onClick)
    ) {
        // Subtle animated playback wash when playing
        if (playing) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = sweepProgress?.value ?: 0f
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0x242DD4BF), Color(0x102DD4BF), Color.Transparent)
                    ),
                    size = Size(size.width * p, size.height)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (large) 10.dp else if (compact) 5.dp else 7.dp,
                    end = if (large) 14.dp else if (compact) 8.dp else 11.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (large) 11.dp else if (compact) 6.dp else 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (large) 30.dp else if (compact) 18.dp else 22.dp)
                    .clip(CircleShape)
                    .background(if (playing) accentMint else Color(0xFF161B26)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "暂停语音" else "播放语音",
                    tint = if (playing) Color(0xFF0B1416) else Color.White,
                    modifier = Modifier.size(if (large) 17.dp else if (compact) 11.dp else 13.dp)
                )
            }

            if (!label.isNullOrBlank() && large) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (playing) Color.White else AppColors.InkPrimary,
                    maxLines = 1
                )
            }

            // Smooth GPU Canvas acoustic spectrum
            Canvas(
                modifier = (if (large) Modifier.weight(1f) else Modifier.width(if (compact) 42.dp else 68.dp))
                    .height(if (large) 22.dp else if (compact) 12.dp else 16.dp)
            ) {
                val count = heights.size
                val barW = (if (large) 2.6.dp else 2.dp).toPx()
                val totalGap = (size.width - barW * count).coerceAtLeast(0f)
                val step = if (count > 1) barW + totalGap / (count - 1) else barW
                val ph = (wavePhase?.value ?: 0f) * 2.0 * PI
                val sw = sweepProgress?.value ?: 0f
                val activeIdleCol = if (AppColors.darkMode) Color(0xFF6B778D) else Color(0xFF94A3B8)

                for (i in 0 until count) {
                    val base = heights[i]
                    val mod = if (playing) {
                        (0.45f + 0.55f * (0.5f + 0.5f * sin(ph + i * 0.72).toFloat())).coerceIn(0.28f, 1.0f)
                    } else 1f
                    val h = (size.height * base * mod).coerceAtLeast(3.dp.toPx())
                    val x = i * step
                    val y = (size.height - h) * 0.5f
                    val played = playing && (i.toFloat() / count.toFloat()) <= sw
                    val col = when {
                        played -> accentMint
                        playing -> Color.White.copy(alpha = 0.42f)
                        else -> activeIdleCol.copy(alpha = if (i % 3 == 0) 0.75f else 0.46f)
                    }
                    drawRoundRect(
                        color = col,
                        topLeft = Offset(x, y),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
                    )
                }
            }

            Text(
                text = if (playing) "播放中 ${seconds}\"" else "${seconds}\"",
                fontSize = if (compact) 10.5.sp else 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (playing) accentMint else AppColors.InkSecondary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/* ============================================================================
   8. Subtle Status Tag
   ============================================================================ */

@Composable
fun SoftTag(
    text: String,
    bg: Color = AppColors.TintBlue,
    fg: Color = AppColors.VoiceBlue,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(bg, IosShapes.Chip)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/* ============================================================================
   9. Multi-Detent Spring Sheet（多档位吸附底部抽屉 — 1:1 移植 multi-detent-spring-sheet）
   ============================================================================ */

@Composable
fun AppBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    MultiDetentSpringSheet(
        title = title,
        onDismiss = onDismiss,
        content = content
    )
}

/* ============================================================================
   10. Frosted-White Top Floating Toast (Zero Black Pill, Zero Cheap Dot)
   ============================================================================ */

@Composable
fun FrostedTopToastHost(
    toast: ToastState?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 12.dp, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { -it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 2 }
        ) {
            if (toast != null) {
                val (icon, tint) = when (toast.tone) {
                    ToastTone.SUCCESS -> Icons.Rounded.CheckCircle to AppColors.Emerald
                    ToastTone.WARN -> Icons.Rounded.Warning to AppColors.Amber
                    ToastTone.DANGER -> Icons.Rounded.Warning to AppColors.Crimson
                    ToastTone.INFO -> Icons.Rounded.Info to AppColors.Obsidian
                }
                Surface(
                    shape = IosRoundedShape(18.dp),
                    color = Color.White.copy(alpha = 0.97f),
                    border = BorderStroke(0.6.dp, Color(0x1414161A)),
                    shadowElevation = 12.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                        Text(
                            text = toast.message,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.InkPrimary,
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}

/* ============================================================================
   11. Blur-Scale Modal Dialog（居中缩放模糊弹窗 — 1:1 移植 blur-scale-modal-dialog）
   ============================================================================ */

@Composable
fun UnifiedConfirmDialog(
    state: ConfirmDialogState?,
    onDismiss: () -> Unit
) {
    BlurScaleModalOverlay(state = state, onDismiss = onDismiss)
}

/* ============================================================================
   12. 全局统一「一键切换身份」胶囊与底部抽屉（玩家 / 认证达人 / 商家 / 推广员）
   ============================================================================ */

@Composable
fun RoleSwitchCapsule(
    currentRole: AccountRole,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (shortLabel, dotColor) = when (currentRole) {
        AccountRole.PLAYER -> "玩家端" to Color(0xFF10B981)
        AccountRole.TALENT -> "达人端" to Color(0xFF3B82F6)
        AccountRole.MERCHANT -> "商家端" to Color(0xFFF59E0B)
        AccountRole.PROMOTER -> "推广端" to Color(0xFF8B5CF6)
    }
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(IosShapes.Pill)
            .border(1.dp, AppColors.BorderHairline, IosShapes.Pill)
            .tactileClickable(shape = IosShapes.Pill, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
        Text(
            text = shortLabel,
            style = TextStyle(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1
        )
        Icon(
            imageVector = Icons.Rounded.SwapHoriz,
            contentDescription = "切换身份",
            tint = AppColors.InkSecondary,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
fun RoleSwitcherSheet(
    currentRole: AccountRole,
    allowed: (AccountRole) -> Boolean,
    onDismiss: () -> Unit,
    onSelectRole: (AccountRole, String) -> Unit
) {
    data class RoleEntry(
        val role: AccountRole,
        val title: String,
        val subtitle: String,
        val dot: Color,
        val targetRoute: String
    )
    val roles = remember {
        listOf(
            RoleEntry(AccountRole.PLAYER, "玩家端 · 首页与商城", "逛体验单/保底单/趣味单、指定打手发车与查订单", Color(0xFF10B981), AppRoutes.T1),
            RoleEntry(AccountRole.TALENT, "达人工作台 · 接单大厅", "抢单听单、上传战绩验收、实时提现收益", Color(0xFF3B82F6), AppRoutes.W1),
            RoleEntry(AccountRole.MERCHANT, "商家工作台 · 门店管理", "原路退款审核、客服接待锁客、商品上下架", Color(0xFFF59E0B), AppRoutes.M1),
            RoleEntry(AccountRole.PROMOTER, "推广员中心 · 招商分润", "查看下属俱乐部业绩、专属招商码与月结回单", Color(0xFF8B5CF6), AppRoutes.PR1)
        )
    }
    AppBottomSheet(title = "切换身份与工作台", onDismiss = onDismiss) {
        Text(
            text = "只显示当前门店已开通的身份",
            fontSize = 12.sp,
            color = AppColors.InkMuted,
            modifier = Modifier.padding(bottom = 10.dp)
        )
        roles.filter { allowed(it.role) }.forEachIndexed { idx, entry ->
            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
            val active = currentRole == entry.role
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(IosRoundedShape(10.dp))
                    .background(if (active) AppColors.BgSoftField else Color.Transparent)
                    .tactileClickable(shape = IosRoundedShape(10.dp)) {
                        onDismiss()
                        onSelectRole(entry.role, entry.targetRoute)
                    }
                    .padding(horizontal = 10.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(entry.dot))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        fontSize = 14.5.sp,
                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = AppColors.InkPrimary
                    )
                    Text(
                        text = entry.subtitle,
                        fontSize = 11.5.sp,
                        color = AppColors.InkMuted,
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (active) {
                    SoftTag("当前", bg = AppColors.Obsidian, fg = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White)
                } else {
                    Text("进入 ›", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkSecondary)
                }
            }
        }
    }
}

/* ============================================================================
   13. 商品多维筛选与排序栏（分类 / 端游手游 / 价格区间 / 综合·销量·价格升降·最新）
   ============================================================================ */

fun filterAndSortServices(
    all: List<ServiceItem>,
    category: String = "全部",
    platform: String = "全部端",
    priceBracket: String = "不限",
    sortMode: ServiceSortMode = ServiceSortMode.RECOMMEND,
    keyword: String = ""
): List<ServiceItem> {
    val kw = keyword.trim()
    val filtered = all.filter { s ->
        val matchCat = category == "全部" || category == "推荐" || s.game == category
        val matchPlat = platform == "全部端" || s.platform == platform || s.platform == "全平台"
        val matchPrice = when (priceBracket) {
            "¥100内" -> s.price <= 10000L
            "¥100-300" -> s.price > 10000L && s.price <= 30000L
            "¥300+" -> s.price > 30000L
            else -> true
        }
        val matchKw = kw.isEmpty() ||
            s.title.contains(kw, ignoreCase = true) ||
            s.desc.contains(kw, ignoreCase = true) ||
            s.game.contains(kw, ignoreCase = true) ||
            s.platform.contains(kw, ignoreCase = true)
        matchCat && matchPlat && matchPrice && matchKw
    }
    return when (sortMode) {
        ServiceSortMode.RECOMMEND -> filtered
        ServiceSortMode.SALES -> filtered.sortedWith(compareByDescending<ServiceItem> { it.salesCount }.thenBy { it.price })
        ServiceSortMode.PRICE_ASC -> filtered.sortedBy { it.price }
        ServiceSortMode.PRICE_DESC -> filtered.sortedByDescending { it.price }
        ServiceSortMode.NEWEST -> filtered.sortedByDescending { it.id.removePrefix("p").toIntOrNull() ?: 0 }
    }
}

@Composable
fun ServiceFilterSortBar(
    sortMode: ServiceSortMode,
    onSortChange: (ServiceSortMode) -> Unit,
    platform: String,
    onPlatformChange: (String) -> Unit,
    priceBracket: String = "不限",
    onPriceBracketChange: ((String) -> Unit)? = null,
    resultCount: Int,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: Sort controls + optional grid/list morph toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isPrice = sortMode == ServiceSortMode.PRICE_ASC || sortMode == ServiceSortMode.PRICE_DESC
                listOf(
                    Triple("综合", sortMode == ServiceSortMode.RECOMMEND) { onSortChange(ServiceSortMode.RECOMMEND) },
                    Triple("销量", sortMode == ServiceSortMode.SALES) { onSortChange(ServiceSortMode.SALES) },
                    Triple(
                        when (sortMode) {
                            ServiceSortMode.PRICE_ASC -> "价格 ↑"
                            ServiceSortMode.PRICE_DESC -> "价格 ↓"
                            else -> "价格 ⇅"
                        },
                        isPrice
                    ) {
                        onSortChange(if (sortMode == ServiceSortMode.PRICE_ASC) ServiceSortMode.PRICE_DESC else ServiceSortMode.PRICE_ASC)
                    },
                    Triple("最新", sortMode == ServiceSortMode.NEWEST) { onSortChange(ServiceSortMode.NEWEST) }
                ).forEach { (lbl, active, click) ->
                    Text(
                        text = lbl,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (active) AppColors.InkPrimary else AppColors.InkMuted,
                        modifier = Modifier
                            .tactileClickable(shape = IosRoundedShape(6.dp), onClick = click)
                            .padding(horizontal = 3.dp, vertical = 3.dp)
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                Text("${resultCount}项", fontSize = 11.5.sp, color = AppColors.InkMuted)
            }
        }

        // Row 2: Platform (全部端 / 手游 / 端游) + Price bracket chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("全部端", "手游", "端游").forEach { p ->
                val on = platform == p
                SoftTag(
                    text = p,
                    bg = if (on) AppColors.Obsidian else AppColors.BgSoftField,
                    fg = if (on) (if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White) else AppColors.InkSecondary,
                    modifier = Modifier.tactileClickable(shape = IosShapes.Chip) { onPlatformChange(p) }
                )
            }
            if (onPriceBracketChange != null) {
                Box(modifier = Modifier.width(1.dp).height(12.dp).background(AppColors.BorderHairline))
                listOf("不限", "¥100内", "¥100-300", "¥300+").forEach { br ->
                    val on = priceBracket == br
                    SoftTag(
                        text = if (br == "不限") "全价位" else br,
                        bg = if (on) AppColors.TintGold else AppColors.BgSoftField,
                        fg = if (on) AppColors.GoldText else AppColors.InkSecondary,
                        modifier = Modifier.tactileClickable(shape = IosShapes.Chip) { onPriceBracketChange(br) }
                    )
                }
            }
        }
    }
}
