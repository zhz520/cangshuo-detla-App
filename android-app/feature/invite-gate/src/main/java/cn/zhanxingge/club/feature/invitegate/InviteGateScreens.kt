package cn.zhanxingge.club.feature.invitegate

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

@Composable
fun Workspace.InviteGate() {
    if (!api.signedIn) {
        var id by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        Panel {
            Field("老板短 ID",id) { id = it.filter(Char::isDigit).take(8) }
            Field("密码",password,true) { password = it }
            Action("登录",id.length in 7..8 && password.isNotBlank() && !busy) {
                perform {
                    val result = api.write(API+"auth/password-login",body("bossShortId" to id,"password" to password))
                    enter(result.str("accessToken"))
                }
            }
        }
        return
    }
    var invite by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<JsonElement?>(null) }
    Panel {
        Field("俱乐部邀请码",invite) { invite = it; preview = null }
        val club = preview
        if (club == null) Action("查找俱乐部",invite.isNotBlank() && !busy) {
            val input = invite
            perform {
                val result = api.write(API+"clubs/resolve-invite",body("inviteCode" to input))
                if (input == invite) preview = result
            }
        } else Action("加入 " + club.str("clubName"),!busy) {
            perform {
                api.at(club.num("clubId")).write(API+"my-clubs/join",body("inviteCode" to invite))
                enter(null)
            }
        }
    }
    bootstrap.rows("clubs").forEach { row ->
        val id = row.num("clubId")
        Panel {
            Heading(row.str("clubName"))
            Note(row.str("nickname") + " · " + row.str("memberLevel"))
            Actions {
                Action(if (id == api.club) "当前店铺" else "切换",id != api.club && !busy) {
                    perform {
                        api.at(id).write(API+"my-clubs/$id/preferences",body("activate" to true),"PATCH")
                        enter(null)
                    }
                }
                Link(if (row.flag("pinned")) "取消置顶" else "置顶") {
                    perform {
                        api.at(id).write(API+"my-clubs/$id/preferences",body("pinned" to !row.flag("pinned")),"PATCH")
                        enter(null)
                    }
                }
                Confirm("退出","确认退出 " + row.str("clubName") + "？") {
                    perform {
                        val tenant = api.at(id)
                        if (!tenant.get(API+"my-clubs/$id/leave-check").flag("canLeave")) throw Rejected(40906)
                        tenant.write(API+"my-clubs/$id",method = "DELETE")
                        enter(null)
                    }
                }
            }
        }
    }
    bootstrap.rows("identities").forEach { row ->
        val mode = Mode.valueOf(row.str("mode"))
        Action(row.str("clubName") + if (mode == Mode.MERCHANT_MODE) " · 商家工作台" else " · 达人工作台",!busy) {
            switch(row.num("clubId"),mode)
        }
    }
    Confirm("退出登录","确定退出当前账号？") { enter("") }
}
