package cn.zhanxingge.club.feature.playerstore

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.ConstellationTierSelector
import cn.zhanxingge.club.core.designsystem.components.MotionSpecs
import cn.zhanxingge.club.core.designsystem.components.NobleCrestEmblem
import cn.zhanxingge.club.core.designsystem.components.NobleTierSpec
import cn.zhanxingge.club.core.designsystem.components.pagerParallax
import cn.zhanxingge.club.core.designsystem.components.parallaxHeader
import cn.zhanxingge.club.core.designsystem.components.scrollReveal
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import kotlinx.coroutines.launch
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.network.*

@Composable
fun Workspace.VipPrivilegesScreen() {
    Load(API+"profile") { profile ->
        val tiers = profile.membership()
        if (tiers.isEmpty()) Note("本店暂未开放会员等级")
        else TierGallery(tiers, profile.num("level").toInt(), profile.num("points"))
    }
}

@Composable
private fun Workspace.TierGallery(tiers: List<NobleTierSpec>, currentLevel: Int, currentExp: Long) {
    val onBack: () -> Unit = { back() }
    val pagerState = rememberPagerState(initialPage = (currentLevel - 1).coerceIn(tiers.indices)) { tiers.size }
    val activeTier = tiers[pagerState.currentPage]
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val isDark = AppColors.darkMode

    val stageGlow by animateColorAsState(
        targetValue = activeTier.metalMain,
        animationSpec = tween(420),
        label = "vipStageGlow"
    )

    val perkIcons = remember {
        listOf(
            Client3DIconType.CROWN,
            Client3DIconType.COUPON,
            Client3DIconType.PRICE,
            Client3DIconType.PRESALE,
            Client3DIconType.RANK,
            Client3DIconType.SHIELD
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.BgCanvas)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Pure Clean Top Bar (Zero grey/white boxes)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .tactileClickable(shape = CircleShape, pressedScale = 0.90f, onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = AppColors.InkPrimary, modifier = Modifier.size(26.dp))
                }
                Text("贵族等级与权益", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                Text(
                    text = "规则",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.InkSecondary,
                    modifier = Modifier
                        .tactileClickable(shape = IosShapes.Pill) {
                            show("各等级按本店成长值门槛解锁，当前成长值：$currentExp")
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 1. Open Floating Crystal Showcase Stage (NO outer card box, subtle parallax!)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .parallaxHeader({ scrollState.value.toFloat() }, factor = 0.25f),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxWidth().height(196.dp)) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.48f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    stageGlow.copy(alpha = if (isDark) 0.28f else 0.16f),
                                    stageGlow.copy(alpha = if (isDark) 0.08f else 0.04f),
                                    Color.Transparent
                                ),
                                center = Offset(cx, cy),
                                radius = size.width * 0.54f
                            ),
                            radius = size.width * 0.54f,
                            center = Offset(cx, cy)
                        )
                        drawCircle(
                            color = stageGlow.copy(alpha = if (isDark) 0.14f else 0.10f),
                            radius = size.height * 0.44f,
                            center = Offset(cx, cy),
                            style = Stroke(0.8.dp.toPx())
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        NobleCrestEmblem(level = activeTier.level, size = 112.dp, animated = true)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Lv.${activeTier.level} ${activeTier.title}贵族",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppColors.InkPrimary
                        )
                        Text(
                            text = "${activeTier.englishTag} · ${activeTier.emblemName}",
                            fontSize = 11.5.sp,
                            letterSpacing = 0.7.sp,
                            color = AppColors.InkMuted,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }

                // 2. Constellation 4-Point Star Tier Selector (ZERO wireframe selection borders!)
                ConstellationTierSelector(
                    tiers = tiers,
                    activeIndex = pagerState.targetPage,
                    onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } }
                )

                // 3. Swipeable Open Tier Summary (directly on pure white, NO card box wrapper!)
                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    pageSpacing = 16.dp,
                    modifier = Modifier.fillMaxWidth()
                ) { page ->
                    val tier = tiers[page]
                    val unlocked = currentLevel >= tier.level
                    val isCurrent = currentLevel == tier.level
                    val nextTarget = tiers.getOrNull(page + 1)?.requiredExp ?: tier.requiredExp
                    val ratio = when {
                        tier.level < currentLevel -> 1f
                        tier.level == currentLevel -> (currentExp.toFloat() / nextTarget.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        else -> (currentExp.toFloat() / tier.requiredExp.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    }
                    OpenTierSummaryBlock(
                        tier = tier,
                        isCurrent = isCurrent,
                        unlocked = unlocked,
                        currentExp = currentExp,
                        nextTargetExp = nextTarget,
                        progress = ratio
                    )
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = AppColors.DividerSubtle,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )

                // 4. Active Tier 6 Exclusive Privileges (Open 2-Column Grid — ZERO boxes, ZERO wireframe borders!)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Lv.${activeTier.level} ${activeTier.title} · 专属权益",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppColors.InkPrimary
                        )
                        Text(
                            text = if (currentLevel >= activeTier.level) "已生效" else "升级解锁",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (currentLevel >= activeTier.level) activeTier.metalDeep else AppColors.InkMuted
                        )
                    }

                    activeTier.privileges.chunked(2).forEachIndexed { rIdx, pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .scrollReveal("vip_perk_${activeTier.level}_$rIdx", rIdx),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            pair.forEachIndexed { cIdx, perk ->
                                val iconType = perkIcons[(rIdx * 2 + cIdx) % perkIcons.size]
                                val unlocked = currentLevel >= activeTier.level
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Client3DIcon(type = iconType, size = 26.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = perk.title,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppColors.InkPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            Icon(
                                                imageVector = if (unlocked) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                                                contentDescription = null,
                                                tint = if (unlocked) activeTier.metalMain else AppColors.InkMuted.copy(alpha = 0.35f),
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                        Text(
                                            text = perk.desc,
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp,
                                            color = AppColors.InkMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = AppColors.DividerSubtle,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )

                // 5. All 7 Crystalline Emblems Gallery (NO outer box, NO selection wireframe — highlight via spring scale + halo!)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column {
                        Text("七阶贵族晶钻图鉴", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                        Text(
                            "点击任意晶钻切换预览，选中态无框光晕凸显",
                            fontSize = 12.sp,
                            color = AppColors.InkMuted,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                    tiers.chunked(4).forEachIndexed { rIdx, rowTiers ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .scrollReveal("vip_emblems_$rIdx", rIdx),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowTiers.forEach { t ->
                                val picked = t.level == activeTier.level
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .tactileClickable(shape = IosRoundedShape(12.dp), showHighlight = false) {
                                            scope.launch { pagerState.animateScrollToPage(t.level - 1) }
                                        }
                                        .padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(54.dp)) {
                                        if (picked) {
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                drawCircle(
                                                    brush = Brush.radialGradient(
                                                        listOf(t.metalMain.copy(alpha = 0.28f), Color.Transparent)
                                                    ),
                                                    radius = size.minDimension * 0.56f
                                                )
                                            }
                                        }
                                        NobleCrestEmblem(
                                            level = t.level,
                                            size = 44.dp,
                                            animated = true,
                                            modifier = Modifier.graphicsLayer {
                                                alpha = if (picked) 1f else 0.72f
                                            }
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Lv.${t.level} ${t.title}",
                                        fontSize = 11.5.sp,
                                        fontWeight = if (picked) FontWeight.ExtraBold else FontWeight.Medium,
                                        color = if (picked) AppColors.InkPrimary else AppColors.InkMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (rowTiers.size < 4) {
                                repeat(4 - rowTiers.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = AppColors.DividerSubtle,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )

                // 6. Hall of Fame Top-3 Podium Preview (Inspired by Screenshot 4 — pure white editorial podium!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .scrollReveal("vip_hall_podium", 2),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("本店老板榜", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                        Text(
                            text = "完整榜单 ›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.InkMuted,
                            modifier = Modifier.tactileClickable(shape = IosShapes.Pill) {
                                open("board","排行榜",body("boss" to true))
                            }.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                    Load(STORE+"rankings?type=BOSS") { board ->
                        Rows(board.rows("items").take(3)) { row ->
                            SettingRowItem("NO. " + row.str("positionNo") + "    " + row.str("name"),
                                trailingText = row.num("score").yuan(), showChevron = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenTierSummaryBlock(
    tier: NobleTierSpec,
    isCurrent: Boolean,
    unlocked: Boolean,
    currentExp: Long,
    nextTargetExp: Long,
    progress: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    tier.level == 7 && unlocked -> "已达本店最高等级"
                    isCurrent -> "当前成长值 $currentExp / $nextTargetExp"
                    unlocked -> "已达成 Lv.${tier.level} 成长值门槛"
                    else -> "距离解锁还差 ${(tier.requiredExp - currentExp).coerceAtLeast(0)} 成长值"
                },
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = AppColors.InkSecondary
            )
            Text(
                text = "${(progress * 100).toInt()}%",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppColors.InkPrimary
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(IosShapes.Pill)
                .background(AppColors.BgInput)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .clip(IosShapes.Pill)
                    .background(Brush.horizontalGradient(listOf(tier.metalDeep, tier.metalMain, tier.metalLight)))
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            VipOpenStatCol(tier.requiredExp.toString(), "成长值门槛")
            Box(modifier = Modifier.width(0.6.dp).height(24.dp).background(AppColors.DividerSubtle))
            VipOpenStatCol("Lv." + tier.level, "贵族等级")
            Box(modifier = Modifier.width(0.6.dp).height(24.dp).background(AppColors.DividerSubtle))
            VipOpenStatCol(tier.emblemName, "专属立体晶钻")
        }
    }
}

@Composable
private fun VipOpenStatCol(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
        Text(label, fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
    }
}
