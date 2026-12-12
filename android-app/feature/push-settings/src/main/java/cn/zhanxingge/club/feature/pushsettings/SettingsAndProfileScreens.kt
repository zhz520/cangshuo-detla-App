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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppIconSizes
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.MotionSpecs
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SoftTextArea
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.components.UserAvatar
import cn.zhanxingge.club.core.designsystem.components.scrollReveal
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AccountRole
import cn.zhanxingge.club.core.model.AppMockStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.BrandConfig
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ToastTone

/* ==================== P28 应用设置中心 ==================== */
@Composable
fun SettingsScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("设置", onBack = onBack, bordered = true)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(modifier = Modifier.scrollReveal(key = "set_account", index = 0)) {
                Text("账号与通知", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 4.dp))
                SettingRowItem("个人资料编辑", trailingText = store.userProfile.nick, onClick = { onNavigate(AppRoutes.P28_E) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("账号安全与注销", trailingText = "已实名", onClick = { onNavigate(AppRoutes.P28_F) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("消息推送与勿扰", trailingText = if (store.pushDnd) store.dndRange else "已开启", onClick = { onNavigate(AppRoutes.P28_G) })
            }

            HorizontalDivider(thickness = 6.dp, color = AppColors.BgSoftField)

            Column(modifier = Modifier.scrollReveal(key = "set_pref", index = 1)) {
                Text("通用与隐私", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 4.dp))
                var darkOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset(-1f, -1f)) }
                SettingRowItem(
                    title = "深色模式",
                    subtitle = if (store.isDarkTheme) "已开启深色外观" else "当前为纯白浅色外观",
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
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("排行榜隐身保护", showChevron = false, trailingContent = {
                    PrecisionSwitch(store.userProfile.hideWealth, { store.userProfile = store.userProfile.copy(hideWealth = it) })
                })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("个性化推荐服务", showChevron = false, trailingContent = {
                    PrecisionSwitch(store.personalRec, { store.personalRec = it })
                })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("系统权限管理", trailingText = "相机 / 麦克风 / 通知", onClick = { onNavigate(AppRoutes.P28_PERM) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("未成年人保护模式", trailingText = "未开启", onClick = {
                    store.showConfirm(
                        title = "${BrandConfig.APP_NAME}未成年人模式",
                        description = "为呵护未成年人健康成长，该模式下消费支付与部分功能将受限，请监护人设置监护密码。",
                        cancelText = "去开启",
                        confirmText = "我知道了"
                    )
                })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("清理本地缓存", trailingText = "${String.format("%.1f", store.cacheSizeMb)} MB", onClick = {
                    if (store.cacheSizeMb <= 0.0) store.showToast("当前暂无可清理缓存")
                    else store.showConfirm(
                        title = "确认清理本地缓存？",
                        description = "将清理临时图片与缓存文件（${String.format("%.1f", store.cacheSizeMb)} MB），不会影响订单与聊天记录。",
                        confirmText = "立即清理",
                        onConfirm = { store.cacheSizeMb = 0.0; store.showToast("缓存已清理完成", ToastTone.SUCCESS) }
                    )
                })
            }

            HorizontalDivider(thickness = 6.dp, color = AppColors.BgSoftField)

            // Simulated Role Switcher for reviewing Player / Talent / Merchant / Promoter workbenches
            Column(modifier = Modifier.scrollReveal(key = "set_role", index = 2)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("身份权限与工作台", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                    SoftTag(store.accountRole.label, bg = AppColors.TintGold, fg = AppColors.GoldText)
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        Triple(AccountRole.PLAYER, "玩家", AppRoutes.T1),
                        Triple(AccountRole.TALENT, "达人", AppRoutes.W1),
                        Triple(AccountRole.MERCHANT, "商家", AppRoutes.M1),
                        Triple(AccountRole.PROMOTER, "推广", AppRoutes.PR1)
                    ).forEach { (role, lbl, dest) ->
                        if (store.accountRole == role) {
                            PrimaryButton(lbl, compact = true, modifier = Modifier.weight(1f), onClick = { onNavigate(dest) })
                        } else {
                            OutlineButton(lbl, compact = true, modifier = Modifier.weight(1f), onClick = {
                                store.accountRole = role
                                store.showToast("已切换身份：${role.label}", ToastTone.SUCCESS)
                                onNavigate(dest)
                            })
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 6.dp, color = AppColors.BgSoftField)

            // Compliance & Independent Legal Pages
            Column(modifier = Modifier.scrollReveal(key = "set_legal", index = 3)) {
                Text("合规与关于", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 4.dp))
                SettingRowItem("用户服务协议", onClick = { onNavigate(AppRoutes.P28_AGREE) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("隐私政策", onClick = { onNavigate(AppRoutes.P28_PRIV) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("个人信息收集清单", onClick = {
                    store.showConfirm("个人信息收集清单", "① 手机号（登录与通知）；② 18+ 实名信息（仅限签约达人及合规防沉迷）；③ 设备风控标识（防外挂）。", "知道了", null)
                })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("第三方 SDK 共享清单", onClick = {
                    store.showConfirm("第三方 SDK 清单", "① 微信 OpenSDK（登录与分账支付）；② 腾讯云慧眼（达人活体核身）；③ 厂商系统级离线推送（HMS/MiPush/OPush/VPush）。", "知道了", null)
                })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("意见反馈与违规举报", onClick = { onNavigate(AppRoutes.P28_FB) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("关于${BrandConfig.APP_NAME}", trailingText = "v${BrandConfig.VERSION_NAME}", onClick = { onNavigate(AppRoutes.P28_ABOUT) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("体验首次注册引导流程", trailingText = "P01 → P03-B", onClick = { onNavigate(AppRoutes.P01) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("设计稿 66 页快速验收目录", trailingText = "66 页", trailingColor = AppColors.VoiceBlue, onClick = { onNavigate(AppRoutes.DIRECTORY) })
            }

            OutlineButton(
                text = "退出当前账号",
                textColor = AppColors.Crimson,
                borderColor = AppColors.Crimson.copy(alpha = 0.25f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                onClick = {
                    store.showConfirm(
                        title = "确认退出登录？",
                        description = "退出后将停止当前设备的实时订单与语音推送。",
                        confirmText = "确认退出",
                        danger = true,
                        onConfirm = { onNavigate(AppRoutes.P03); store.showToast("已退出登录") }
                    )
                }
            )
        }
    }
}

/* ==================== P28-E 编辑资料（每行直达独立编辑子页） ==================== */
@Composable
fun EditProfileScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val u = store.userProfile
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("编辑资料", onBack = onBack, bordered = true)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                SettingRowItem(
                    title = "头像",
                    leading = { Client3DIcon(Client3DIconType.CROWN, AppIconSizes.RowLeading) },
                    trailingContent = { UserAvatar(u.avatar, size = 40.dp) },
                    onClick = { onNavigate(AppRoutes.P28_AV) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem(
                    title = "主页背景图",
                    leading = { Client3DIcon(Client3DIconType.GAME_HOK, AppIconSizes.RowLeading) },
                    trailingContent = { AppImage(u.bgImg, "背景", modifier = Modifier.width(52.dp).height(32.dp).clip(IosRoundedShape(8.dp))) },
                    onClick = { onNavigate(AppRoutes.P28_BG) }
                )
            }
            HorizontalDivider(thickness = 6.dp, color = AppColors.BgSoftField)
            Column {
                SettingRowItem("用户名", trailingText = u.nick, leading = { Client3DIcon(Client3DIconType.CROWN, AppIconSizes.RowLeading) }, onClick = { onNavigate(AppRoutes.P28_U) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("性别", trailingText = u.gender, leading = { Client3DIcon(Client3DIconType.RANK, AppIconSizes.RowLeading) }, onClick = { onNavigate(AppRoutes.P28_SEX) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("生日与星座", trailingText = if (u.birthday == "保密") "保密" else "${u.birthday} · ${u.zodiac}", leading = { Client3DIcon(Client3DIconType.FIRE, AppIconSizes.RowLeading) }, onClick = { onNavigate(AppRoutes.P28_BDAY) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("常驻城市", trailingText = u.city, leading = { Client3DIcon(Client3DIconType.CLUB, AppIconSizes.RowLeading) }, onClick = { onNavigate(AppRoutes.P28_CITY) })
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem("个性签名", trailingText = u.bio.ifBlank { "未设置" }, leading = { Client3DIcon(Client3DIconType.FEEDBACK, AppIconSizes.RowLeading) }, onClick = { onNavigate(AppRoutes.P28_BIO) })
            }
            HorizontalDivider(thickness = 6.dp, color = AppColors.BgSoftField)
            SettingRowItem("我的游戏名片", trailingText = "${store.userGames.size} 张", leading = { Client3DIcon(Client3DIconType.GAME_CARD, AppIconSizes.RowLeading) }, onClick = { onNavigate(AppRoutes.P26_GAME) })
        }
    }
}

/* ==================== P28-AV 更换头像（零线框 + 弹性缩放高亮选中） ==================== */
@Composable
fun EditAvatarScreen(store: AppMockStore, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(store.userProfile.avatar) }
    val options = listOf(
        ImageKey.AVATAR_PRO_1 to "星夜战姬",
        ImageKey.AVATAR_PRO_2 to "暗影特勤",
        ImageKey.AVATAR_PRO_3 to "暖阳指挥",
        ImageKey.GAME_HOK_2 to "星渊射手"
    )
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("更换头像", onBack = onBack, bordered = true)
        Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            UserAvatar(draft, size = 96.dp)
            Text("当前预览", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
            Text(
                "精选头像",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                options.forEach { (key, lbl) ->
                    val on = draft == key
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .tactileClickable(shape = IosRoundedShape(12.dp)) { draft = key }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            UserAvatar(
                                avatar = key,
                                size = 56.dp
                            )
                            if (on) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.Obsidian),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Check, null, tint = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White, modifier = Modifier.size(11.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            lbl,
                            fontSize = 11.5.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) AppColors.InkPrimary else AppColors.InkMuted
                        )
                    }
                }
            }
            Spacer(Modifier.height(26.dp))
            PrimaryButton("确认使用此头像", pill = true, onClick = {
                store.userProfile = store.userProfile.copy(avatar = draft)
                store.showToast("头像已更新", ToastTone.SUCCESS)
                onBack()
            })
            Spacer(Modifier.height(10.dp))
            OutlineButton("从手机相册选择", modifier = Modifier.fillMaxWidth(), onClick = { store.showToast("已唤起系统相册选择图片") })
        }
    }
}

/* ==================== P28-BG 更换主页背景（无头像线框 + 无硬框选） ==================== */
@Composable
fun EditBgScreen(store: AppMockStore, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(store.userProfile.bgImg) }
    val bgs = listOf(
        ImageKey.HERO_SEASON to "曜石赛季剑客",
        ImageKey.HERO_OFFICIAL to "哑黑极简手柄",
        ImageKey.GAME_HOK_2 to "星渊国服射手",
        ImageKey.GAME_PEACE to "绝密战术先锋"
    )
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("更换主页背景", onBack = onBack, bordered = true)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(152.dp).clip(IosRoundedShape(12.dp))) {
                AppImage(draft, "预览", modifier = Modifier.fillMaxSize())
                Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x280E1118), Color(0xBB0E1118)))))
                Row(modifier = Modifier.align(Alignment.BottomStart).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UserAvatar(store.userProfile.avatar, size = 40.dp)
                    Column {
                        Text(store.userProfile.nick, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("个人主页顶图预览", color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp)
                    }
                }
            }
            Column {
                Text("精选主题背景", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(bottom = 10.dp))
                bgs.chunked(2).forEachIndexed { idx, row ->
                    if (idx > 0) Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (key, lbl) ->
                            val on = draft == key
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .tactileClickable(shape = IosRoundedShape(10.dp), pressedScale = 0.96f) { draft = key }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(78.dp)
                                        .clip(IosRoundedShape(10.dp))
                                ) {
                                    AppImage(key, lbl, modifier = Modifier.fillMaxSize())
                                    if (on) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(AppColors.Obsidian),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                                        }
                                    }
                                }
                                Text(
                                    lbl,
                                    fontSize = 12.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    color = if (on) AppColors.InkPrimary else AppColors.InkMuted,
                                    modifier = Modifier.padding(top = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
            PrimaryButton("设为个人主页背景", pill = true, onClick = {
                store.userProfile = store.userProfile.copy(bgImg = draft)
                store.showToast("个人主页背景已更新", ToastTone.SUCCESS)
                onBack()
            })
        }
    }
}

/* ==================== P28-U 修改用户名（自有曜石黑金配色 + 确认弹窗） ==================== */
@Composable
fun EditUsernameScreen(store: AppMockStore, onBack: () -> Unit) {
    var nick by remember { mutableStateOf(store.userProfile.nick) }
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        AppTopBar("修改用户名", onBack = onBack, bordered = true)
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Client3DIcon(Client3DIconType.CROWN, 46.dp)
            Spacer(Modifier.height(10.dp))
            Text("修改用户名", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text("当前用户名：${store.userProfile.nick}", fontSize = 13.sp, color = AppColors.InkSecondary, modifier = Modifier.padding(top = 6.dp, bottom = 24.dp))
            UnderlineTextField(nick, { if (it.length <= 15) nick = it }, "请输入新的用户名（2–15位）")
            Text(
                "用户名每年仅可修改一次，修改后将同步更新至俱乐部主页与订单名片。",
                fontSize = 12.sp,
                color = AppColors.GoldText,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 24.dp)
            )
            PrimaryButton("确认修改", onClick = {
                val trimmed = nick.trim()
                if (trimmed.length < 2 || trimmed.length > 15) store.showToast("用户名需 2–15 位", ToastTone.WARN)
                else if (trimmed.first().isDigit()) store.showToast("用户名不能以数字开头", ToastTone.WARN)
                else store.showConfirm(
                    title = "确认修改用户名？",
                    description = "即将把用户名修改为「$trimmed」。用户名每年仅可修改一次，请核对无误后确认。",
                    cancelText = "再想想",
                    confirmText = "确认修改",
                    onConfirm = {
                        store.userProfile = store.userProfile.copy(nick = trimmed)
                        store.showToast("用户名已修改为：$trimmed", ToastTone.SUCCESS)
                        onBack()
                    }
                )
            })
            Spacer(Modifier.height(26.dp))
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "• 不能以数字或特殊符号开头",
                    "• 支持中文、英文及下划线，长度 2–15 位",
                    "• 禁止包含违规词汇或冒充官方客服标识",
                    "• 无法使用已被其他玩家占用的用户名"
                ).forEach { rule ->
                    Text(rule, fontSize = 12.sp, color = AppColors.InkMuted)
                }
            }
        }
    }
}

