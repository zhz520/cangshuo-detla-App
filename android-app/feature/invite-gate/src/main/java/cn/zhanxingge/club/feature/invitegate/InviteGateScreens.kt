package cn.zhanxingge.club.feature.invitegate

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.ElasticNumberTicker
import cn.zhanxingge.club.core.designsystem.components.GeometricPetalOnboardingWheel
import cn.zhanxingge.club.core.designsystem.components.CompactOrderButton
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppMockStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.BrandConfig
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan
import kotlinx.coroutines.delay

/* ==================== P00 系统维护页 ==================== */
@Composable
fun MaintenanceScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Client3DIcon(Client3DIconType.SHIELD, size = 76.dp)
        Spacer(Modifier.height(18.dp))
        Text("系统例行维护中", fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "预计 04:00 恢复，在途订单权益与微信直连分账不受任何影响。",
            fontSize = 13.5.sp,
            color = AppColors.InkSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 21.sp
        )
        Spacer(Modifier.height(28.dp))
        PrimaryButton("刷新状态", onClick = {
            store.showToast("系统已恢复正常", ToastTone.SUCCESS)
            onNavigate(AppRoutes.T1)
        }, pill = true)
    }
}

/* ==================== P01 启动合规协议页 ==================== */
@Composable
fun PrivacyConsentScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.BgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        Text(
            text = "协议与隐私保护",
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Client3DIcon(Client3DIconType.SHIELD, size = 88.dp)
        }
        Text(
            text = "开始使用${BrandConfig.APP_NAME}前，请分别阅读并确认以下独立文件：",
            fontSize = 14.sp,
            color = AppColors.InkSecondary,
            lineHeight = 21.sp
        )
        Spacer(Modifier.height(14.dp))
        SurfaceCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            SettingRowItem(
                title = "《用户服务协议》",
                leading = { Client3DIcon(Client3DIconType.PRICE, 24.dp) },
                onClick = { onNavigate(AppRoutes.P28_AGREE) }
            )
            HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
            SettingRowItem(
                title = "《隐私政策》",
                leading = { Client3DIcon(Client3DIconType.SHIELD, 24.dp) },
                onClick = { onNavigate(AppRoutes.P28_PRIV) }
            )
        }
        Spacer(Modifier.weight(1f))
        PrimaryButton("同意并继续", onClick = { onNavigate(AppRoutes.P03) }, pill = true)
        Spacer(Modifier.height(12.dp))
        Text(
            text = "暂不同意，先浏览官方体验空间",
            fontSize = 13.sp,
            color = AppColors.InkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    store.showConfirm(
                        title = "暂不同意协议？",
                        description = "未同意前将无法登录与下单，您可先浏览官方直营体验空间。",
                        cancelText = "再看看",
                        confirmText = "去体验空间",
                        onConfirm = { onNavigate(AppRoutes.T1_OFF) }
                    )
                }
                .padding(vertical = 10.dp)
        )
    }
}

/* ==================== P03 手机号登录注册（真实 60s 验证码倒计时） ==================== */
@Composable
fun LoginScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var code by remember { mutableStateOf("842619") }
    var cooldown by remember { mutableIntStateOf(0) }

    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1000)
            cooldown -= 1
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.White).navigationBarsPadding()) {
        AppTopBar(title = "", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Text("手机号登录", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "未注册手机号验证后自动创建账号",
                fontSize = 13.sp,
                color = AppColors.InkMuted,
                modifier = Modifier.padding(top = 6.dp, bottom = 32.dp)
            )
            UnderlineTextField(
                value = store.loginPhone,
                onValueChange = { store.loginPhone = it },
                placeholder = "请输入手机号",
                leading = { Icon(Icons.Rounded.PhoneAndroid, null, tint = AppColors.InkSecondary, modifier = Modifier.size(20.dp)) }
            )
            Spacer(Modifier.height(16.dp))
            UnderlineTextField(
                value = code,
                onValueChange = { code = it },
                placeholder = "请输入验证码",
                leading = { Client3DIcon(Client3DIconType.SHIELD, 22.dp) },
                trailing = {
                    PrimaryButton(
                        text = if (cooldown > 0) "${cooldown}s 后重试" else "获取验证码",
                        onClick = {
                            if (cooldown == 0) {
                                cooldown = 60
                                store.showToast("验证码已发送至手机", ToastTone.SUCCESS)
                            }
                        },
                        compact = true,
                        bgColor = if (cooldown > 0) AppColors.InkMuted else AppColors.Obsidian
                    )
                }
            )
            Spacer(Modifier.height(26.dp))
            PrimaryButton("登录 / 注册", onClick = { onNavigate(AppRoutes.P03_A) }, pill = true)
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Text("登录即同意 ", fontSize = 12.sp, color = AppColors.InkMuted)
                Text("《用户服务协议》", fontSize = 12.sp, color = AppColors.VoiceBlue, modifier = Modifier.clickable { onNavigate(AppRoutes.P28_AGREE) })
                Text(" 与 ", fontSize = 12.sp, color = AppColors.InkMuted)
                Text("《隐私政策》", fontSize = 12.sp, color = AppColors.VoiceBlue, modifier = Modifier.clickable { onNavigate(AppRoutes.P28_PRIV) })
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                listOf("微信登录", "华为账号", "一键登录").forEach { label ->
                    OutlineButton(label, onClick = { onNavigate(AppRoutes.P03_A) }, compact = true)
                }
            }
        }
    }
}

