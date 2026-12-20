package cn.zhanxingge.club.feature.pushsettings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cn.zhanxingge.club.core.designsystem.StarBrandMark
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppIconSizes
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.MotionSpecs
import cn.zhanxingge.club.core.designsystem.components.NobleInlineRibbonBadge
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SoftTextArea
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.components.UserAvatar
import cn.zhanxingge.club.core.designsystem.components.ChoiceStrip
import cn.zhanxingge.club.core.designsystem.components.EmptyResult
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AccountRole
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.BrandConfig
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.network.*
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import java.util.UUID

@Composable
private fun CacheControl(store: AppLiveStore) {
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    suspend fun read(clear: Boolean) {
        if (busy) return
        busy = true
        try {
            bytes = withContext(Dispatchers.IO) {
                if (clear) ClubApi.clearDisk()
                ClubApi.diskBytes()
            }
            if (clear) store.showToast("媒体磁盘缓存已清理", ToastTone.SUCCESS)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { bytes = null; store.showToast("缓存操作失败，请重试", ToastTone.WARN) }
        finally { busy = false }
    }
    LaunchedEffect(Unit) { read(false) }
    val size = bytes
    val label = when {
        busy -> "处理中…"
        size == null -> "重新统计"
        size < 1024 -> "$size B"
        else -> android.text.format.Formatter.formatShortFileSize(LocalContext.current, size)
    }
    SettingsLinearRow(
        title = "清理媒体缓存",
        icon = Icons.Outlined.CleaningServices,
        trailingText = label,
        onClick = {
            when {
                size == null -> scope.launch { read(false) }
                size <= 0 -> store.showToast("当前暂无可清理缓存")
                else -> store.showConfirm("确认清理本地缓存？", "清理媒体磁盘缓存（$label），不会移除登录信息、订单与聊天记录。",
                    "立即清理", onConfirm = { scope.launch { read(true) } })
            }
        }
    )
}

@Composable
private fun SettingsSectionLabel(title: String) {
    Text(
        text = title,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        color = AppColors.InkMuted,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 7.dp)
    )
}

@Composable
private fun SettingsLinearRow(
    title: String,
    icon: ImageVector? = null,
    trailingText: String = "",
    trailingContent: (@Composable () -> Unit)? = null,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.BgSurface)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = AppColors.InkPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            color = AppColors.InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailingContent != null) {
            trailingContent()
        } else if (trailingText.isNotBlank()) {
            Text(
                text = trailingText,
                fontSize = 13.5.sp,
                color = if (trailingText == "未设置") AppColors.InkMuted else AppColors.InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = AppColors.InkMuted.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/* ==================== P28 应用设置中心 ==================== */
@Composable
fun SettingsScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit, versionName: String) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("设置", onBack = onBack, bordered = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            // Top User Card Block (pure white)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.BgSurface)
                    .clickable(role = Role.Button) { onNavigate(AppRoutes.P28_E) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UserAvatar(
                    avatar = store.userProfile.avatar,
                    imageUrl = store.userProfile.avatarUrl,
                    size = 48.dp,
                    nickname = store.userProfile.nick.ifBlank { "用户" }
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = store.userProfile.nick.ifBlank { "个人资料" },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (store.api.signedIn) {
                            NobleInlineRibbonBadge(
                                level = store.level,
                                text = if (store.level > 0) "Lv.${store.level} ${store.memberTitle}".trim() else "Lv.0 ${store.memberTitle.ifBlank { "普通会员" }}",
                                iconUrl = store.levelIconUrl,
                                onClick = { onNavigate(AppRoutes.P25_VIP) }
                            )
                        }
                    }
                    Text(
                        text = store.clubProfile.name.ifBlank { "官方直营体验空间" },
                        fontSize = 12.5.sp,
                        color = AppColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("编辑资料", fontSize = 13.sp, color = AppColors.InkSecondary)
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = AppColors.InkMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Group 1: 账号与通知
            SettingsSectionLabel("账号与通知")
            Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgSurface)) {
                SettingsLinearRow("全局历史账单", Icons.Outlined.ReceiptLong, onClick = { onNavigate(AppRoutes.P28_ARCHIVE) })
                HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("账号安全与注销", Icons.Outlined.VerifiedUser, onClick = { onNavigate(AppRoutes.P28_F) })
                HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("消息推送与勿扰", Icons.Outlined.Notifications, onClick = { onNavigate(AppRoutes.P28_G) })
            }

            // Group 2: 通用与隐私
            SettingsSectionLabel("通用与隐私")
            Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgSurface)) {
                var darkOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset(-1f, -1f)) }
                SettingsLinearRow(
                    title = "深色模式",
                    icon = Icons.Outlined.DarkMode,
                    showChevron = false,
                    trailingContent = {
                        Box(
                            modifier = Modifier.onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                darkOrigin = androidx.compose.ui.geometry.Offset(
                                    pos.x + coords.size.width / 2f,
                                    pos.y + coords.size.height / 2f
                                )
                            }
                        ) {
                            PrecisionSwitch(store.isDarkTheme, { store.triggerInkDropThemeFlip(darkOrigin.x, darkOrigin.y) })
                        }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow(
                    title = "排行榜隐身保护",
                    icon = Icons.Outlined.VisibilityOff,
                    showChevron = false,
                    trailingContent = {
                        PrecisionSwitch(store.userProfile.hideWealth, { store.edit(store.userProfile.copy(hideWealth = it)) })
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow(
                    title = "个性化推荐服务",
                    icon = Icons.Outlined.AutoAwesome,
                    showChevron = false,
                    trailingContent = {
                        PrecisionSwitch(store.personalRec, { store.personalRec = it })
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("系统权限管理", Icons.Outlined.Tune, trailingText = "相机、麦克风、通知", onClick = { onNavigate(AppRoutes.P28_PERM) })
                HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("未成年人消费保护", Icons.Outlined.Lock, trailingText = "查看规则", onClick = {
                    store.showConfirm("未成年人消费保护", "已识别为未成年人的账号不能消费，不受订单金额影响。", "知道了", null)
                })
                HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                CacheControl(store)
            }

            // Group 3: 工作台
            SettingsSectionLabel("工作台")
            val roleEntries = listOf(
                Triple(AccountRole.PLAYER, "玩家工作台", AppRoutes.T1),
                Triple(AccountRole.TALENT, "达人工作台", AppRoutes.W1),
                Triple(AccountRole.MERCHANT, "商家工作台", AppRoutes.M1),
                Triple(AccountRole.PROMOTER, "推广工作台", AppRoutes.PR1)
            ).filter { (role, _, _) -> store.allows(role) }
            Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgSurface)) {
                roleEntries.forEachIndexed { idx, (role, title, dest) ->
                    val active = store.accountRole == role
                    SettingsLinearRow(
                        title = title,
                        icon = Icons.Outlined.Dashboard,
                        trailingContent = if (active) {
                            {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AppColors.GoldSoft)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = role.label,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AppColors.GoldText
                                    )
                                }
                            }
                        } else null,
                        trailingText = if (active) "" else "切换",
                        onClick = { onNavigate(dest) }
                    )
                    if (idx < roleEntries.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    }
                }
            }

            // Group 4: 协议与隐私
            SettingsSectionLabel("协议与隐私")
            Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgSurface)) {
                SettingsLinearRow("用户服务协议", onClick = { onNavigate(AppRoutes.P28_AGREE) })
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("隐私政策", onClick = { onNavigate(AppRoutes.P28_PRIV) })
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("商家入驻协议与授权委托书", onClick = { onNavigate(AppRoutes.M0) })
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("个人信息收集清单", onClick = {
                    store.showConfirm("个人信息收集清单", "① 手机号或短 ID（登录）；② 本次登录的设备型号、客户端类型与版本；③ 您主动提交的反馈及联系信息。", "知道了", null)
                })
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                val sdkInfo = androidx.compose.ui.res.stringResource(R.string.delta_push_disclosure)
                SettingsLinearRow("第三方 SDK 共享清单", onClick = {
                    store.showConfirm("第三方 SDK 清单", sdkInfo, "知道了", null)
                })
            }

            // Group 5: 帮助与关于
            SettingsSectionLabel("帮助与关于")
            Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgSurface)) {
                SettingsLinearRow("意见反馈与违规举报", onClick = { onNavigate(AppRoutes.P28_FB) })
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingsLinearRow("关于${BrandConfig.APP_NAME}", trailingText = "v$versionName", onClick = { onNavigate(AppRoutes.P28_ABOUT) })
            }

            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.BgSurface)
                    .clickable(role = Role.Button) {
                        store.showConfirm(
                            title = "确认退出登录？",
                            description = "退出后将停止当前设备的实时订单与语音推送。",
                            confirmText = "确认退出",
                            danger = true,
                            onConfirm = { store.logout() }
                        )
                    }
                    .padding(vertical = 15.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "退出当前账号",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.Crimson
                )
            }
        }
    }
}