/* ==================== P28-SEX 修改性别 ==================== */
@Composable
fun EditGenderScreen(store: AppMockStore, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(store.userProfile.gender) }
    val opts = listOf(
        "男" to "展示在个人主页基础名片中",
        "女" to "展示在个人主页基础名片中",
        "保密" to "不对其他玩家与达人公开显示"
    )
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("修改性别", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                store.userProfile = store.userProfile.copy(gender = draft)
                store.showToast("性别已更新", ToastTone.SUCCESS)
                onBack()
            })
        }
    }
}

/* ==================== P28-BDAY 修改生日与星座 ==================== */
@Composable
fun EditBirthdayScreen(store: AppMockStore, onBack: () -> Unit) {
    var curB by remember { mutableStateOf(store.userProfile.birthday) }
    var curZ by remember { mutableStateOf(store.userProfile.zodiac) }
    val presets = listOf(
        "1999-08-18" to "狮子座",
        "2001-03-26" to "白羊座",
        "2002-10-14" to "天秤座",
        "2004-01-28" to "水瓶座",
        "保密" to "保密"
    )
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("生日与星座", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("当前选择", fontSize = 11.5.sp, color = AppColors.InkMuted)
                        Text(curB, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
                    }
                    SoftTag(curZ, bg = AppColors.TintGold, fg = AppColors.GoldText)
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                presets.forEachIndexed { idx, (b, z) ->
                    if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    SettingRowItem(
                        title = b,
                        trailingText = z,
                        trailingColor = if (curB == b) AppColors.Obsidian else AppColors.InkMuted,
                        showChevron = false,
                        onClick = { curB = b; curZ = z }
                    )
                }
            }
            PrimaryButton("保存生日与星座", onClick = {
                store.userProfile = store.userProfile.copy(birthday = curB, zodiac = curZ)
                store.showToast("生日与星座已保存", ToastTone.SUCCESS)
                onBack()
            })
        }
    }
}

