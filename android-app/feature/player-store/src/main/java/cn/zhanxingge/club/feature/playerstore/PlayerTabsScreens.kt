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
import cn.zhanxingge.club.core.designsystem.theme.AppColors

private fun Workspace.product(row: JsonElement) = open("product","商品详情",body("productId" to row.num("productId")))
private fun Workspace.talent(row: JsonElement) = open("player",row.str("name"),body("playerId" to row.num("playerId")))
private fun Workspace.personal(route: String, title: String) = member { open(route,title) }

@Composable
fun Workspace.Store() {
    when (page.route) {
        "home" -> Home()
        "catalog" -> Catalog()
        "sheet" -> Load(STORE+"price-sheet") { list ->
            Rows(list.rows()) { v -> Panel({ product(v) }) {
                Heading(v.str("title")); Text(v.str("name")+"  "+v.num("priceCents").yuan()+"/"+v.str("unit"))
            } }
        }
        "news" -> Load(STORE+"announcements") { list -> Rows(list.rows()) { Article(it) } }
        "article" -> Load(STORE+"announcements/"+args.num("announcementId")) {
            Panel { Heading(it.str("title")); Note(it.str("publishedAt")); Text(it.str("body")) }
        }
        "talent" -> Talents()
        "player" -> Player()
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
private fun Workspace.Article(v: JsonObject) {
    Panel({ open("article","公告详情",v) }) {
        Text(v.str("title"),fontWeight = FontWeight.SemiBold)
        Note(v.str("summary"))
    }
}

@Composable
private fun Workspace.Home() {
    Load(STORE+"home") { data ->
        val shop = data.child("club")
        Heading(shop.str("clubName"))
        Note(shop.str("notice"))
        val banners = data.rows("banners")
        if (banners.isNotEmpty()) {
            val pager = androidx.compose.foundation.pager.rememberPagerState { banners.size }
            LaunchedEffect(banners) {
                if (banners.size > 1) while (isActive) {
                    delay(5500)
                    if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % banners.size)
                }
            }
            androidx.compose.foundation.pager.HorizontalPager(pager,pageSpacing = 10.dp) { i ->
                val v = banners[i]
                Box(Modifier.fillMaxWidth().height(158.dp).clickable { product(v) }) {
                    Photo(v.str("imageUrl"),v.str("title"),Modifier.fillMaxSize())
                    Text(v.str("title"),Modifier.align(Alignment.BottomStart).padding(16.dp),
                        color = Color.White,fontSize = 21.sp,fontWeight = FontWeight.Bold)
                }
            }
        }
        Panel {
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceAround) {
                val links = listOf(Triple("sheet","价目表",Client3DIconType.PRICE),Triple("orders","订单",Client3DIconType.ORDER),
                    Triple("board","榜单",Client3DIconType.RANK),Triple("cart","购物车",Client3DIconType.CART),
                    Triple("news","公告",Client3DIconType.BELL))
                links.forEach { (route,title,icon) ->
                    Column(Modifier.clickable {
                        if (route == "orders" || route == "cart") personal(route,title) else open(route,title)
                    }.padding(vertical = 5.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                        Client3DIcon(icon)
                        Text(title,fontSize = 12.sp)
                    }
                }
            }
        }
        data.rows("announcements").firstOrNull()?.let { Article(it) }
        Actions {
            data.rows("categories").forEach { c ->
                Link(c.str("name")) { open("catalog",c.str("name"),c) }
            }
        }
        Products(data.rows("products"))
    }
}

@Composable
private fun Workspace.Catalog() {
    var query by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("RECOMMEND") }
    var category by remember { mutableLongStateOf(args.num("categoryId")) }
    var index by remember { mutableIntStateOf(1) }
    Field("搜索商品或游戏",query) { query = it }
    Actions {
        Action("搜索") { search = query; index = 1; refresh() }
        Link("销量") { sort = "SALES"; index = 1 }
        Link(if (sort == "PRICE_ASC") "价格 ↑" else "价格 ↓") {
            sort = if (sort == "PRICE_ASC") "PRICE_DESC" else "PRICE_ASC"; index = 1
        }
        Link("最新") { sort = "NEWEST"; index = 1 }
    }
    Load(STORE+"categories") { list ->
        Actions {
            Link("全部") { category = 0; index = 1 }
            list.rows().forEach { v ->
                FilterChip(category == v.num("categoryId"), { category = v.num("categoryId"); index = 1 },{ Text(v.str("name")) })
            }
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
    Rows(rows) { row ->
        Panel({ product(row) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Photo(row.str("imageUrl"),row.str("title"),Modifier.size(92.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.str("title"),fontWeight = FontWeight.Bold,fontSize = 17.sp)
                    Note(row.str("game")+" · "+row.str("platform")+" · 已售 "+row.num("salesCount"))
                    Text(row.num("priceCents").yuan()+" 起",color = AppColors.Crimson,fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun Workspace.Talents() {
    var keyword by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var idle by remember { mutableStateOf(false) }
    Field("搜索达人",keyword) { keyword = it }
    Actions {
        Action("搜索") { query = keyword }
        FilterChip(idle,{ idle = !idle },{ Text("仅空闲") })
        Link("排行榜") { open("board","排行榜") }
    }
    val filter = if (idle) "&status=IDLE" else ""
    Load(STORE+"players?keyword="+Uri.encode(query)+filter) { result ->
        Rows(result.rows()) { v ->
            Panel({ talent(v) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Photo(v.str("avatarUrl"),v.str("name"))
                    Column {
                        Heading(v.str("name")+" · "+v.str("status").status())
                        Note(v.str("game")+" · "+v.str("specialty"))
                        Text(v.num("priceCents").yuan()+" 起")
                    }
                }
                Voice(v.str("voiceUrl"))
            }
        }
    }
}

@Composable
private fun Workspace.Player() {
    val id = args.num("playerId")
    Load(STORE+"players/$id") { v ->
        Panel {
            Photo(v.str("avatarUrl"),v.str("name"),Modifier.size(112.dp))
            Heading(v.str("name")+" · "+v.str("game"))
            Note(v.str("specialty")+"  "+v.str("bio"))
            Note("评分 "+v.str("rating")+" · 已服务 "+v.num("orderCount")+" 单")
            Voice(v.str("voiceUrl"))
            Actions {
                Link("收藏") { member { send(API+"favorites/$id",method = "PUT") { show("已收藏") } } }
                Link("私聊") { member { direct(body("playerId" to id),v.str("name")) } }
            }
        }
        Heading("指定下单")
        Load(STORE+"products?game="+Uri.encode(v.str("game"))) { result ->
            Rows(result.rows("items")) { p ->
                Panel({ open("product",p.str("title"),body("productId" to p.num("productId"),"playerId" to id)) }) {
                    Text(p.str("title")+" · "+p.num("priceCents").yuan()+" 起")
                }
            }
        }
        Heading("评价")
        Rows(v.rows("reviews")) { review -> Panel { Text("★".repeat(review.num("stars").toInt())+" "+review.str("body")) } }
    }
}

@Composable
private fun Workspace.Rankings() {
    var board by remember { mutableStateOf("PLAYER") }
    var period by remember { mutableStateOf("ALL") }
    var praise by remember { mutableStateOf(false) }
    Actions {
        Link("老板榜") { board = "BOSS"; praise = false }
        Link("达人接单榜") { board = "PLAYER"; praise = false }
        Link("好评榜") { board = "PLAYER"; praise = true }
    }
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
            Panel(if (board == "PLAYER") ({ talent(row) }) else null) {
                Row {
                    Text(row.num("positionNo").toString()+"   "+row.str("name"),Modifier.weight(1f))
                    Text(if (board == "BOSS") row.num("score").yuan() else row.str("score"))
                }
            }
        }
    }
}

@Composable
private fun Workspace.Mine() {
    if (api.signedIn) {
        Load(API+"profile") { profile ->
            Panel({ open("profile","个人资料") }) {
                Photo(profile.str("avatarUrl"),profile.str("nickname"))
                Heading(profile.str("nickname"))
                Note("ID "+profile.str("bossShortId")+" · "+profile.str("memberLevel")+" · "+profile.num("points")+" 积分")
            }
        }
    } else Action("登录") { open("login","登录") }
    Panel {
        mapOf("orders" to "我的订单","cart" to "购物车","favorites" to "收藏达人","cards" to "游戏名片",
            "push" to "推送偏好","clubs" to "俱乐部与工作台").forEach { (route,title) ->
            Link(title) { personal(route,title) }
        }
    }
    if (api.signedIn) Confirm("退出登录","确认退出当前账号？") { enter("") }
}
