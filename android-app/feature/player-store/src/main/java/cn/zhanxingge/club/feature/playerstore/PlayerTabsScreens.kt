package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*

import android.net.Uri
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.TextOverflow
import cn.zhanxingge.club.core.designsystem.theme.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors

private fun Workspace.product(row: JsonElement) = open("product","商品详情",body("productId" to row.num("productId")))
private fun Workspace.talent(row: JsonElement) = open("player",row.str("name"),body("playerId" to row.num("playerId")))
private fun Workspace.personal(route: String, title: String) = member { open(route,title) }

@Composable
fun Workspace.Store() {
    when (page.route) {
        "home" -> Home()
        "catalog","search" -> Catalog()
        "vip" -> VipPrivilegesScreen()
        "profileView","player" -> UnifiedProfileScreen()
        "settings" -> SettingsMenu()
        "sheet" -> Load(STORE+"price-sheet") { list ->
            list.rows().groupBy { it.num("productId") }.values.forEach { group ->
                Panel({ product(group.first()) }) {
                    Heading(group.first().str("title"))
                    group.forEach { sku ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(sku.str("name"), Modifier.weight(1f))
                            Price(sku.num("priceCents").yuan()+"/"+sku.str("unit"))
                        }
                    }
                }
            }
        }
        "news" -> Load(STORE+"announcements") { list -> Rows(list.rows()) { Article(it) } }
        "article" -> Load(STORE+"announcements/"+args.num("announcementId")) {
            Text(it.str("title"), fontSize = 24.sp, fontWeight = FontWeight.Black, lineHeight = 34.sp)
            Note(it.str("publishedAt").replace("T"," ").take(16))
            if (it.str("highlight").isNotBlank()) SurfaceCard(accentTint = Color(0xFF009986)) {
                Text(it.str("highlight"),color = Color(0xFF08786B),lineHeight = 24.sp)
            }
            it.jsonObject["paragraphs"]?.jsonArray?.forEach { line ->
                Text(line.jsonPrimitive.content, fontSize = 16.sp, lineHeight = 28.sp)
            }
        }
        "talent" -> Talents()
        "board" -> Rankings()
        "favorites" -> Load(API+"favorites") { list ->
            Rows(list.rows()) { v -> Panel({ talent(v) }) {
                Photo(v.str("avatarUrl"),v.str("name"))
                Heading(v.str("name")+" · "+v.str("game"))
                Link("取消收藏") { send(API+"favorites/"+v.num("playerId"),method = "DELETE") }
            } }
        }
        "mine" -> Mine()
        "chat","messages" -> Chat()
        else -> Trade()
    }
}

@Composable
internal fun Price(value: String) {
    Text(value,fontSize = 16.sp,fontWeight = FontWeight.Bold,color = AppColors.Crimson)
}

@Composable
private fun Workspace.Article(v: JsonObject) {
    SurfaceCard(accentTint = AppColors.FocusBlue, onClick = { open("article","公告详情",v) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Client3DIcon(Client3DIconType.MSG_NOTICE,20.dp)
            Text(v.str("title"),Modifier.weight(1f),fontSize = 16.sp,lineHeight = 23.sp,fontWeight = FontWeight.Bold)
            if (v.flag("pinned")) SoftTag("置顶")
        }
        Spacer(Modifier.height(6.dp))
        Text(v.str("summary"),color = AppColors.InkSecondary,fontSize = 14.sp,lineHeight = 22.sp)
        Note(v.str("publishedAt").replace("T"," ").take(16))
    }
}