/* ==================== P28-CITY 选择城市 ==================== */
@Composable
fun EditCityScreen(store: AppMockStore, onBack: () -> Unit) {
    var city by remember { mutableStateOf(if (store.userProfile.city == "保密") "" else store.userProfile.city) }
    val hotCities = listOf("成都", "上海", "北京", "深圳", "杭州", "广州", "重庆", "武汉", "保密")
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("选择常驻城市", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            PrimaryButton("确认城市", onClick = {
                val res = city.trim().ifBlank { "保密" }
                store.userProfile = store.userProfile.copy(city = res)
                store.showToast("常驻城市已更新：$res", ToastTone.SUCCESS)
                onBack()
            })
        }
    }
}

/* ==================== P28-BIO 编辑个性签名 ==================== */
@Composable
fun EditBioScreen(store: AppMockStore, onBack: () -> Unit) {
    var bio by remember { mutableStateOf(store.userProfile.bio) }
    val tips = listOf("稳健上分，连麦不压力", "今晚八点巅峰赛，来个绝活打野", "绝密航天固定车队，随时可开")
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        AppTopBar("个性签名", onBack = onBack, bordered = true)
        Column(modifier = Modifier.padding(16.dp)) {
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
            PrimaryButton("保存个性签名", onClick = {
                store.userProfile = store.userProfile.copy(bio = bio.trim())
                store.showToast("个性签名已保存", ToastTone.SUCCESS)
                onBack()
            })
        }
    }
}