/* ==================== P28-E 编辑资料（奶油黄头部 + 悬浮头像 + 纯白信息分组） ==================== */
@Composable
fun EditProfileScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val u = store.userProfile
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp)
    ) {
        // Creamy-yellow Top Banner + Floating Overlapping Avatar
        Box(modifier = Modifier.fillMaxWidth()) {
            // Top Hero Backdrop
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFFFFF3BA), Color(0xFFFFF7D2), Color(0xFFFFFCEB))
                        )
                    )
            ) {
                if (u.backgroundUrl.isNotBlank()) {
                    AppImage(
                        key = u.bgImg,
                        contentDescription = "主页背景",
                        imageUrl = u.backgroundUrl,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0x45FFFFFF), Color(0x22FFFFFF), Color(0x55FFFFFF))
                                )
                            )
                    )
                } else {
                    StarBrandMark(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 22.dp, bottom = 26.dp)
                            .size(104.dp)
                    )
                }

                // Top Bar inside Hero
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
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
                            tint = AppColors.ObsidianOnDark,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "编辑资料",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.ObsidianOnDark,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    if (store.personalRec && u.shortId.isNotBlank()) {
                        Text(
                            text = "快速设置",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.ObsidianOnDark,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { onNavigate(AppRoutes.P03_A) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Pure white rounded-top strip under hero
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 172.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(AppColors.BgSurface)
                    .padding(horizontal = 16.dp)
                    .padding(top = 18.dp, bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { onNavigate(AppRoutes.P28_BG) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = null,
                            tint = AppColors.InkSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("更换背景图", fontSize = 13.5.sp, color = AppColors.InkSecondary)
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = AppColors.InkMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "更换头像",
                    fontSize = 13.sp,
                    color = AppColors.InkSecondary,
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .clickable(role = Role.Button) { onNavigate(AppRoutes.P28_AV) }
                )
            }

            // Floating Avatar with Yellow Camera Badge
            Box(
                modifier = Modifier
                    .padding(start = 20.dp, top = 128.dp)
                    .size(78.dp)
                    .clickable(role = Role.Button, onClickLabel = "更换头像") { onNavigate(AppRoutes.P28_AV) }
            ) {
                UserAvatar(
                    avatar = u.avatar,
                    imageUrl = u.avatarUrl,
                    size = 78.dp,
                    borderColor = Color.White,
                    borderWidth = 3.dp,
                    nickname = u.nick.ifBlank { "用户" }
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(AppColors.Gold)
                        .border(2.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoCamera,
                        contentDescription = null,
                        tint = AppColors.ObsidianOnDark,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Basic Info Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgSurface)
        ) {
            Text(
                text = "基本资料",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
            )
            SettingsLinearRow("用户名", trailingText = u.nick.ifBlank { "未设置" }, onClick = { onNavigate(AppRoutes.P28_U) })
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
            SettingsLinearRow("性别", trailingText = u.gender.ifBlank { "保密" }, onClick = { onNavigate(AppRoutes.P28_SEX) })
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
            val bdayText = when {
                u.birthday.isBlank() -> "未设置"
                u.birthday == "保密" -> "保密"
                u.zodiac.isNotBlank() -> "${u.birthday} · ${u.zodiac}"
                else -> u.birthday
            }
            SettingsLinearRow("生日与星座", trailingText = bdayText, onClick = { onNavigate(AppRoutes.P28_BDAY) })
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
            SettingsLinearRow("常驻城市", trailingText = u.city.ifBlank { "未设置" }, onClick = { onNavigate(AppRoutes.P28_CITY) })
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
            SettingsLinearRow("个性签名", trailingText = u.bio.ifBlank { "未设置" }, onClick = { onNavigate(AppRoutes.P28_BIO) })
        }

        Spacer(Modifier.height(10.dp))

        // Game Info Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgSurface)
        ) {
            Text(
                text = "游戏资料",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onNavigate(AppRoutes.P26_GAME) }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Client3DIcon(Client3DIconType.GAME_CARD, 22.dp)
                Text(
                    text = "我的游戏名片",
                    fontSize = 15.sp,
                    color = AppColors.InkPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${store.userGames.size} 张",
                    fontSize = 13.5.sp,
                    color = AppColors.InkSecondary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = AppColors.InkMuted.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/* ==================== P28-AV 更换头像（零线框 + 弹性缩放高亮选中） ==================== */
@Composable
fun EditAvatarScreen(store: AppLiveStore, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(store.userProfile.avatar) }
    val picker=androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ){ uri->if(uri!=null)store.upload(uri,false,onBack) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("更换头像", onBack = onBack, bordered = true)
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            UserAvatar(draft, imageUrl = store.userProfile.avatarUrl, size = 96.dp, nickname = store.userProfile.nick.ifBlank { "用户" })
            Text("当前预览", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
            PrimaryButton("从手机相册选择",modifier=Modifier.fillMaxWidth(),onClick={picker.launch("image/*")})
        }
    }
}

/* ==================== P28-BG 更换主页背景（无头像线框 + 无硬框选） ==================== */
@Composable
fun EditBgScreen(store: AppLiveStore, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(store.userProfile.bgImg) }
    val picker=androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ){ uri->if(uri!=null)store.upload(uri,true,onBack) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("更换主页背景", onBack = onBack, bordered = true)
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(152.dp).clip(IosRoundedShape(12.dp))) {
                AppImage(draft, "预览",imageUrl=store.userProfile.backgroundUrl, modifier = Modifier.fillMaxSize())
                Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x280E1118), Color(0xBB0E1118)))))
                Row(modifier = Modifier.align(Alignment.BottomStart).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UserAvatar(store.userProfile.avatar, imageUrl = store.userProfile.avatarUrl, size = 40.dp, nickname = store.userProfile.nick.ifBlank { "用户" })
                    Column {
                        Text(store.userProfile.nick, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("个人主页顶图预览", color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp)
                    }
                }
            }
            PrimaryButton("选择主页背景",modifier=Modifier.fillMaxWidth(),onClick={picker.launch("image/*")})
        }
    }
}

