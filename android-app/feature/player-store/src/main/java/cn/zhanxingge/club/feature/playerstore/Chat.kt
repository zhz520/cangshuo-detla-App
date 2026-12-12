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

import java.util.UUID

internal fun Workspace.direct(data: JsonObject, name: String) {
    send(API+"conversations",data) { open("messages",name,it.jsonObject) }
}

@Composable
fun Workspace.Chat() {
    val path = API+"conversations"
    val cid = args.num("conversationId")
    LaunchedEffect(api,cid) {
        while (isActive) {
            api.messages().collect { if (cid == 0L || it == cid) refresh() }
            delay(4000)
            refresh()
        }
    }
    if (page.route == "chat") {
        var id by remember { mutableStateOf("") }
        SettingRowItem("公告箱",leading = { Client3DIcon(Client3DIconType.MSG_NOTICE,28.dp) }) { open("news","公告箱") }
        Panel {
            Field("对方短 ID",id) { id = it.filter(Char::isDigit).take(8) }
            Action("发起会话",id.length in 7..8) { direct(body("bossShortId" to id),id) }
        }
        Load(path) { list ->
            Rows(list.rows()) { v ->
                SettingRowItem(v.str("name"),subtitle = v.str("lastAt").replace("T"," ").take(16),
                    leading = { Client3DIcon(Client3DIconType.TAB_MSG,30.dp) }) { open("messages",v.str("name"),v) }
            }
        }
        return
    }
    var draft by remember { mutableStateOf("") }
    var media by remember { mutableStateOf<Long?>(null) }
    var messageKey by remember(draft,media) { mutableStateOf(UUID.randomUUID().toString()) }
    var items by remember { mutableStateOf(listOf<JsonObject>()) }
    val messages = "$path/$cid/messages"
    LaunchedEffect(revision) {
        try {
            do {
                val after = items.lastOrNull()?.num("messageId") ?: 0L
                val chunk = api.get("$messages?after=$after").rows()
                items = items + chunk
            } while (chunk.size == 100)
        } catch (e: Exception) { failure(e) }
    }
    Panel {
        Field("消息",draft) { draft = it }
        Actions {
            Upload(if (media == null) "图片 / WAV" else "更换附件",allowVoice = true) { media = it }
            if (media != null) Link("移除") { media = null }
            Action("发送",!busy && (draft.isNotBlank() || media != null)) {
                send(messages,body("body" to draft.takeIf { it.isNotBlank() },"mediaId" to media,
                    "clientMessageId" to messageKey)) {
                    draft = ""; media = null; messageKey = UUID.randomUUID().toString(); refresh()
                }
            }
        }
    }
    Rows(items.asReversed()) { v ->
        val mine = v.flag("mine")
        Column(Modifier.fillMaxWidth(),horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Note((if (mine) "我" else page.title)+" · "+v.str("sentAt").replace("T"," ").take(16))
            Surface(shape = RoundedCornerShape(18.dp,18.dp,if (mine) 4.dp else 18.dp,if (mine) 18.dp else 4.dp),
                color = if (mine) Color(0xFFDCF8F2) else Color(0xFFF3F6FA)) {
                Column(Modifier.widthIn(max = 272.dp).padding(13.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (v.str("body").isNotBlank()) Text(v.str("body"),lineHeight = 22.sp)
                    if (v.str("mime").startsWith("audio")) Voice(v.str("url"))
                    else Photo(v.str("url"),"图片",Modifier.fillMaxWidth().height(180.dp))
                }
            }
        }
    }
}