/* ==================== P28-G 推送与勿扰 ==================== */
@Composable
fun PushSettingsScreen(store: AppMockStore, onBack: () -> Unit) {
    val ranges = listOf("22:00–08:00", "23:00–09:00", "00:00–08:00")
    val evs = listOf("order" to "订单进度与发车提醒", "refund" to "原路退款审核结果", "chat" to "客服与达人私聊消息", "promo" to "俱乐部赛季优惠通知", "banner" to "应用内顶部横幅提示")
    val seq = listOf("响铃震动", "静默通知", "关闭")
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("消息推送与勿扰", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard {
                SettingRowItem("接收系统推送通知", showChevron = false, trailingContent = { PrecisionSwitch(store.pushMaster, { store.pushMaster = it }) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("夜间勿扰模式", showChevron = false, trailingContent = { PrecisionSwitch(store.pushDnd, { store.pushDnd = it }) })
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ranges.forEach { r ->
                        SoftTag(r, bg = if (store.dndRange == r) AppColors.Obsidian else AppColors.BgInput, fg = if (store.dndRange == r) Color.White else AppColors.InkSecondary, modifier = Modifier.clickable { store.dndRange = r })
                    }
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                evs.forEachIndexed { idx, (k, title) ->
                    if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    val cur = store.bossPushModes[k] ?: "响铃震动"
                    SettingRowItem(title, showChevron = false, trailingContent = {
                        SoftTag("$cur ↻", modifier = Modifier.clickable {
                            store.bossPushModes[k] = seq[(seq.indexOf(cur) + 1) % seq.size]
                        })
                    })
                }
            }
        }
    }
}

/* ==================== P28-F 账号安全与注销 ==================== */
@Composable
fun AccountSecurityScreen(store: AppMockStore, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("账号安全与注销", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("绑定手机号", trailingText = "138****6391", showChevron = false)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("实名防沉迷核验", showChevron = false, trailingContent = { SoftTag("已认证 18+", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("微信授权登录", showChevron = false, trailingContent = { SoftTag("已绑定", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
            }
            SurfaceCard {
                Text("登录设备管理", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                store.devices.forEachIndexed { idx, d ->
                    if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    SettingRowItem(
                        title = d.name,
                        subtitle = d.meta,
                        showChevron = false,
                        trailingContent = {
                            if (d.current) SoftTag("当前设备", bg = AppColors.TintGold, fg = AppColors.GoldText)
                            else OutlineButton("下线", compact = true, onClick = {
                                store.showConfirm(
                                    title = "确认下线该设备？",
                                    description = "下线「${d.name}」后，该设备需重新通过手机号验证登录。",
                                    confirmText = "确认下线",
                                    danger = true,
                                    onConfirm = { store.devices.remove(d); store.showToast("已下线设备", ToastTone.SUCCESS) }
                                )
                            })
                        }
                    )
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("申请永久注销账号（15天冷静期）", titleColor = AppColors.Crimson, onClick = {
                    store.showConfirm(
                        title = "确认申请永久注销？",
                        description = "提交后进入 15 天冷静期（期间可撤回），到期后所有账号与私域绑定将永久清除。",
                        confirmText = "确认注销",
                        danger = true,
                        onConfirm = { store.showToast("已提交注销申请（15 天冷静期）", ToastTone.WARN) }
                    )
                })
            }
        }
    }
}

/* ==================== P28-PERM 系统权限管理 ==================== */
@Composable
fun SystemPermsScreen(store: AppMockStore, onBack: () -> Unit) {
    val items = listOf(
        Triple("camera", "相机权限", "用于扫码加入私域俱乐部与达人实名核身"),
        Triple("album", "相册读取与写入", "用于上传战绩验收截图、更换头像与保存海报"),
        Triple("mic", "麦克风权限", "用于录制 9s 语音名片及聊天室语音消息"),
        Triple("notify", "系统离线通知", "用于订单发车、验单与售后退款结果实时提醒")
    )
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("系统权限管理", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                items.forEachIndexed { idx, (k, name, desc) ->
                    if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    SettingRowItem(name, subtitle = desc, showChevron = false, trailingContent = {
                        PrecisionSwitch(store.sysPerms[k] == true, { store.sysPerms[k] = it })
                    })
                }
            }
            Text("如需彻底收回系统级授权，可前往手机「设置 - 应用管理 - ${BrandConfig.APP_NAME}」中调整。", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

/* ==================== P28-FB 意见反馈与举报 ==================== */
@Composable
fun FeedbackScreen(store: AppMockStore, onBack: () -> Unit) {
    val types = listOf("功能建议", "体验异常", "违规举报", "资金/分账咨询")
    var selectedType by remember { mutableStateOf(types.first()) }
    var content by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("意见反馈与举报", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp)) {
            SurfaceCard {
                Text("选择问题类型", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    types.forEach { t ->
                        val on = selectedType == t
                        SoftTag(t, bg = if (on) AppColors.Obsidian else AppColors.BgInput, fg = if (on) Color.White else AppColors.InkSecondary, modifier = Modifier.clickable { selectedType = t })
                    }
                }
                Spacer(Modifier.height(14.dp))
                SoftTextArea(content, { content = it }, "请详细描述您遇到的问题、违规行为或建议，涉及订单可附单号...", minHeight = 110.dp)
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(contact, { contact = it }, "选填：联系方式（手机号 / 微信号）")
                Text("涉及私下转账、外挂代练与恶意言论的举报，风控团队将在 2 小时内核查响应。", fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(vertical = 12.dp))
                PrimaryButton("提交反馈", onClick = {
                    if (content.isBlank()) store.showToast("请先填写具体反馈内容", ToastTone.WARN)
                    else {
                        store.showToast("反馈已受理，风控团队 2 小时内响应", ToastTone.SUCCESS)
                        onBack()
                    }
                })
            }
        }
    }
}

/* ==================== P28-ABOUT 关于应用 ==================== */
@Composable
fun AboutAppScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("关于${BrandConfig.APP_NAME}", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(16.dp))
            Client3DIcon(Client3DIconType.CROWN, 60.dp)
            Spacer(Modifier.height(10.dp))
            Text(BrandConfig.APP_NAME, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text("Version ${BrandConfig.VERSION_NAME} (Build ${BrandConfig.BUILD_CODE})", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp, bottom = 20.dp))
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("检查新版本", showChevron = false, trailingContent = { SoftTag("最新", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) }, onClick = { store.showToast("当前已是最新版本 v${BrandConfig.VERSION_NAME}", ToastTone.SUCCESS) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("用户服务协议", onClick = { onNavigate(AppRoutes.P28_AGREE) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("隐私政策", onClick = { onNavigate(AppRoutes.P28_PRIV) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("ICP 备案号", trailingText = BrandConfig.ICP_FILING, showChevron = false)
            }
            Text("${BrandConfig.COMPANY_NAME} 版权所有", fontSize = 11.sp, color = AppColors.InkMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 18.dp))
        }
    }
}

/* ==================== P28-AGREE 《用户服务协议》正文（独立页） ==================== */
@Composable
fun UserAgreementScreen(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        AppTopBar("用户服务协议", onBack = onBack, bordered = true)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${BrandConfig.APP_NAME}用户服务协议", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("生效日期：2026 年 4 月 1 日 · 版本 v2.0", fontSize = 11.5.sp, color = AppColors.InkMuted)
            LegalSection("一、服务范围与私域归属", "本平台为合规私域电竞服务技术平台。用户通过邀请码或门店链接进入特定认证俱乐部后，所有服务履约、售后保障及账单记录均归属于该俱乐部，平台不跨俱乐部导流。")
            LegalSection("二、交易结算与原路退款", "全部订单资金通过微信支付服务商直连分账通道完成结算，平台与俱乐部均不设立预充值资金池。未开局服务支持全额原路退回至原微信支付账户。")
            LegalSection("三、账号与行为规范", "严禁诱导私下转账、使用外挂/非法脚本、发布涉赌或低俗言论。一经查实，平台有权依据风控条款采取限制接单、冻结或永久封禁等措施。")
            LegalSection("四、未成年人保护", "平台严格执行 18+ 实名认证机制，禁止未成年人签约成为达人，并提供监护人可开启的未成年人保护模式。")
        }
    }
}

/* ==================== P28-PRIV 《隐私政策》正文（独立页） ==================== */
@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        AppTopBar("隐私政策", onBack = onBack, bordered = true)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${BrandConfig.APP_NAME}隐私政策", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("更新日期：2026 年 4 月 1 日 · 版本 v2.0", fontSize = 11.5.sp, color = AppColors.InkMuted)
            LegalSection("一、最小必要信息采集原则", "我们仅在您主动使用对应功能时采集必要信息：登录注册需采集手机号；签约达人及合规防沉迷需进行 18+ 实名核验；语音名片仅在您点击录制时申请麦克风权限。")
            LegalSection("二、私域数据隔离承诺", "您在任意俱乐部的聊天记录、订单偏好及消费明细均实行逻辑与权限隔离，绝不向第三方俱乐部或未经授权的外部机构共享。")
            LegalSection("三、第三方 SDK 使用说明", "我们仅接入微信 OpenSDK（登录与分账支付）、腾讯云慧眼（达人活体核身）及主流手机厂商系统级离线推送 SDK，并已在设置页公示完整清单。")
            LegalSection("四、您的隐私控制权利", "您可随时在「设置 - 系统权限管理」关闭单项授权，在「设置 - 排行榜隐身保护」隐藏消费记录，或在「账号安全与注销」申请 15 天冷静期永久注销。")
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