/* ==================== P28-U 修改用户名（自有曜石黑金配色 + 确认弹窗） ==================== */
@Composable
fun EditUsernameScreen(store: AppLiveStore, onBack: () -> Unit) {
    var nick by remember { mutableStateOf(store.userProfile.nick) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("修改用户名", onBack = onBack, bordered = true)
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(store.clubProfile.name, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            UnderlineTextField(nick, { if (it.length <= 15) nick = it }, "请输入新的用户名（2–15位）")
            Text(
                "只更新当前俱乐部的昵称，不会改动其他门店的资料。",
                fontSize = 12.sp,
                color = AppColors.InkSecondary,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 24.dp)
            )
            PrimaryButton("确认修改", modifier = Modifier.fillMaxWidth(), onClick = {
                val trimmed = nick.trim()
                if (trimmed.length < 2 || trimmed.length > 15) store.showToast("用户名需 2–15 位", ToastTone.WARN)
                else if (trimmed.first().isDigit()) store.showToast("用户名不能以数字开头", ToastTone.WARN)
                else store.showConfirm(
                    title = "确认修改用户名？",
                    description = "将本店昵称修改为「$trimmed」？",
                    cancelText = "再想想",
                    confirmText = "确认修改",
                    onConfirm = {
                        store.renameHere(trimmed, done = onBack)
                    }
                )
            })
            Spacer(Modifier.height(26.dp))
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "• 不能以数字或特殊符号开头",
                    "• 支持中文、英文及下划线，长度 2–15 位",
                    "• 禁止包含违规词汇或冒充官方客服标识"
                ).forEach { rule ->
                    Text(rule, fontSize = 12.sp, color = AppColors.InkMuted)
                }
            }
        }
    }
}

/* ==================== P28-SEX 修改性别 ==================== */
@Composable
fun EditGenderScreen(store: AppLiveStore, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(store.userProfile.gender) }
    val opts = listOf(
        "男" to "展示在个人主页基础名片中",
        "女" to "展示在个人主页基础名片中",
        "保密" to "不对其他玩家与达人公开显示"
    )
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("修改性别", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                opts.forEachIndexed { idx, (v, desc) ->
                    if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    val on = draft == v
                    SettingRowItem(
                        title = v,
                        subtitle = desc,
                        showChevron = false,
                        trailingContent = {
                            Box(
                                modifier = Modifier.size(18.dp).clip(CircleShape)
                                    .background(if (on) AppColors.Obsidian else Color.White)
                                    .border(1.5.dp, if (on) AppColors.Obsidian else Color(0xFFCBD2DC), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(11.dp))
                            }
                        },
                        onClick = { draft = v }
                    )
                }
            }
            PrimaryButton("保存性别设置", onClick = {
                store.edit(store.userProfile.copy(gender = draft),done=onBack)
            })
        }
    }
}