@Composable
private fun Workspace.Poster(banners: List<JsonObject>) {
    if (banners.isEmpty()) return
    val bannerVirtualCount = if (banners.size == 1) 1 else Int.MAX_VALUE
    val bannerStartPage = remember(banners.size) { (bannerVirtualCount / 2 / banners.size) * banners.size }
    val bannerPagerState = rememberPagerState(initialPage = bannerStartPage, pageCount = { bannerVirtualCount })
    val isBannerDragged by bannerPagerState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(bannerPagerState, isBannerDragged, banners.size) {
        if (isBannerDragged || banners.size <= 1) return@LaunchedEffect
        while (currentCoroutineContext().isActive) {
            delay(4000)
            if (!bannerPagerState.isScrollInProgress) {
                try {
                    val target = (bannerPagerState.currentPage + 1).coerceAtMost(bannerVirtualCount - 1)
                    bannerPagerState.animateScrollToPage(
                        page = target,
                        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
                    )
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw e
                }
            }
        }
    }
    HorizontalPager(bannerPagerState,modifier = Modifier.fillMaxWidth().aspectRatio(2.35f)
        .clip(IosRoundedShape(18.dp)),pageSpacing = 8.dp) { page ->
        val v = banners[page % banners.size]
        Photo(v.str("imageUrl"),v.str("title"),Modifier.fillMaxSize().pagerParallax(bannerPagerState,page)
            .clickable { product(v) })
    }
    if (banners.size > 1) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.Center) {
        repeat(banners.size) { i ->
            val active = bannerPagerState.currentPage % banners.size == i
            Box(Modifier.padding(horizontal = 2.dp).size(if (active) 14.dp else 4.dp,4.dp)
                .background(if (active) AppColors.InkPrimary else AppColors.DividerSubtle,IosShapes.Pill))
        }
    }
}

@Composable
private fun Workspace.Home() {
    Load(STORE+"home") { data ->
        val shop = data.child("club")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(shop.str("clubName"),fontWeight = FontWeight.Black,fontSize = 21.sp)
                Note(shop.str("notice"))
            }
            Link(if (api.signedIn) "切换俱乐部" else "登录") { personal("clubs","俱乐部与身份") }
        }
        Poster(data.rows("banners"))
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceAround) {
            val links = listOf(Triple("sheet","价目表",Client3DIconType.PRICE),Triple("catalog","自助下单",Client3DIconType.ORDER),
                Triple("board","排行榜",Client3DIconType.RANK),Triple("chat","在线咨询",Client3DIconType.PRESALE),
                Triple("orders","售后订单",Client3DIconType.AFTERSALE))
            links.forEach { (route,title,icon) ->
                Column(Modifier.weight(1f).tactileClickable(showHighlight = false) {
                    if (route == "orders" || route == "chat") personal(route,title) else open(route,title)
                }.padding(vertical = 6.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                    Client3DIcon(icon,28.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(title,fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        data.rows("announcements").firstOrNull()?.let { Article(it) }
        val products = data.rows("products")
        val hot = products.filter { it.flag("hot") }
        if (hot.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("爆火单",fontSize = 16.sp,fontWeight = FontWeight.ExtraBold)
                Client3DIcon(Client3DIconType.FIRE,16.dp)
                Spacer(Modifier.weight(1f))
                Link("全部 ›") { open("catalog","分类") }
            }
            hot.take(3).forEach { v ->
                Row(Modifier.fillMaxWidth().tactileClickable { product(v) },verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Photo(v.str("imageUrl"),v.str("title"),Modifier.size(56.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.str("title"),fontWeight = FontWeight.Bold)
                        Note("已售 "+v.num("salesCount")+" 单")
                        Price(v.num("priceCents").yuan())
                    }
                    CompactOrderButton(onClick = { product(v) })
                }
            }
        }
        var category by remember { mutableLongStateOf(0) }
        Categories(data.rows("categories"),category) { category = it }
        Products(products.filter { category == 0L || it.num("categoryId") == category })
    }
}

@Composable
private fun Categories(items: List<JsonObject>, category: Long, select: (Long) -> Unit) {
    val tabs = listOf("全部") + items.map { it.str("name") }
    SlidingUnderlineTabs(tabs,items.firstOrNull { it.num("categoryId") == category }?.str("name") ?: tabs.first(),{
        select(if (it == tabs.first()) 0L else items[tabs.indexOf(it)-1].num("categoryId"))
    })
}

@Composable
private fun Workspace.Catalog() {
    var query by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("RECOMMEND") }
    var category by remember { mutableLongStateOf(args.num("categoryId")) }
    var index by remember { mutableIntStateOf(1) }
    SearchPillField(query,{ query = it.take(100) },"搜索商品或游戏") {
        Link("搜索") { search = query.trim(); index = 1 }
    }
    if (page.route != "search") Load(STORE+"banners") { Poster(it.rows()) }
    Load(STORE+"categories") { list ->
        Categories(list.rows(),category) { category = it; index = 1 }
    }
    val sorts = mapOf("推荐" to "RECOMMEND","销量" to "SALES","价格 ↑" to "PRICE_ASC","价格 ↓" to "PRICE_DESC","最新" to "NEWEST")
    Actions {
        sorts.forEach { (label,id) ->
            Text(label,Modifier.clickable { sort = id; index = 1 }.padding(7.dp),fontSize = 13.sp,
                color = if (sort == id) AppColors.InkPrimary else AppColors.InkMuted,
                fontWeight = if (sort == id) FontWeight.Bold else FontWeight.Normal)
        }
    }
    val filter = if (category == 0L) "" else "&categoryId=$category"
    Load(STORE+"products?page=$index&sort=$sort&keyword="+Uri.encode(search)+filter) { result ->
        val rows = result.rows("items")
        Products(rows)
        Actions {
            if (index > 1) Link("上一页") { index-- }
            if (rows.size == 20) Link("下一页") { index++ }
        }
    }
}

@Composable
private fun Workspace.Products(rows: List<JsonObject>) {
    var grid by remember { mutableStateOf(true) }
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Heading(if (page.route == "home") "精选服务" else "服务列表")
        Spacer(Modifier.weight(1f))
        GridListMorphToggle(grid,{ grid = it })
    }
    if (rows.isEmpty()) Note("暂无商品")
    val items = remember(rows) { rows.map { row ->
        MorphStageItem(row.str("productId"),row.str("title"),row.str("game")+" · 已售 "+row.num("salesCount"),
            row.num("priceCents").yuan()+" 起",imageUrl = row.str("imageUrl"))
    } }
    GridToListMorphStage(items,grid,{ item -> rows.find { it.str("productId") == item.id }?.let { product(it) } },
        onSwipeToggle = { grid = it })
}

@Composable
private fun Workspace.Talents() {
    var keyword by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("全部") }
    SearchPillField(keyword,{ keyword = it.take(100) },"搜索达人、游戏或专长") {
        Link("搜索") { query = keyword.trim() }
    }
    val filters = mapOf("全部" to "", "空闲" to "IDLE", "服务中" to "BUSY", "休息中" to "OFF_DUTY")
    SlidingUnderlineTabs(filters.keys.toList(),status,{ status = it })
    val filter = filters.getValue(status).let { if (it.isEmpty()) "" else "&status=$it" }
    Load(STORE+"players?keyword="+Uri.encode(query)+filter) { result ->
        Rows(result.rows()) { v -> TalentFeedRow(v) }
    }
}