/* ==================== P03-A 首次引导① 几何花瓣环绕引导轮盘 + 性别选择 ==================== */
@Composable
fun OnboardGenderScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var styleIdx by remember { mutableIntStateOf(0) }
    val styles = remember { listOf("冲分上星", "娱乐开黑", "语音陪练", "教学复盘") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF202636), AppColors.BgDarkHero, AppColors.BgDarkDeep)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Text("跳过", fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.clickable { onNavigate(AppRoutes.P03_B) }.padding(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text("定制你的开黑偏好", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("选择你的开黑方式，为你匹配更合拍的队友", fontSize = 13.sp, color = Color.White.copy(alpha = 0.68f), modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.height(16.dp))
        GeometricPetalOnboardingWheel(
            activeIndex = styleIdx,
            labels = styles,
            onSelect = { styleIdx = it }
        )
        Spacer(Modifier.height(22.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("男" to ImageKey.AVATAR_PRO_2, "女" to ImageKey.AVATAR_PRO_1).forEach { (gender, img) ->
                val active = store.userProfile.gender == gender
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(IosRoundedShape(18.dp))
                        .background(if (active) AppColors.Gold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.07f))
                        .border(1.5.dp, if (active) AppColors.Gold else Color.White.copy(alpha = 0.12f), IosRoundedShape(18.dp))
                        .clickable {
                            store.userProfile = store.userProfile.copy(gender = gender)
                            onNavigate(AppRoutes.P03_B)
                        }
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AppImage(img, gender, modifier = Modifier.fillMaxWidth().height(136.dp).clip(IosRoundedShape(12.dp)))
                    Spacer(Modifier.height(10.dp))
                    Text(if (gender == "男") "男生" else "女生", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

/* ==================== P03-B 首次引导② 选择兴趣游戏 ==================== */
@Composable
fun OnboardGamesScreen(store: AppMockStore, onBack: () -> Unit, onFinish: () -> Unit) {
    val allGames = remember {
        listOf(
            "王者荣耀" to ImageKey.GAME_HOK_2,
            "和平精英" to ImageKey.GAME_PEACE,
            "三角洲行动" to ImageKey.GAME_PEACE,
            "英雄联盟" to ImageKey.HERO_SEASON,
            "无畏契约" to ImageKey.HERO_OFFICIAL,
            "金铲铲之战" to ImageKey.GAME_HOK,
            "永劫无间" to ImageKey.HERO_SEASON,
            "CS2" to ImageKey.HERO_OFFICIAL,
            "绝地求生" to ImageKey.GAME_PEACE
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF202636), AppColors.BgDarkHero, AppColors.BgDarkDeep)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Text("跳过", fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.clickable(onClick = onFinish).padding(8.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("你喜欢玩哪些游戏", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("最多选择 5 个感兴趣的游戏（已选 ${store.onboardGames.size}/5）", fontSize = 13.sp, color = Color.White.copy(alpha = 0.68f), modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            allGames.chunked(3).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowItems.forEach { (name, img) ->
                        val picked = store.onboardGames.contains(name)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(106.dp)
                                .clip(IosRoundedShape(14.dp))
                                .border(1.5.dp, if (picked) AppColors.Gold else Color.White.copy(alpha = 0.1f), IosRoundedShape(14.dp))
                                .clickable {
                                    if (picked) store.onboardGames.remove(name)
                                    else if (store.onboardGames.size < 5) store.onboardGames.add(name)
                                    else store.showToast("最多选择 5 个游戏", ToastTone.WARN)
                                }
                        ) {
                            AppImage(img, name, modifier = Modifier.fillMaxSize())
                            Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD0C101A)))))
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(7.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (picked) AppColors.Gold else Color(0x70000000)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (picked) Icon(Icons.Rounded.Check, null, tint = AppColors.Obsidian, modifier = Modifier.size(13.dp))
                            }
                            Text(
                                text = name,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(7.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        PrimaryButton(
            text = "开启${BrandConfig.APP_NAME}",
            onClick = {
                onFinish()
                store.showConfirm(
                    title = "${BrandConfig.APP_NAME}未成年人模式",
                    description = "为呵护未成年人健康成长，平台推出未成年人模式。该模式下消费支付与部分功能将受限，请监护人主动选择并设置监护密码。",
                    cancelText = "开启未成年人模式",
                    confirmText = "我知道了"
                )
            },
            pill = true,
            bgColor = AppColors.Gold,
            contentColor = AppColors.Obsidian,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
        )
    }
}

/* ==================== P05 邀请码进店 ==================== */
@Composable
fun InviteCodeScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("加入俱乐部", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Text("输入邀请码", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(
                    value = store.inviteInput,
                    onValueChange = { store.inviteInput = it },
                    placeholder = "支持汉字 / 字母 / 数字",
                    trailing = {
                        PrimaryButton("识别", compact = true, onClick = {
                            val hit = if (store.inviteInput.contains("XINGHE", ignoreCase = true)) "星河电竞俱乐部"
                            else if (store.inviteInput.contains("JIJING", ignoreCase = true)) "极境电竞俱乐部"
                            else BrandConfig.DEFAULT_CLUB_NAME
                            store.invitePreviewName = hit
                            store.invitePreviewMeta = "评分 4.9 · 官方认证"
                            store.showToast("已识别门店：$hit", ToastTone.SUCCESS)
                        })
                    }
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("XINGGE88", "XINGHE66", "JIJING99").forEach { code ->
                        SoftTag(code, modifier = Modifier.clickable {
                            store.inviteInput = code
                            store.invitePreviewName = when (code) {
                                "XINGHE66" -> "星河电竞俱乐部"
                                "JIJING99" -> "极境电竞俱乐部"
                                else -> BrandConfig.DEFAULT_CLUB_NAME
                            }
                        })
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(IosRoundedShape(12.dp))
                        .background(AppColors.BgCanvas)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(store.invitePreviewName, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(store.invitePreviewMeta, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                    }
                    SoftTag("已认证", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                }
                Spacer(Modifier.height(16.dp))
                PrimaryButton("进入俱乐部", pill = true, onClick = {
                    store.clubProfile = store.clubProfile.copy(name = store.invitePreviewName)
                    onNavigate(AppRoutes.T1)
                    store.showToast("已进入：${store.invitePreviewName}", ToastTone.SUCCESS)
                })
            }
            SurfaceCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                SettingRowItem("前往官方直营体验空间", onClick = { onNavigate(AppRoutes.T1_OFF) })
            }
        }
    }
}

/* ==================== P06 切换/管理俱乐部（独立页） ==================== */
@Composable
fun ClubSwitchScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar(
            title = "切换俱乐部",
            onBack = onBack,
            grayBg = true,
            trailing = {
                Text("+ 加入", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.VoiceBlue, modifier = Modifier.clickable { onNavigate(AppRoutes.P05) })
            }
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Text("已加入的私域俱乐部（数据严格物理隔离）", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(horizontal = 2.dp))
            }
            items(store.joinedClubs, key = { it.code }) { club ->
                val isCur = store.clubProfile.name == club.name
                SurfaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Client3DIcon(Client3DIconType.CLUB, 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(club.name, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (isCur) SoftTag("当前", bg = AppColors.TintGold, fg = AppColors.GoldText)
                                else SoftTag(club.badge)
                            }
                            Text("评分 ${club.score} · 服务 ${club.served} · ${club.onlineDesc}", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlineButton("查看主页", compact = true, modifier = Modifier.weight(1f), onClick = {
                            store.clubProfile = store.clubProfile.copy(name = club.name)
                            onNavigate(AppRoutes.P07)
                        })
                        if (isCur) {
                            OutlineButton("留在当前", compact = true, modifier = Modifier.weight(1.2f), onClick = { onNavigate(AppRoutes.T1) })
                        } else {
                            PrimaryButton("切换至此店", compact = true, modifier = Modifier.weight(1.2f), onClick = {
                                store.showConfirm(
                                    title = "确认切换俱乐部？",
                                    description = "即将切换至「${club.name}」。各私域俱乐部订单与服务数据相互隔离，切换后将加载新门店内容。",
                                    confirmText = "确认切换",
                                    onConfirm = {
                                        store.clubProfile = store.clubProfile.copy(name = club.name)
                                        onNavigate(AppRoutes.T1)
                                        store.showToast("已切换：${club.name}", ToastTone.SUCCESS)
                                    }
                                )
                            })
                        }
                    }
                }
            }
            item(key = "actions") {
                Spacer(Modifier.height(4.dp))
                PrimaryButton("输入邀请码 / 扫码加入新俱乐部", onClick = { onNavigate(AppRoutes.P05) })
                Spacer(Modifier.height(10.dp))
                OutlineButton("前往官方直营体验空间", modifier = Modifier.fillMaxWidth(), onClick = { onNavigate(AppRoutes.T1_OFF) })
            }
        }
    }
}

/* ==================== P07 俱乐部主页（充足顶部安全留白 + 自适应高度） ==================== */
@Composable
fun ClubHomeScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "hero") {
            Box(modifier = Modifier.fillMaxWidth()) {
                AppImage(ImageKey.HERO_OFFICIAL, "俱乐部主页", modifier = Modifier.matchParentSize())
                Box(modifier = Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x700C101A), Color(0x9E0C101A), Color(0xE80C101A)))))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 12.dp, start = 16.dp, end = 16.dp, bottom = 22.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(IosRoundedShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), IosRoundedShape(999.dp))
                                    .clickable { onNavigate(AppRoutes.P06) }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(17.dp))
                                Text("切换俱乐部", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                    .clickable { store.showToast("已复制俱乐部主页链接", ToastTone.SUCCESS) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Share, "分享", tint = Color.White, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(store.clubProfile.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                        SoftTag("官方认证", bg = AppColors.Gold.copy(alpha = 0.28f), fg = AppColors.GoldSoft)
                    }
                    Text(
                        store.clubProfile.intro,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.84f),
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 14.dp)) {
                        Text("${store.clubProfile.score} 评分", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("${store.clubProfile.served} 服务单", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("${store.clubProfile.onlineCount} 在岗达人", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }

        item(key = "tabs") {
            Box(modifier = Modifier.fillMaxWidth().background(Color.White).padding(top = 4.dp)) {
                SlidingUnderlineTabs(
                    tabs = listOf("热门服务", "认证达人", "资质牌照"),
                    selectedTab = store.p07Tab,
                    onSelect = { store.p07Tab = it },
                    showBottomDivider = true
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        when (store.p07Tab) {
            "热门服务" -> items(store.services.filter { it.onSale }.take(5), key = { it.id }) { s ->
                SurfaceCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    padding = PaddingValues(12.dp),
                    onClick = {
                        store.currentProductId = s.id
                        store.p11BasePrice = s.price
                        onNavigate(AppRoutes.P11)
                    }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppImage(s.image, s.title, modifier = Modifier.size(66.dp).clip(IosRoundedShape(12.dp)))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.desc, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("¥${s.price.toYuan()}起", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                                CompactOrderButton("去下单", onClick = {
                                    store.currentProductId = s.id
                                    store.p11BasePrice = s.price
                                    onNavigate(AppRoutes.P11)
                                })
                            }
                        }
                    }
                }
            }
            "认证达人" -> items(store.talents, key = { it.id }) { t ->
                SurfaceCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    padding = PaddingValues(14.dp),
                    onClick = {
                        store.currentTalentId = t.id
                        onNavigate(AppRoutes.P18)
                    }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppImage(t.avatar, t.name, modifier = Modifier.size(52.dp).clip(CircleShape))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(t.name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                SoftTag(t.tier)
                            }
                            Spacer(Modifier.height(7.dp))
                            NaturalVoiceBar(
                                seconds = t.voiceSec,
                                playing = store.playingVoiceId == "p07-${t.id}",
                                onClick = { store.toggleVoice("p07-${t.id}") }
                            )
                        }
                        Text("¥${t.price.toYuan(false)}/局", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                    }
                }
            }
            else -> item(key = "lic") {
                SurfaceCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    onClick = { onNavigate(AppRoutes.P07_LIC) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Client3DIcon(Client3DIconType.SHIELD, 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("电子营业执照与分账核验公示", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("成都星阁互动电竞工作室 · 微信服务商直连分账", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                        }
                        SoftTag("查看 ›", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                    }
                }
            }
        }
    }
}

/* ==================== P07-LIC 电子营业执照公示（纯白权威证照卡） ==================== */
@Composable
fun ClubLicenseScreen(store: AppMockStore, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("资质与证照公示", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard(padding = PaddingValues(18.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 14.dp)
                ) {
                    Client3DIcon(Client3DIconType.SHIELD, 40.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("营业执照与分账核验通过", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            SoftTag("已核验", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                        }
                        Text("国家市场监管电子证照同步核验", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
                SettingRowItem("主体名称", trailingText = "成都星阁互动电竞工作室", trailingColor = AppColors.InkPrimary, showChevron = false)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("信用代码", trailingText = "92510100MA6C8X921E", trailingColor = AppColors.InkPrimary, showChevron = false)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("经营门店", trailingText = store.clubProfile.name, trailingColor = AppColors.InkPrimary, showChevron = false)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("结算通道", trailingText = "微信支付服务商直连分账", trailingColor = AppColors.InkPrimary, showChevron = false)
            }
            SurfaceCard {
                Text("平台交易合规保障", fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                SettingRowItem("实名签约主体核验", showChevron = false, trailingContent = { SoftTag("已认证", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("资金零归集直连分账", showChevron = false, trailingContent = { SoftTag("已开启", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("未开局全额原路退回", showChevron = false, trailingContent = { SoftTag("已承诺", bg = AppColors.TintBlue, fg = AppColors.VoiceBlue) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("最近年检核验日期", trailingText = "2026-04-01", showChevron = false)
            }
        }
    }
}

/* ==================== T1-OFF 官方直营体验空间 ==================== */
@Composable
fun OfficialExperienceScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "官方直营体验空间",
            largeTitle = true,
            trailing = {
                SoftTag("邀请码进店", bg = AppColors.Obsidian, fg = Color.White, modifier = Modifier.clickable { onNavigate(AppRoutes.P05) })
            }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "banner") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(IosRoundedShape(16.dp))
                        .clickable { onNavigate(AppRoutes.P05) }
                ) {
                    AppImage(ImageKey.HERO_OFFICIAL, "官方体验区", modifier = Modifier.fillMaxSize())
                    Box(modifier = Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xEB101219), Color(0x55101219)))))
                    Column(modifier = Modifier.align(Alignment.CenterStart).padding(18.dp)) {
                        Text("官方直营体验区", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("输入邀请码解锁私域认证俱乐部", fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            item(key = "icons") {
                SurfaceCard(padding = PaddingValues(vertical = 14.dp, horizontal = 8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(
                            Triple(Client3DIconType.PRICE, "价目表", AppRoutes.P09),
                            Triple(Client3DIconType.ORDER, "自助下单", AppRoutes.T2),
                            Triple(Client3DIconType.RANK, "排行榜", AppRoutes.P24),
                            Triple(Client3DIconType.PRESALE, "售前客服", AppRoutes.P22)
                        ).forEach { (ico, lbl, route) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f).clickable { onNavigate(route) }
                            ) {
                                Client3DIcon(ico, 44.dp)
                                Spacer(Modifier.height(6.dp))
                                Text(lbl, fontSize = 12.sp, color = AppColors.InkSecondary)
                            }
                        }
                    }
                }
            }
            item(key = "sec") {
                Text("体验示例服务", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            items(store.services.take(3), key = { it.id }) { s ->
                SurfaceCard(padding = PaddingValues(12.dp), onClick = {
                    store.currentProductId = s.id
                    onNavigate(AppRoutes.P11)
                }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppImage(s.image, s.title, modifier = Modifier.size(66.dp).clip(IosRoundedShape(12.dp)))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(s.desc, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("¥${s.price.toYuan()}起", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                                CompactOrderButton("去下单", onClick = {
                                    store.currentProductId = s.id
                                    onNavigate(AppRoutes.P11)
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}