/* ==================== P28-BDAY 修改生日与星座 ==================== */
@Composable
fun EditBirthdayScreen(store: AppLiveStore, onBack: () -> Unit) {
    var curB by remember { mutableStateOf(store.userProfile.birthday) }
    var curZ by remember { mutableStateOf(store.userProfile.zodiac) }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("生日与星座", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("当前选择", fontSize = 11.5.sp, color = AppColors.InkMuted)
                        Text(curB, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
                    }
                    SoftTag(curZ, bg = AppColors.TintGold, fg = AppColors.GoldText)
                }
            }
            UnderlineTextField(curB,{curB=it},"YYYY-MM-DD")
            PrimaryButton("保存生日与星座", modifier = Modifier.fillMaxWidth(), onClick = {
                store.edit(store.userProfile.copy(birthday = curB, zodiac = curZ),done=onBack)
            })
        }
    }
}

/* ==================== P28-CITY 选择城市 ==================== */
@Composable
fun EditCityScreen(store: AppLiveStore, onBack: () -> Unit) {
    var city by remember { mutableStateOf(if (store.userProfile.city == "保密") "" else store.userProfile.city) }
    val hotCities = listOf("成都", "上海", "北京", "深圳", "杭州", "广州", "重庆", "武汉", "保密")
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("选择常驻城市", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Text("手动输入城市", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 4.dp))
                UnderlineTextField(city, { city = it }, "输入城市名称，如：成都")
            }
            SurfaceCard {
                Text("热门城市", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                hotCities.chunked(3).forEachIndexed { idx, row ->
                    if (idx > 0) Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c ->
                            val active = (city.ifBlank { "保密" }) == c
                            if (active) PrimaryButton(c, compact = true, modifier = Modifier.weight(1f), onClick = { city = if (c == "保密") "" else c })
                            else OutlineButton(c, compact = true, modifier = Modifier.weight(1f), onClick = { city = if (c == "保密") "" else c })
                        }
                    }
                }
            }
            PrimaryButton("确认城市", modifier = Modifier.fillMaxWidth(), onClick = {
                val res = city.trim().ifBlank { "保密" }
                store.edit(store.userProfile.copy(city = res),done=onBack)
            })
        }
    }
}

/* ==================== P28-BIO 编辑个性签名 ==================== */
@Composable
fun EditBioScreen(store: AppLiveStore, onBack: () -> Unit) {
    var bio by remember { mutableStateOf(store.userProfile.bio) }
    val tips = listOf("稳健上分，连麦不压力", "今晚八点巅峰赛，来个绝活打野", "绝密航天固定车队，随时可开")
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("个性签名", onBack = onBack, bordered = true)
        Column(modifier = Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            SoftTextArea(bio, { if (it.length <= 60) bio = it }, "写一句有个性的电竞签名，展示在你的个人主页...", minHeight = 112.dp)
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("展示于个人主页头图下方", fontSize = 11.5.sp, color = AppColors.InkMuted)
                Text("${bio.length}/60", fontSize = 11.5.sp, color = AppColors.InkMuted)
            }
            Spacer(Modifier.height(18.dp))
            Text("灵感短句", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkSecondary, modifier = Modifier.padding(bottom = 8.dp))
            tips.forEach { tip ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(IosRoundedShape(10.dp))
                        .background(AppColors.BgSoftField)
                        .clickable { bio = tip }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(tip, fontSize = 12.5.sp, color = AppColors.InkSecondary)
                }
            }
            Spacer(Modifier.height(14.dp))
            PrimaryButton("保存个性签名", modifier = Modifier.fillMaxWidth(), onClick = {
                store.edit(store.userProfile.copy(bio = bio.trim()),done=onBack)
            })
        }
    }
}