@Composable
private fun Workspace.TalentFeedRow(v: JsonObject) {
    val isDark = AppColors.darkMode
    val onAssign: () -> Unit = { open("player",v.str("name"),body("playerId" to v.num("playerId"),"assign" to true)) }
    Row(Modifier.fillMaxWidth().tactileClickable { talent(v) }.padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Photo(v.str("avatarUrl"),v.str("name"),Modifier.size(96.dp))
        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(v.str("name"),Modifier.weight(1f,false),fontSize = 16.sp,fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
                TwitterBlueVerifiedBadge()
                Note(v.str("status").status())
            }
            Note(v.str("game")+"  ·  "+v.str("title")+"  ·  "+v.str("rating")+" 分")
            Voice(v.str("voiceUrl"),v.num("voiceSec").toInt())
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Price(v.num("priceCents").yuan()+" 起") }
                Box(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .widthIn(min = 58.dp)
                        .background(
                            if (isDark) Brush.horizontalGradient(listOf(Color(0xFFE5C07B), Color(0xFFD4A44D)))
                            else Brush.horizontalGradient(listOf(Color(0xFF232734), Color(0xFF11141C))),
                            IosShapes.Pill
                        )
                        .tactileClickable(shape = IosShapes.Pill, showHighlight = false, onClick = onAssign)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "去指定",
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) AppColors.ObsidianOnDark else Color(0xFFF7E4B8),
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
    HorizontalDivider(thickness = .5.dp,color = AppColors.DividerSubtle)
}

