package cn.zhanxingge.club.feature.pushsettings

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

@Composable
fun Workspace.Settings() {
    when (page.route) {
        "profile" -> Load(API+"profile") { p ->
            var nickname by remember(p) { mutableStateOf(p.str("nickname")) }
            var stealth by remember(p) { mutableStateOf(p.flag("wealthStealth")) }
            var media by remember { mutableStateOf<Long?>(null) }
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Photo(p.str("avatarUrl"),p.str("nickname"))
                    Column(Modifier.weight(1f)) {
                        Heading(p.str("nickname"))
                        if (p.flag("prettyId")) PrettyIdBadge(p.str("bossShortId"))
                        else AccountIdBadge("ID "+p.str("bossShortId"))
                    }
                }
                Upload(if (media == null) "更换头像" else "已上传，保存后生效",avatar = true) { media = it }
                Field("店内昵称",nickname) { nickname = it }
                Toggle("隐藏老板榜身份",stealth) { stealth = it }
                Action("保存",!busy && nickname.isNotBlank()) {
                    send(API+"profile",body("nickname" to nickname,"wealthStealth" to stealth,"avatarMediaId" to media),"PUT") { back() }
                }
            }
        }
        "cards" -> {
            var game by remember { mutableStateOf("") }
            var name by remember { mutableStateOf("") }
            var tier by remember { mutableStateOf("") }
            Panel {
                Field("游戏",game) { game = it }
                Field("昵称",name) { name = it }
                Field("段位",tier) { tier = it }
                Action("保存名片",listOf(game,name,tier).none { it.isBlank() }) {
                    send(API+"game-cards",body("game" to game,"nickname" to name,"tier" to tier),"PUT") {
                        game = ""; name = ""; tier = ""; refresh()
                    }
                }
            }
            Load(API+"game-cards") { list ->
                Rows(list.rows()) { c ->
                    Panel {
                        Heading(c.str("game"))
                        Note(c.str("nickname")+" · "+c.str("tier"))
                        Actions {
                            Link("编辑") { game = c.str("game"); name = c.str("nickname"); tier = c.str("tier") }
                            Confirm("删除","删除游戏名片？") { send(API+"game-cards?game="+Uri.encode(c.str("game")),method = "DELETE") }
                        }
                    }
                }
            }
        }
        "push" -> Push()
    }
}

@Composable
private fun Workspace.Push() {
    val path = api.root+"push-preferences"
    Load(path) { p ->
        var enabled by remember(p) { mutableStateOf(p.flag("enabled")) }
        var dnd by remember(p) { mutableStateOf(p.flag("dnd")) }
        var start by remember(p) { mutableStateOf(p.str("start")) }
        var end by remember(p) { mutableStateOf(p.str("end")) }
        var voice by remember(p) { mutableStateOf(p.flag("voice")) }
        var critical by remember(p) { mutableStateOf(p.flag("critical")) }
        var games by remember(p) { mutableStateOf(p.jsonObject.getValue("games").jsonArray.joinToString(",") { it.jsonPrimitive.content }) }
        var min by remember(p) { mutableStateOf(p.num("minCents").yuan().removePrefix("¥")) }
        var categories by remember(p) { mutableStateOf(p.child("categories")) }
        Panel {
            Toggle("允许推送",enabled) { enabled = it }
            Toggle("免打扰",dnd) { dnd = it }
            if (dnd) {
                Field("开始 HH:mm",start) { start = it }
                Field("结束 HH:mm",end) { end = it }
            }
            when (api.mode) {
                Mode.BOOSTER_MODE -> {
                    Toggle("语音听单",voice) { voice = it }
                    Field("游戏，逗号分隔",games) { games = it }
                    Field("最低金额（元）",min) { min = it }
                }
                Mode.MERCHANT_MODE -> Toggle("下班接收紧急提醒",critical) { critical = it }
                else -> Unit
            }
            mapOf("ORDER" to "订单","CHAT" to "私聊","REFUND" to "退款").forEach { (group,title) ->
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Client3DIcon(when (group) {
                        "CHAT" -> Client3DIconType.TAB_MSG
                        "ORDER" -> Client3DIconType.ORDER
                        else -> Client3DIconType.AFTERSALE
                    },22.dp)
                    Heading(title)
                }
                Actions {
                    mapOf("VOICE_TTS" to "播报","SOUND_VIBRATE" to "响铃","SILENT_BANNER" to "静默","OFF" to "关闭").forEach { (id,name) ->
                        FilterChip(categories.str(group) == id,{ categories = JsonObject(categories + body(group to id)) },{ Text(name) })
                    }
                }
            }
            Action("保存",!busy && min.cents() != null) {
                val list = JsonArray(games.split(',', '，').map { it.trim() }.filter { it.isNotBlank() }.map { JsonPrimitive(it) })
                send(path,body("enabled" to enabled,"start" to start,"end" to end,"dnd" to dnd,"voice" to voice,
                    "minCents" to min.cents(),"critical" to critical,"games" to list,"categories" to categories),"PUT") { back() }
            }
        }
    }
}