/* ==================== P28-G 推送与勿扰 ==================== */
@Composable
fun PushSettingsScreen(
    store: AppLiveStore, onBack: () -> Unit,
    onPreference: (Mode, Boolean) -> Unit,
    device: @Composable (Mode, Boolean) -> Unit
) {
    val scopes = listOf(Mode.PLAYER_MODE to "玩家", Mode.BOOSTER_MODE to "达人", Mode.MERCHANT_MODE to "商家")
        .filter { it.first == Mode.PLAYER_MODE || it.first.name in store.grants }
    val initial = when (store.accountRole) {
        AccountRole.MERCHANT -> Mode.MERCHANT_MODE
        AccountRole.TALENT -> Mode.BOOSTER_MODE
        else -> Mode.PLAYER_MODE
    }
    var mode by remember(store, scopes) { mutableStateOf(scopes.firstOrNull { it.first == initial }?.first ?: Mode.PLAYER_MODE) }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("消息推送与勿扰", onBack = onBack, grayBg = true)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!store.api.signedIn || store.api.club <= 0) {
                EmptyResult("尚未进入俱乐部", "登录并进入俱乐部后即可设置消息提醒。")
            } else {
                androidx.compose.runtime.key(store, mode) {
                    val scope = rememberCoroutineScope()
                    val target = mode
                    val client = remember { PushContract(store.api, target) }
                    var saved by remember { mutableStateOf<JsonObject?>(null) }
                    var draft by remember { mutableStateOf(body()) }
                    var busy by remember { mutableStateOf(false) }
                    var failed by remember { mutableStateOf(false) }
                    var attempt by remember { mutableIntStateOf(0) }
                    if (scopes.size > 1) {
                        ChoiceStrip(scopes.map { it.second }, scopes.first { it.first == mode }.second) { label ->
                            val next = scopes.first { it.second == label }.first
                            if (!busy && next != mode) {
                                if (saved != null && draft != saved) {
                                    store.showConfirm("切换提醒身份？", "尚未保存的修改将被丢弃。", "切换", onConfirm = { mode = next })
                                } else mode = next
                            }
                        }
                    }
                    LaunchedEffect(attempt) {
                        failed = false
                        try {
                            val prefs = client.preferences()
                            onPreference(target, prefs.flag("enabled"))
                            saved = prefs
                            draft = prefs
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed = true }
                    }
                    if (saved == null) {
                        if (failed) OutlineButton("暂时无法获取此身份设置，重试", { attempt++ })
                        else InlineRegionSkeleton(count = 2)
                    } else {
                        fun edit(fields: JsonObject) { if (!busy) draft = JsonObject(draft + fields) }
                        SurfaceCard {
                            SettingRowItem("消息提醒总开关", showChevron = false, trailingContent = {
                                PrecisionSwitch(draft.flag("enabled"), { edit(body("enabled" to it)) })
                            })
                            SettingRowItem("夜间勿扰（北京时间）", showChevron = false, trailingContent = {
                                PrecisionSwitch(draft.flag("dnd"), { edit(body("dnd" to it)) })
                            })
                            if (draft.flag("dnd")) {
                                val start = draft.str("start").take(5)
                                val end = draft.str("end").take(5)
                                val range = "$start–$end"
                                ChoiceStrip(listOf("22:00–08:00", "23:00–09:00", "00:00–08:00"), range) { r ->
                                    edit(body("start" to r.substringBefore("–"), "end" to r.substringAfter("–")))
                                }
                                var field by remember { mutableStateOf<String?>(null) }
                                SettingRowItem("开始时间", trailingText = start, onClick = { if (!busy) field = "start" })
                                SettingRowItem("结束时间", trailingText = (if (end < start) "次日 " else "") + end,
                                    onClick = { if (!busy) field = "end" })
                                field?.let { name ->
                                    val context = LocalContext.current
                                    val time = if (name == "start") start else end
                                    androidx.compose.runtime.DisposableEffect(context, name) {
                                        val picker = android.app.TimePickerDialog(context, { _, h, m ->
                                            edit(body(name to "%02d:%02d".format(java.util.Locale.ROOT, h, m)))
                                        }, time.take(2).toIntOrNull() ?: 0, time.takeLast(2).toIntOrNull() ?: 0, true)
                                        picker.setOnDismissListener { field = null }
                                        picker.show()
                                        onDispose { picker.setOnDismissListener(null); picker.dismiss() }
                                    }
                                }
                            }
                        }
                        val events = when (mode) {
                            Mode.PLAYER_MODE -> listOf("order" to "订单进度", "refund" to "退款结果", "chat" to "客服与达人私聊")
                            Mode.BOOSTER_MODE -> listOf("hall" to "接单大厅", "assign" to "指定订单")
                            Mode.MERCHANT_MODE -> listOf("chat" to "分配给我的客服会话", "dispatch" to "未接单升级提醒")
                        }
                        val labels = linkedMapOf("SOUND_VIBRATE" to "响铃震动", "SILENT_BANNER" to "静默", "OFF" to "关闭")
                        if (mode == Mode.BOOSTER_MODE) labels["VOICE_TTS"] = "语音播报"
                        SurfaceCard {
                            events.forEach { (key, title) ->
                                val categories = draft.child("categories")
                                val current = categories.str(key).ifBlank {
                                    if (mode == Mode.BOOSTER_MODE) "VOICE_TTS" else "SOUND_VIBRATE"
                                }
                                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                                ChoiceStrip(labels.values.toList(), labels[current].orEmpty()) { label ->
                                    val next = labels.entries.first { it.value == label }.key
                                    edit(body("categories" to JsonObject(categories + (key to JsonPrimitive(next)))))
                                }
                            }
                        }
                        if (mode == Mode.MERCHANT_MODE)
                            Text("仅接收在岗、已分配、角色授权且订阅的消息。", color = AppColors.InkMuted, fontSize = 13.sp)
                        if (mode == Mode.BOOSTER_MODE)
                            Text("听单游戏、金额和语音开关可在达人工作台调整。", color = AppColors.InkMuted, fontSize = 13.sp)
                        if (draft != saved && !busy) {
                            SettingRowItem("有未保存的修改", trailingText = "撤销", onClick = { saved?.let { draft = it } })
                        }
                        PrimaryButton(if (busy) "正在保存…" else "保存提醒设置", {
                            if (draft.flag("dnd") && draft.str("start") == draft.str("end")) {
                                store.showToast("勿扰开始和结束时间不能相同", ToastTone.WARN)
                            } else if (!busy) scope.launch {
                                busy = true
                                try {
                                    // 关闭在发出保存请求前即取消本机授权；无需等待回包或下一帧重组。
                                    if (!draft.flag("enabled")) onPreference(target, false)
                                    if (target == Mode.BOOSTER_MODE) store.stopDispatchListening()
                                    val result = client.save(draft)
                                    onPreference(target, result.flag("enabled"))
                                    saved = result
                                    draft = result
                                    store.showToast("提醒设置已保存", ToastTone.SUCCESS)
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { store.showToast("保存失败，请重试", ToastTone.WARN) }
                                finally { busy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth())
                        device(mode, saved?.flag("enabled") == true)
                    }
                }
            }
        }
    }
}

/* ==================== P28-F 账号安全与注销 ==================== */
private val blockingItems = mapOf(
    "openOrder" to "订单尚未完成或分账未结清", "pendingPayment" to "支付结果待确认",
    "pendingFinance" to "资金指令尚未核销", "pendingRefund" to "退款审核或原路退回中",
    "complaint" to "订单投诉或申诉未结案", "demoOrder" to "体验订单或退款未完结",
    "wallet" to "店内余额未清零", "playerFunds" to "达人收益、待结算或冻结款未清零",
    "deposit" to "达人押金或退押流程未结清", "withdrawal" to "提现处理中",
    "recovery" to "达人追偿欠款未结清", "serving" to "仍有跨店服务在进行",
    "playerRole" to "请先处理达人签约或入驻申请", "staffRole" to "请先办理员工离职",
    "ownerRole" to "请先完成门店负责人交接或闭店", "promoter" to "推广员身份或分润待结清",
    "relatedBusiness" to "另有投诉、结算或入驻申请未处理",
    "teamWork" to "协同履约或换人申请未结束",
    "consentChanged" to "身份或协议已变化，请撤回后重新确认",
    "historicalClaims" to "需先确认历史订单的查单与原路退费渠道",
    "sharedMedia" to "需核对仍在使用的公开图片或语音",
    "identityArchive" to "需人工核对签约或经营身份档案",
    "pendingVoice" to "达人名片语音仍待审核",
    "activeAttribution" to "本店客户归属计时尚未结束",
    "delivering" to "设备通知正在发送，请稍后再查",
    "withdrawalProof" to "提现凭据或打款状态待核验"
)

private fun localTime(value: String): String = runCatching {
    java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}.getOrDefault(value)

@Composable
fun AccountSecurityScreen(
    store: AppLiveStore, onBack: () -> Unit, onReset: () -> Unit,
    smsInput: @Composable (String, String, (String) -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var security by remember { mutableStateOf<JsonObject?>(null) }
    var check by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf("") }
    var proof by remember(section) { mutableStateOf("") }
    var password by remember(section) { mutableStateOf("") }
    var repeat by remember(section) { mutableStateOf("") }
    var phone by remember(section) { mutableStateOf("") }
    var code by remember(section, phone) { mutableStateOf("") }
    LaunchedEffect(revision) {
        error = ""
        check = null
        try {
            security = store.api.get(API + "account/security").jsonObject
            check = AccountClosureApi(store.api).check().jsonObject
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = (e as? Rejected)?.message ?: "账号状态读取失败，请重试" }
    }
    fun submit(path: String, input: JsonObject = body()) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val result = when (path) {
                    "delete-request" -> AccountClosureApi(store.api).request(input.str("password"), input.str("code"))
                    "delete-request/withdraw" -> AccountClosureApi(store.api).withdraw(input.str("requestId"))
                    else -> store.api.write(API + "account/" + path, input)
                }
                if (result.flag("loginRequired")) store.logout() else {
                    section = ""
                    revision++
                    store.showToast(when (path) {
                        "delete-request" -> "已提交注销申请，可在审核完成前撤回"
                        "delete-request/withdraw" -> "注销申请已撤回"
                        else -> "该登录会话已下线"
                    }, ToastTone.SUCCESS)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val failure = (e as? Rejected)?.code
                if (failure == 40906 || failure == 40907) revision++
                store.showToast(if (failure == 40100) "请核对密码、验证码或重新登录"
                    else (e as? Rejected)?.message ?: "操作结果未确认，请刷新", ToastTone.WARN)
            } finally { busy = false }
        }
    }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding().imePadding()) {
        AppTopBar("账号安全与注销", onBack = onBack, grayBg = true)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) settings@{
            if (error.isNotBlank()) OutlineButton("$error · 重试", onClick = { revision++ })
            val data = security
            if (data == null) {
                if (error.isBlank()) Text("正在加载账号信息…")
                return@settings
            }
            val hasPassword = data.flag("hasPassword")
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("短 ID", trailingText = data.str("bossShortId"), showChevron = false)
                SettingRowItem("绑定手机号", trailingText = data.str("phone").ifBlank { "未绑定" }, showChevron = false)
                SettingRowItem("实名防沉迷核验", showChevron = false, trailingText = when (data.str("ageStatus")) {
                    "ADULT_VERIFIED" -> "已认证 18+"
                    "MINOR" -> "未成年"
                    else -> "未认证"
                })
                if (hasPassword) SettingRowItem("修改密码", onClick = { section = if (section == "change") "" else "change" })
                if (data.str("phone").isNotBlank()) SettingRowItem(if (hasPassword) "短信找回密码" else "设置密码",
                    onClick = onReset)
            }
            if (section == "change") SurfaceCard {
                UnderlineTextField(proof, { proof = it.take(72) }, "当前密码", password = true)
                UnderlineTextField(password, { password = it.take(72) }, "新密码，至少 8 位", password = true)
                UnderlineTextField(repeat, { repeat = it.take(72) }, "确认新密码", password = true)
                Spacer(Modifier.height(12.dp))
                PrimaryButton("保存并退出所有设备", onClick = {
                    if (proof.isBlank() || password.isBlank() || password.length < 8 || password.toByteArray().size > 72 ||
                        password != repeat || proof == password) store.showToast("请检查原密码与两次新密码，新旧密码不能相同")
                    else submit("password", body("oldPassword" to proof, "newPassword" to password))
                })
            }
            SurfaceCard {
                Text("最近登录设备", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                data.rows("devices").forEach { device ->
                    val name = device.str("deviceName")
                    SettingRowItem(name, subtitle = localTime(device.str("loginAt")) + " · " + device.str("appVersion"),
                        showChevron = false, trailingContent = {
                            when {
                                device.flag("isCurrent") -> SoftTag("当前设备", bg = AppColors.TintGold, fg = AppColors.GoldText)
                                !device.flag("active") -> Text("已失效", fontSize = 12.sp, color = AppColors.InkMuted)
                                else -> OutlineButton("下线", compact = true, onClick = {
                                    store.showConfirm("确认下线该设备？", "「$name」的这次登录将失效。", "确认下线", danger = true,
                                        onConfirm = { submit("devices/" + device.str("sessionId") + "/revoke") })
                                })
                            }
                        })
                }
            }
            SurfaceCard {
                Text("永久注销账号", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                Spacer(Modifier.height(10.dp))
                val status = check
                val pending = status?.child("pending")?.takeIf { it.str("state") == "PENDING" }
                if (status?.str("lastState") == "REJECTED") {
                    Text("上次申请未通过，账号仍可正常使用。", fontSize = 13.sp, lineHeight = 20.sp)
                }
                when {
                    pending != null -> {
                        Text("申请已提交，最早于 " + localTime(pending.str("reviewAfter")) +
                            " 审核。期间暂停新业务，可查单或撤回。", fontSize = 13.sp, lineHeight = 20.sp)
                        Spacer(Modifier.height(10.dp))
                        (status?.get("blockers") as? JsonArray)?.forEach { item ->
                            Text("· " + (blockingItems[item.jsonPrimitive.content] ?: "仍需人工核对"),
                                fontSize = 13.sp, lineHeight = 22.sp, color = AppColors.InkSecondary)
                        }
                        OutlineButton("刷新进度", onClick = { revision++ })
                        OutlineButton("撤回注销申请", onClick = {
                            store.showConfirm("撤回申请？", "将恢复正常业务操作。", "确认撤回",
                                onConfirm = { submit("delete-request/withdraw", body("requestId" to pending.str("requestId"))) })
                        })
                    }
                    status == null -> Text(if (error.isBlank()) "正在核对全部门店…" else "清账状态未确认，暂不能申请")
                    !status.flag("canApply") -> {
                        Text("请先处理以下事项：", fontSize = 13.sp)
                        (status["blockers"] as? JsonArray)?.forEach { item ->
                            Text("· " + (blockingItems[item.jsonPrimitive.content] ?: "存在未结事项"),
                                fontSize = 13.sp, lineHeight = 22.sp, color = AppColors.InkSecondary)
                        }
                        OutlineButton("重新检查", onClick = { revision++ })
                    }
                    else -> {
                        Text("所有门店已通过预检。提交后进入 15 天冷静期，审核完成前可撤回。审核通过后账号将永久停用，依法留存必要的交易记录。",
                            fontSize = 13.sp, lineHeight = 20.sp)
                        if (section != "delete") {
                            SettingRowItem("申请永久注销", titleColor = AppColors.Crimson, onClick = { section = "delete" })
                        } else {
                            if (hasPassword) UnderlineTextField(proof, { proof = it.take(72) }, "输入登录密码确认身份", password = true)
                            else {
                                UnderlineTextField(phone, { phone = it.filter(Char::isDigit).take(11) }, "完整绑定手机号")
                                smsInput(phone, code) { code = it }
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlineButton("确认申请", textColor = AppColors.Crimson, onClick = {
                                if ((hasPassword && proof.isBlank()) || (!hasPassword && code.length != 6)) store.showToast("请先验证身份")
                                else store.showConfirm("确认申请永久注销？", "其他设备将下线。冷静期内可以撤回，不会立即删除账号。",
                                    "确认提交", danger = true, onConfirm = { submit("delete-request",
                                        if (hasPassword) body("password" to proof) else body("code" to code)) })
                            })
                        }
                    }
                }
            }
        }
    }
}