@Composable
private fun Workspace.Rankings() {
    var board by remember { mutableStateOf(if (args.flag("boss")) "BOSS" else "PLAYER") }
    var period by remember { mutableStateOf("ALL") }
    var praise by remember { mutableStateOf(false) }
    val tabs = listOf("老板榜","达人接单榜","好评榜")
    SlidingUnderlineTabs(tabs, if (board == "BOSS") tabs[0] else if (praise) tabs[2] else tabs[1], {
        board = if (it == tabs.first()) "BOSS" else "PLAYER"
        praise = it == tabs.last()
    })
    Actions {
        mapOf("DAY" to "日","WEEK" to "周","MONTH" to "月","ALL" to "总").forEach { (id,title) ->
            FilterChip(period == id,{ period = id },{ Text(title+"榜") })
        }
    }
    val metric = if (praise) "RATING_POPULARITY" else "ORDERS_HEAT"
    Load(STORE+"rankings?type=$board&period=$period&subType=$metric") { result ->
        val me = result.child("me")
        if (me.isNotEmpty()) Note("我的排名 "+me.num("positionNo"))
        Rows(result.rows("items")) { row ->
            val rank = row.num("positionNo")
            val tint = when (rank) { 1L -> Color(0xFFCC873C); 2L -> Color(0xFF6685A1); 3L -> Color(0xFFB26651); else -> AppColors.InkMuted }
            SurfaceCard(accentTint = tint, onClick = if (board == "PLAYER") ({ talent(row) }) else null) {
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (rank == 1L) Client3DIcon(Client3DIconType.CROWN,22.dp)
                    Text(rank.toString().padStart(2,'0'),fontSize = 20.sp,fontWeight = FontWeight.Black,color = tint)
                    Text(row.str("name"),Modifier.weight(1f),fontWeight = FontWeight.Bold)
                    Text(if (board == "BOSS") row.num("score").yuan() else row.str("score") + if (praise) " 好评" else " 单",color = tint)
                }
            }
        }
    }
}

@Composable
private fun Workspace.Mine() {
    if (api.signedIn) Load(API+"profile") { profile ->
        Row(Modifier.fillMaxWidth().tactileClickable { open("profileView","个人主页") }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Photo(profile.str("avatarUrl"),profile.str("nickname"),Modifier.size(76.dp).clip(androidx.compose.foundation.shape.CircleShape))
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(profile.str("nickname"),fontWeight = FontWeight.Black,fontSize = 22.sp)
                Identity(profile)
            }
            Text("›",fontSize = 24.sp,color = AppColors.InkMuted)
        }
        MembershipLink(profile)
    } else PrimaryButton("登录",{ open("login","登录") },Modifier.fillMaxWidth(),pill = true)
    SettingRowItem("我的订单",trailingText = "全部") { personal("orders","我的订单") }
    Row(Modifier.fillMaxWidth()) {
        val statuses = listOf("WAIT_PAY" to Client3DIconType.ORD_PAY,"SERVING" to Client3DIconType.ORD_RUN,
            "WAIT_CONFIRM" to Client3DIconType.ORD_CHECK,"COMPLETED" to Client3DIconType.ORD_RATE,"REFUNDED" to Client3DIconType.ORD_REFUND)
        statuses.forEach { (id,icon) ->
            Column(Modifier.weight(1f).clickable { member { open("orders","我的订单",body("filter" to id)) } },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Client3DIcon(icon,26.dp)
                Text(id.status(),fontSize = 12.sp,modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
    HorizontalDivider(thickness = .5.dp,color = AppColors.DividerSubtle)
    val menu = listOf(Triple("cart","购物车",Client3DIconType.CART),Triple("favorites","收藏达人",Client3DIconType.FAV),
        Triple("cards","游戏名片",Client3DIconType.GAME_CARD),Triple("clubs","俱乐部与工作台",Client3DIconType.CLUB),
        Triple("settings","设置",Client3DIconType.SETTINGS))
    Column { menu.forEach { (route,title,icon) ->
        SettingRowItem(title,leading = { Client3DIcon(icon,22.dp) }) { personal(route,title) }
    } }
}

@Composable
private fun Workspace.SettingsMenu() {
    SettingRowItem("个人资料",leading = { Client3DIcon(Client3DIconType.TAB_ME,22.dp) }) { open("profile","个人资料") }
    SettingRowItem("推送偏好",leading = { Client3DIcon(Client3DIconType.BELL,22.dp) }) { open("push","推送偏好") }
    SettingRowItem("游戏名片",leading = { Client3DIcon(Client3DIconType.GAME_CARD,22.dp) }) { open("cards","游戏名片") }
    HorizontalDivider(thickness = .5.dp,color = AppColors.DividerSubtle)
    Confirm("退出登录","确认退出当前账号？") { enter("") }
}
