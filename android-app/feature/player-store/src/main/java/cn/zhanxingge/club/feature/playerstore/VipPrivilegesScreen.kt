package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.HeadsetMic
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.NOBLE_TIERS
import cn.zhanxingge.club.core.designsystem.components.NicknameAvatar
import cn.zhanxingge.club.core.designsystem.components.NobleInlineRibbonBadge
import cn.zhanxingge.club.core.designsystem.components.NobleTierIcon
import cn.zhanxingge.club.core.designsystem.components.NobleTierSpec
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.RankingSnapshot
import cn.zhanxingge.club.core.network.num
import cn.zhanxingge.club.core.network.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

private val VipHeroDarkTop = Color(0xFF0A0E1D)
private val VipHeroDarkMid = Color(0xFF121830)
private val VipHeroDarkBottom = Color(0xFF19213E)

private fun formatGrowthPoints(value: Int): String =
    NumberFormat.getNumberInstance(Locale.US).format(value.coerceAtLeast(0))

private fun privilegeIconAndTint(index: Int): Pair<ImageVector, Color> = when (index % 6) {
    0 -> Icons.Outlined.WorkspacePremium to Color(0xFFF5A623)
    1 -> Icons.Outlined.ShoppingBag to Color(0xFFFFC107)
    2 -> Icons.Outlined.AccountBalanceWallet to Color(0xFF3B82F6)
    3 -> Icons.Outlined.HeadsetMic to Color(0xFF0EA5E9)
    4 -> Icons.Outlined.EmojiEvents to Color(0xFFF59E0B)
    else -> Icons.Outlined.VerifiedUser to Color(0xFF10B981)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VipPrivilegesScreen(
    store: AppLiveStore,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val tiers = remember(store.tiers) {
        NOBLE_TIERS.map { base ->
            val live = store.tiers.firstOrNull { it.num("level").toInt() == base.level }
            if (live == null) base else base.copy(
                title = live.str("title").ifBlank { base.title },
                englishTag = live.str("englishTag").ifBlank { base.englishTag },
                emblemName = live.str("emblemName").ifBlank { base.emblemName },
                requiredExp = live.num("requiredExp").toInt().takeIf { it > 0 } ?: base.requiredExp,
                discountLabel = live.str("discountLabel").ifBlank { base.discountLabel },
                monthlyCoupon = live.str("monthlyCoupon").ifBlank { base.monthlyCoupon },
                iconUrl = live.str("iconUrl").let { if (it.isBlank()) "" else store.api.storeImage(it) }
            )
        }
    }

    val currentExp = store.points
    val currentTierLevel = store.level
    var selectedLevel by remember(currentTierLevel) {
        mutableIntStateOf(if (currentTierLevel in 1..7) currentTierLevel else 1)
    }
    var showRulesSheet by remember { mutableStateOf(false) }

    val activeTier = remember(selectedLevel, tiers) {
        tiers.firstOrNull { it.level == selectedLevel } ?: tiers.first()
    }
    val unlocked = currentTierLevel >= activeTier.level
    val remainingExp = (activeTier.requiredExp - currentExp).coerceAtLeast(0)
    val progress = remember(currentExp, activeTier.requiredExp, unlocked) {
        if (unlocked) 1f
        else if (activeTier.requiredExp <= 0) 0f
        else (currentExp.toFloat() / activeTier.requiredExp.toFloat()).coerceIn(0f, 1f)
    }
    val progressPercent = (progress * 100).toInt().coerceIn(0, 100)

    var bossBoard by remember { mutableStateOf<RankingSnapshot?>(null) }
    var bossBoardLoading by remember { mutableStateOf(false) }
    var bossBoardFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun loadBossBoard() {
        scope.launch {
            bossBoardLoading = true
            bossBoardFailed = false
            try {
                bossBoard = store.rank(boss = true, periodLabel = "总榜", positive = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                bossBoardFailed = true
            } finally {
                bossBoardLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        store.profile()
        loadBossBoard()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.BgCanvas)
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            // 1. Dark Cosmic Luxury Hero
            item(key = "hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(VipHeroDarkTop, VipHeroDarkMid, VipHeroDarkBottom)
                            )
                        )
                ) {
                    // Subtle starlight & golden nebula glow behind right crystal emblem
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val cx = size.width * 0.78f
                        val cy = size.height * 0.45f
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(
                                    activeTier.gemColor.copy(alpha = 0.24f),
                                    activeTier.metalMain.copy(alpha = 0.10f),
                                    Color.Transparent
                                ),
                                center = Offset(cx, cy),
                                radius = size.width * 0.46f
                            ),
                            radius = size.width * 0.46f,
                            center = Offset(cx, cy)
                        )
                        val stars = listOf(
                            Offset(size.width * 0.56f, size.height * 0.24f),
                            Offset(size.width * 0.64f, size.height * 0.64f),
                            Offset(size.width * 0.90f, size.height * 0.28f),
                            Offset(size.width * 0.88f, size.height * 0.66f)
                        )
                        stars.forEachIndexed { idx, pt ->
                            drawCircle(
                                color = Color(0xFFFFEAB0).copy(alpha = if (idx % 2 == 0) 0.55f else 0.30f),
                                radius = if (idx % 2 == 0) 2.2.dp.toPx() else 1.4.dp.toPx(),
                                center = pt
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(bottom = 32.dp)
                    ) {
                        // Top bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .padding(horizontal = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClickLabel = "返回", onClick = onBack),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = "返回",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text(
                                text = "贵族等级与权益",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.align(Alignment.Center)
                            )
                            Text(
                                text = "规则",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFFD1D7E8),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button) { showRulesSheet = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }

                        // Hero Main Content
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Unlock status pill
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (unlocked) Color(0x33FFDA38) else Color.White.copy(alpha = 0.08f)
                                        )
                                        .border(
                                            0.6.dp,
                                            if (unlocked) Color(0x88FFDA38) else Color.White.copy(alpha = 0.16f),
                                            RoundedCornerShape(6.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (unlocked) Icons.Rounded.LockOpen else Icons.Outlined.Lock,
                                        contentDescription = null,
                                        tint = if (unlocked) AppColors.Gold else Color(0xFFBDC5DB),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = if (unlocked) {
                                            if (currentTierLevel == activeTier.level) "当前等级" else "已解锁"
                                        } else "未解锁",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (unlocked) AppColors.Gold else Color(0xFFD7DDF0)
                                    )
                                }

                                Text(
                                    text = "Lv.${activeTier.level} ${activeTier.title}贵族",
                                    fontSize = 24.sp,
                                    lineHeight = 30.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFFFFECC2),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeTier.emblemName,
                                    fontSize = 13.sp,
                                    color = Color(0xFFB5BED6),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(Modifier.width(8.dp))
                            NobleTierIcon(
                                level = activeTier.level,
                                iconUrl = activeTier.iconUrl,
                                size = 112.dp
                            )
                        }

                        // Growth Progress Bar
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (unlocked) {
                                        "当前成长值 ${formatGrowthPoints(currentExp)} · 已解锁本阶权益"
                                    } else {
                                        "还差 ${formatGrowthPoints(remainingExp)} 成长值解锁"
                                    },
                                    fontSize = 12.5.sp,
                                    color = Color(0xFFC8D0E4)
                                )
                                Text(
                                    text = "$progressPercent%",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFE184)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (progress > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progress.coerceAtLeast(0.03f))
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(AppColors.Gold, Color(0xFFFFF0A6))
                                                )
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. White Sheet: 7-Tier Selector + 3-Col Metrics
            item(key = "selector_and_metrics") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (-16).dp)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(AppColors.BgSurface)
                ) {
                    // 7-Tier Crystal Icon Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tiers.forEach { tier ->
                            val isSelected = tier.level == selectedLevel
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(role = Role.Tab) { selectedLevel = tier.level }
                                    .padding(vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) AppColors.GoldSoft.copy(alpha = 0.65f) else Color.Transparent
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    NobleTierIcon(
                                        level = tier.level,
                                        iconUrl = tier.iconUrl,
                                        size = if (isSelected) 34.dp else 30.dp
                                    )
                                }
                                Text(
                                    text = tier.title,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) AppColors.InkPrimary else AppColors.InkSecondary,
                                    maxLines = 1
                                )
                                Box(
                                    modifier = Modifier
                                        .width(18.dp)
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) AppColors.Gold else Color.Transparent)
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.6.dp,
                        color = AppColors.DividerSubtle
                    )

                    // 3-Column Metrics Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VipMetricCell(
                            value = activeTier.discountLabel,
                            label = "下单折扣",
                            modifier = Modifier.weight(1f)
                        )
                        Box(Modifier.width(0.6.dp).height(28.dp).background(AppColors.DividerSubtle))
                        VipMetricCell(
                            value = activeTier.monthlyCoupon,
                            label = "月度无门槛券",
                            modifier = Modifier.weight(1f)
                        )
                        Box(Modifier.width(0.6.dp).height(28.dp).background(AppColors.DividerSubtle))
                        VipMetricCell(
                            value = activeTier.emblemName,
                            label = "专属立体晶钻",
                            modifier = Modifier.weight(1.15f)
                        )
                    }
                }
            }

            // 3. Privileges List Card
            item(key = "privileges") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (-6).dp)
                        .background(AppColors.BgSurface)
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${activeTier.title}专享权益",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.InkPrimary
                        )
                        Text(
                            text = if (unlocked) {
                                "已解锁 ${activeTier.privileges.size} 项权益"
                            } else {
                                "升级解锁 ${activeTier.privileges.size} 项权益"
                            },
                            fontSize = 12.sp,
                            color = if (unlocked) AppColors.GoldText else AppColors.InkMuted
                        )
                    }
                    Spacer(Modifier.height(10.dp))

                    activeTier.privileges.forEachIndexed { idx, item ->
                        val (iconVec, tintCol) = privilegeIconAndTint(idx)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = iconVec,
                                contentDescription = null,
                                tint = tintCol,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.desc,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = AppColors.InkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (unlocked) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "已解锁",
                                    tint = AppColors.Gold,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "未解锁",
                                    tint = AppColors.InkMuted.copy(alpha = 0.6f),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        if (idx < activeTier.privileges.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 36.dp),
                                thickness = 0.5.dp,
                                color = AppColors.DividerSubtle
                            )
                        }
                    }
                }
            }

            // 4. Boss Ranking Preview Block
            item(key = "boss_ranking_preview") {
                Spacer(Modifier.height(4.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.BgSurface)
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "老板榜",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppColors.InkPrimary
                            )
                            Text(
                                text = "总榜",
                                fontSize = 12.sp,
                                color = AppColors.InkMuted
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) {
                                    store.p24Tab = "老板榜"
                                    store.p24Period = "总榜"
                                    onNavigate(AppRoutes.P24)
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("完整榜单", fontSize = 13.sp, color = AppColors.InkSecondary)
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = AppColors.InkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    val rows = bossBoard?.rows.orEmpty().take(3)
                    when {
                        bossBoardLoading && rows.isEmpty() -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("加载中...", fontSize = 13.sp, color = AppColors.InkMuted)
                            }
                        }
                        rows.isEmpty() -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.EmojiEvents,
                                    contentDescription = null,
                                    tint = Color(0xFFF5A623),
                                    modifier = Modifier.size(38.dp)
                                )
                                Text(
                                    text = if (bossBoardFailed) "榜单加载失败" else "暂未产生排名",
                                    fontSize = 13.sp,
                                    color = AppColors.InkMuted
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .border(0.8.dp, AppColors.DividerSubtle, CircleShape)
                                        .clickable(role = Role.Button) { loadBossBoard() }
                                        .padding(horizontal = 16.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = AppColors.InkPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text("刷新", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.InkPrimary)
                                }
                            }
                        }
                        else -> {
                            rows.forEachIndexed { idx, entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "${entry.position}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = when (entry.position) {
                                            1L -> Color(0xFFD98B00)
                                            2L -> Color(0xFF6B7280)
                                            else -> Color(0xFFB4693E)
                                        },
                                        modifier = Modifier.width(22.dp),
                                        textAlign = TextAlign.Center
                                    )
                                    if (entry.avatarUrl.isNotBlank()) {
                                        StoreArtwork(entry.avatarUrl, Modifier.size(34.dp).clip(CircleShape), entry.name)
                                    } else {
                                        NicknameAvatar(entry.name, 34.dp, Modifier.clip(CircleShape))
                                    }
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = entry.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AppColors.InkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (entry.level > 0) {
                                            NobleInlineRibbonBadge(
                                                level = entry.level,
                                                text = "Lv.${entry.level}",
                                                iconUrl = entry.levelIconUrl
                                            )
                                        }
                                    }
                                    Text(
                                        text = entry.score,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.InkPrimary
                                    )
                                }
                                if (idx < rows.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom Brand Yellow CTA
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgSurface)
        ) {
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(CircleShape)
                        .background(AppColors.Gold)
                        .clickable(role = Role.Button) { onNavigate(AppRoutes.T2) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "去下单，加速升级",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.ObsidianOnDark
                    )
                }
            }
        }
    }

    if (showRulesSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRulesSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AppColors.BgSurface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.CardGiftcard, null, tint = AppColors.GoldText, modifier = Modifier.size(20.dp))
                    Text("贵族成长与权益说明", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                }
                Text(
                    text = "1. 在当前俱乐部完成真实有效订单后，将按实付金额累计成长值，达成对应门槛自动晋升贵族等级。",
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = AppColors.InkSecondary
                )
                Text(
                    text = "2. 贵族等级、徽章图标与权益配置归属于所在私域俱乐部，各店独立计算并实时同步。",
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = AppColors.InkSecondary
                )
                Text(
                    text = "3. 若订单发生原路退款，对应成长值将同步回退；具体折扣与礼券以门店最新规则为准。",
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = AppColors.InkSecondary
                )
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun VipMetricCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = AppColors.InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = label,
            fontSize = 12.sp,
            color = AppColors.InkMuted,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}