/* ==================== P28-PERM 系统权限管理 ==================== */
@Composable
fun SystemPermsScreen(store: AppLiveStore, onBack: () -> Unit) {
    val context = LocalContext.current
    fun microphoneAllowed() = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    fun notificationsAllowed() = context.getSystemService(android.app.NotificationManager::class.java)
        ?.areNotificationsEnabled() == true
    var mic by remember { mutableStateOf(microphoneAllowed()) }
    var notifications by remember { mutableStateOf(notificationsAllowed()) }
    val settings = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        mic = microphoneAllowed()
        notifications = notificationsAllowed()
    }
    fun open(notification: Boolean) {
        val intent = if (notification) {
            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", context.packageName, null))
        }
        try { settings.launch(intent) }
        catch (_: android.content.ActivityNotFoundException) { store.showToast("请到系统设置中管理应用权限") }
    }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("系统权限管理", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            SettingRowItem("系统通知", subtitle = "订单进度、消息与锁屏听单",
                trailingText = if (notifications) "已开启" else "未开启", onClick = { open(true) })
            HorizontalDivider(color = AppColors.DividerSubtle)
            SettingRowItem("麦克风", subtitle = "录制达人语音名片",
                trailingText = if (mic) "已授权" else "未授权", onClick = { open(false) })
            HorizontalDivider(color = AppColors.DividerSubtle)
            SettingRowItem("拍照识别", subtitle = "通过系统相机拍摄邀请二维码", trailingText = "按次调用")
            HorizontalDivider(color = AppColors.DividerSubtle)
            SettingRowItem("相册", subtitle = "只读取你主动选择的文件", trailingText = "按次选择")
        }
    }
}

