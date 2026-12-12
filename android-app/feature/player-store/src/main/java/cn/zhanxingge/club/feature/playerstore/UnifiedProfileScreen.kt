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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import cn.zhanxingge.club.core.designsystem.theme.*

@Composable
internal fun Identity(v: JsonElement) {
    val id = v.str("bossShortId")
    if (v.flag("prettyId")) PrettyIdBadge(id) else AccountIdBadge("ID  "+id)
}

@Composable
internal fun Workspace.MembershipLink(v: JsonElement) {
    val tiers = v.membership()
    val level = v.num("level").toInt()
    val openVip: () -> Unit = { open("vip","贵族权益") }
    if (level > 0) NobleVipBannerCard(level,v.num("points"),tiers,onClick = openVip)
    else SettingRowItem(v.str("memberLevel"),trailingText = "贵族权益",leading = {
        Client3DIcon(Client3DIconType.CROWN,24.dp)
    },onClick = openVip)
}

@Composable
fun Workspace.UnifiedProfileScreen() {
    val talent = page.route == "player"
    val id = args.num("playerId")
    val scroll = rememberScrollState()
    val sheet = IosRoundedShape(topStart = 24.dp,topEnd = 24.dp)
    Load(if (talent) STORE+"players/$id" else API+"profile") { v ->
        val name = v.str(if (talent) "name" else "nickname")
        val level = v.num("level").toInt()
        val avatar = v.str("avatarUrl")
        Box(Modifier.fillMaxSize().background(Color.White)) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(256.dp).parallaxHeader({ scroll.value.toFloat() },0.45f)
                    .background(Brush.linearGradient(listOf(Color(0xFF1B2942),Color(0xFF417F93))))) {
                    Photo(avatar,name,Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        listOf(Color(0x660A0D14),Color(0x240A0D14),Color(0x880A0D14)))))
                }
                Column(Modifier.fillMaxWidth().offset(y = (-28).dp).clip(sheet).background(Color.White)
                    .padding(18.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Photo(avatar,name,Modifier.size(74.dp).clip(CircleShape))
                        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(name,Modifier.weight(1f,false),fontWeight = FontWeight.Black,fontSize = 22.sp)
                                if (talent) TwitterBlueVerifiedBadge(18.dp)
                            }
                            Identity(v)
                        }
                        if (level > 0) NobleCrestEmblem(level, size = 46.dp,animated = true)
                    }
                    if (talent) TalentDetails(v,id) else {
                        if (level > 0) NobleInlineRibbonBadge(level,v.str("memberLevel"))
                        MembershipLink(v)
                        SettingRowItem("编辑资料",leading = { Client3DIcon(Client3DIconType.SETTINGS,22.dp) }) {
                            open("profile","个人资料")
                        }
                        SettingRowItem("游戏名片",leading = { Client3DIcon(Client3DIconType.GAME_CARD,22.dp) }) {
                            open("cards","游戏名片")
                        }
                        Load(API+"game-cards") { list ->
                            list.rows().forEach { card ->
                                Panel { Heading(card.str("game")); Note(card.str("nickname")+"  ·  "+card.str("tier")) }
                            }
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.TopStart).padding(14.dp).size(40.dp).clip(CircleShape)
                .background(Color.White).clickable { back() },contentAlignment = Alignment.Center) {
                Text("‹",fontSize = 25.sp)
            }
        }
    }
}

@Composable
private fun Workspace.TalentDetails(v: JsonElement, id: Long) {
    if (v.str("title").isNotBlank()) TalentTitleCrestBadge(v.str("specialty"),v.str("title"))
    Note(v.str("bio"))
    Voice(v.str("voiceUrl"),v.num("voiceSec").toInt())
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("服务" to v.num("orderCount").toString(),"评分" to v.str("rating"),"状态" to v.str("status").status()).forEach { (title,value) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Heading(value); Note(title) }
        }
    }
    Actions {
        Action("私聊") { member { direct(body("playerId" to id),v.str("name")) } }
        Link("收藏") { member { send(API+"favorites/$id",method = "PUT") { show("已收藏") } } }
    }
    var tab by remember { mutableStateOf("指定服务") }
    SlidingUnderlineTabs(listOf("指定服务","评价"),tab,{ tab = it })
    if (tab == "指定服务") {
        val rate = v.num("designationBps")
        if (rate > 0) Note("指定加价 "+java.math.BigDecimal.valueOf(rate,2).toPlainString()+"% · 以下为基础单价")
        Load(STORE+"products?game="+Uri.encode(v.str("game"))) { result ->
            Rows(result.rows("items")) { p ->
                Panel({ open("product",p.str("title"),body("productId" to p.num("productId"),"playerId" to id,
                    "playerName" to v.str("name"),"bps" to rate)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Photo(p.str("imageUrl"),p.str("title"),Modifier.size(64.dp))
                        Column(Modifier.weight(1f)) { Heading(p.str("title")); Price(p.num("priceCents").yuan()+" 起") }
                        Text("›",fontSize = 24.sp)
                    }
                }
            }
        }
    } else Rows(v.rows("reviews")) { review ->
        Panel { Text("★".repeat(review.num("stars").toInt()),color = Color(0xFFD3983F)); Text(review.str("body")) }
    }
}