/* ==================== P28-FB 意见反馈与举报 ==================== */
@Composable
fun FeedbackScreen(store: AppLiveStore, onBack: () -> Unit) {
    val types = listOf("功能建议", "体验异常", "违规举报", "资金/分账咨询")
    var selectedType by remember { mutableStateOf(types.first()) }
    var content by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val key = remember(content, selectedType, contact) { UUID.randomUUID().toString() }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("意见反馈与举报", onBack = onBack, grayBg = true)
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            SurfaceCard {
                Text("选择问题类型", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                ChoiceStrip(types, selectedType) { if (!busy) selectedType = it }
                Spacer(Modifier.height(14.dp))
                SoftTextArea(content, { if (!busy) content = it.take(2000) }, "请详细描述您遇到的问题、违规行为或建议，涉及订单可附单号...", minHeight = 110.dp)
                Text("${content.length} / 2000", color = AppColors.InkMuted, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.End).padding(top = 6.dp))
                UnderlineTextField(contact, { if (!busy) contact = it.take(64) }, "选填：联系方式（手机号 / 微信号）")
                Text("请勿填写密码、验证码或完整支付凭证。", fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(vertical = 12.dp))
                PrimaryButton(if (busy) "提交中…" else "提交反馈", modifier = Modifier.fillMaxWidth(), onClick = {
                    if (content.isBlank()) store.showToast("请先填写具体反馈内容", ToastTone.WARN)
                    else if (!busy) {
                        busy = true
                        val payload = body("category" to selectedType, "content" to content.trim(), "contact" to contact.trim())
                        scope.launch {
                            try {
                                val result = store.api.write(API + "feedback", payload, key = key)
                                store.showToast("已收到反馈，编号 " + result.str("feedbackId"), ToastTone.SUCCESS)
                                onBack()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                store.showToast(if ((e as? Rejected)?.code == 50300) "暂不能保存联系方式，可留空提交"
                                    else (e as? Rejected)?.message ?: "提交未确认，请重试", ToastTone.WARN)
                            } finally { busy = false }
                        }
                    }
                })
            }
        }
    }
}

/* ==================== P28-ABOUT 关于应用 ==================== */
@Composable
fun AboutAppScreen(
    store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit, versionName: String,
    versionCode: Int, agreement: AppAgreement, reloadPolicy: () -> Unit,
    onOfferUpdate: (cn.zhanxingge.club.core.network.AndroidRelease) -> Unit = {},
    hotUpdateStatus: String = ""
) {
    var busy by remember { mutableStateOf(false) }
    var result by remember(store) { mutableStateOf("") }
    var notes by remember(store) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("关于${BrandConfig.APP_NAME}", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(16.dp))
            Client3DIcon(Client3DIconType.CROWN, 60.dp)
            Spacer(Modifier.height(10.dp))
            Text(BrandConfig.APP_NAME, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text("Version $versionName (Build $versionCode)", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp, bottom = 20.dp))
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("检查新版本", trailingText = if (busy) "检查中…" else result, onClick = {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                notes = ""
                                val policy = store.api.get(API + "bootstrap").androidPolicy()
                                currentCoroutineContext().ensureActive()
                                val action = policy.release.action(versionCode)
                                if (action == ReleaseAction.REQUIRED || policy.agreement != agreement) {
                                    reloadPolicy()
                                    return@launch
                                }
                                if (action == ReleaseAction.OFFER) {
                                    result = "可更新至 v" + policy.release.latestName
                                    notes = policy.release.notes
                                    onOfferUpdate(policy.release)
                                } else result = if (action == ReleaseAction.OUTSIDE_ROLLOUT) "暂无可用更新" else "已是最新版本"
                            } catch (e: CancellationException) { throw e }
                            catch (_: PolicyUnavailable) { reloadPolicy() }
                            catch (_: Exception) { result = "检查失败，点击重试" }
                            finally { busy = false }
                        }
                    }
                })
                if (hotUpdateStatus.isNotBlank()) {
                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    SettingRowItem("热更新状态", trailingText = hotUpdateStatus, showChevron = false)
                }
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("用户服务协议", onClick = { onNavigate(AppRoutes.P28_AGREE) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("隐私政策", onClick = { onNavigate(AppRoutes.P28_PRIV) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("ICP 备案号", trailingText = BrandConfig.ICP_FILING, showChevron = false)
            }
            if (notes.isNotEmpty()) Text(notes, fontSize = 14.sp, color = AppColors.InkSecondary,
                lineHeight = 22.sp, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
            Text("${BrandConfig.COMPANY_NAME} 版权所有", fontSize = 11.sp, color = AppColors.InkMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 18.dp))
        }
    }
}

/* ==================== P28-AGREE 《用户服务协议》正文（独立页） ==================== */
@Composable
fun UserAgreementScreen(onBack: () -> Unit, agreement: AppAgreement) {
    if (!agreement.bundled) {
        PublishedAgreement("用户服务协议", agreement.version, agreement.terms, onBack)
        return
    }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("用户服务协议", onBack = onBack, bordered = true)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${BrandConfig.APP_NAME}用户服务协议", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("内置版本 ${agreement.version}", fontSize = 11.5.sp, color = AppColors.InkMuted)
            LegalSection("一、服务范围与私域归属", "本平台为合规私域电竞服务技术平台。用户通过邀请码或门店链接进入特定认证俱乐部后，所有服务履约、售后保障及账单记录均归属于该俱乐部，平台不跨俱乐部导流。")
            LegalSection("二、交易结算与原路退款", "全部订单资金通过微信支付服务商直连分账通道完成结算，平台与俱乐部均不设立预充值资金池。未开局服务支持全额原路退回至原微信支付账户。")
            LegalSection("三、账号与行为规范", "严禁诱导私下转账、使用外挂/非法脚本、发布涉赌或低俗言论。一经查实，平台有权依据风控条款采取限制接单、冻结或永久封禁等措施。")
            LegalSection("四、未成年人保护", "平台严格执行 18+ 实名认证机制，禁止未成年人签约成为达人，并提供监护人可开启的未成年人保护模式。")
        }
    }
}

/* ==================== P28-PRIV 《隐私政策》正文（独立页） ==================== */
@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit, agreement: AppAgreement) {
    if (!agreement.bundled) {
        PublishedAgreement("隐私政策", agreement.version, agreement.privacy, onBack)
        return
    }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("隐私政策", onBack = onBack, bordered = true)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${BrandConfig.APP_NAME}隐私政策", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("内置版本 ${agreement.version}", fontSize = 11.5.sp, color = AppColors.InkMuted)
            LegalSection("一、最小必要信息采集原则", "我们仅在您主动使用对应功能时采集必要信息：登录注册需采集手机号；签约达人及合规防沉迷需进行 18+ 实名核验；语音名片仅在您点击录制时申请麦克风权限。")
            LegalSection("二、私域数据隔离承诺", "您在任意俱乐部的聊天记录、订单偏好及消费明细均实行逻辑与权限隔离，绝不向第三方俱乐部或未经授权的外部机构共享。")
            LegalSection("三、第三方 SDK 使用说明", androidx.compose.ui.res.stringResource(R.string.delta_push_disclosure) + "为保护账号安全，登录时记录设备型号、客户端版本与登录时间。您可在账号安全页查看和撤销会话。")
            LegalSection("四、您的隐私控制权利", "您可随时在「设置 - 系统权限管理」关闭单项授权，在「设置 - 排行榜隐身保护」隐藏消费记录，或在「账号安全与注销」申请 15 天冷静期永久注销。")
        }
    }
}

@Composable
private fun PublishedAgreement(title: String, version: String, content: String, back: () -> Unit) {
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(title, onBack = back, bordered = true)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("版本 $version", fontSize = 12.sp, color = AppColors.InkMuted)
            Text(content, fontSize = 15.sp, lineHeight = 24.sp, color = AppColors.InkPrimary)
        }
    }
}

@Composable
private fun LegalSection(title: String, body: String) {
    Column {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
        Text(body, fontSize = 13.sp, color = AppColors.InkSecondary, lineHeight = 22.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
