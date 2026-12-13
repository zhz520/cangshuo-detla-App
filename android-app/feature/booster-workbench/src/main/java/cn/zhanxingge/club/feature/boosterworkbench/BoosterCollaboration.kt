package cn.zhanxingge.club.feature.boosterworkbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll

@Composable
internal fun ApplicationForm(store: AppLiveStore) {
    val live = rememberBooster(store, applicant = true)
    val status = loadBooster(live, "applications") ?: return
    val state = status.str("status")
    var name by remember { mutableStateOf(status.str("name")) }
    var game by remember { mutableStateOf(status.str("game")) }
    var rank by remember { mutableStateOf(status.str("rankLabel")) }
    var code by remember { mutableStateOf("") }
    var avatar by remember { mutableLongStateOf(0L) }
    var voice by remember { mutableLongStateOf(0L) }
    var proof by remember { mutableLongStateOf(0L) }
    var signed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            state.isNotEmpty() && state != "REJECTED" -> SurfaceCard {
                Text(when (state) {
                    "PENDING" -> "待店长审核"
                    "APPROVED" -> "已通过审核，请从身份切换进入工作台"
                    else -> "当前状态：$state"
                })
                if (status.str("commitHash").isNotBlank()) Text("承诺书 SHA-256：" + status.str("commitHash"),
                    color = AppColors.InkMuted, fontSize = 11.sp)
                OutlineButton("刷新进度", { live.revision++ }, compact = true)
            }
            status.str("ageStatus") != "ADULT_VERIFIED" -> SurfaceCard {
                Text(if (status.str("ageStatus") == "MINOR") "未成年人不能入驻" else "账号尚未通过成年人实名认证，暂不能提交。")
            }
            else -> {
                SurfaceCard {
                    if (state == "REJECTED") Text("未通过审核，可修改后重提", color = AppColors.Crimson)
                    UnderlineTextField(code, { code = it }, "本店招募码")
                    UnderlineTextField(name, { name = it.take(64) }, "达人艺名")
                    UnderlineTextField(game, { game = it.take(64) }, "擅长游戏")
                    UnderlineTextField(rank, { rank = it.take(64) }, "游戏段位")
                }
                SurfaceCard {
                    MediaField(live, "主页头像 · 公开", "AVATAR", avatar) { avatar = it }
                    MediaField(live, "实力证明 · 仅供审核", "EVIDENCE", proof) { proof = it }
                    MediaField(live, "主页语音 · 9 秒内 WAV", "VOICE", voice) { voice = it }
                    VoiceRecorder(live) { voice = it }
                }
                SurfaceCard {
                    Text(status.str("pledge"), fontSize = 13.sp, lineHeight = 21.sp)
                    SettingRowItem("签署 18+ 承诺书", showChevron = false,
                        trailingContent = { PrecisionSwitch(signed, { signed = it }) })
                }
                PrimaryButton(if (live.busy) "处理中" else "提交审核", {
                    if (!signed || listOf(name, game, rank, code).any { it.isBlank() } || minOf(avatar, proof, voice) <= 0L)
                        store.showToast("请补全资料、上传文件并签署承诺书")
                    else live.submit("applications", body("code" to code.trim(), "name" to name.trim(),
                        "game" to game.trim(), "rank" to rank.trim(), "avatarId" to avatar, "proofId" to proof,
                        "voiceId" to voice, "signedPledge" to status.str("pledge"))) {
                        store.showToast("已提交，等待店长审核", ToastTone.SUCCESS)
                    }
                })
            }
        }
    }
}

@Composable
internal fun Invitations(store: AppLiveStore) {
    val live = rememberBooster(store)
    val invites = loadBooster(live, "invitations")?.rows() ?: return
    val me = loadBooster(live, "me")?.str("playerId") ?: return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingRowItem(if (invites.isEmpty()) "暂无协同邀请" else "协同邀请", trailingText = "刷新",
            onClick = { live.revision++; store.work() })
        invites.forEach { row ->
            SurfaceCard {
                Text(row.str("title"))
                Text(row.str("leaderName") + " 邀请 · 分成 " + row.num("shareBps").toInt().bpsText(), fontSize = 13.sp)
                val path = "orders/" + row.str("orderId") + "/teammates/" + me + "/"
                val accepted = row.str("status") == "ACCEPTED"
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlineButton(if (accepted) "退出组队" else "婉拒", { live.submit(path + "decline") }, compact = true)
                    if (accepted) Text("已接受，等待队长开单", fontSize = 13.sp)
                    else PrimaryButton("接受", { live.submit(path + "accept") { store.work() } }, compact = true)
                }
            }
        }
    }
}

@Composable
internal fun Collaboration(store: AppLiveStore, order: String) {
    val live = rememberBooster(store)
    val path = "orders/$order/"
    val data = loadBooster(live, path + "team") ?: return
    val leader = data.flag("leader")
    val active = data.str("status") == "ACTIVE"
    val members = data.rows("members")
    val pending = data.rows("replacements").any { it.str("status") == "PENDING" }
    var target by remember(order) { mutableLongStateOf(0L) }
    var bps by remember(order) { mutableStateOf("") }
    var count by remember(order) { mutableStateOf(data.num("capacity").coerceAtLeast(2L).toString()) }
    var reason by remember(order) { mutableStateOf("") }
    var retained by remember(order) { mutableStateOf("0") }
    var detail by remember(order) { mutableStateOf("") }
    var media by remember(order) { mutableLongStateOf(0L) }
    var action by remember(order) { mutableStateOf("") }
    val candidates = data.rows("candidates")
    val selected = candidates.any { it.num("playerId") == target }
    val canInvite = leader && members.count { it.str("status") == "SERVING" } <= 1
    SurfaceCard {
        SettingRowItem(if (pending) "换人审批中" else if (active) "服务中" else "组队中",
            subtitle = "分成池 " + data.num("poolBps").toInt().bpsText(), trailingText = "刷新",
            onClick = { live.revision++; store.work() })
        members.forEach { row ->
            val state = row.str("status")
            val label = when (state) {
                "INVITED" -> "待接受"
                "ACCEPTED" -> "已接受"
                "DECLINED" -> "已婉拒"
                "EXPIRED" -> "已过期"
                "CANCELLED" -> "已撤回"
                "REPLACED" -> "已接力"
                "SERVING" -> "已接单"
                else -> state
            }
            val remove = leader && !pending && state in listOf("INVITED","ACCEPTED")
            SettingRowItem(row.str("name") + " · " + label, subtitle = row.num("shareBps").toInt().bpsText(),
                showChevron = remove, trailingText = if (remove) "撤回换人" else null,
                onClick = if (remove) ({ live.submit(path + "teammates/" + row.str("playerId") + "/withdraw") {
                    action = "invite"; target = 0L
                } }) else null)
        }
        data.rows("replacements").firstOrNull()?.let {
            val label = when (it.str("status")) {
                "APPROVED" -> "换人已通过"
                "REJECTED" -> "申请未通过"
                "STALE" -> "已失效"
                else -> "待审核"
            }
            Text(label + " " + it.str("reviewReason"), fontSize = 12.sp, color = AppColors.InkMuted)
        }
        if (!pending) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canInvite) OutlineButton("邀队友", { action = "invite" }, compact = true)
                if (active) OutlineButton("本人接力", { action = "replace-self" }, compact = true)
                if (leader) OutlineButton("全队换人", { action = "replace-all" }, compact = true)
            }
            if (leader && data.str("status") == "FORMING") {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("满员开单", { live.submit(path + "team/start") { action = ""; store.work() } }, compact = true)
                    OutlineButton("取消组队", { live.submit(path + "team/disband") { action = "" } }, compact = true)
                }
            }
        }
    }
    if (pending) return
    if (action.isNotBlank()) SurfaceCard {
        if (action != "replace-all") {
            Text(if (candidates.isEmpty()) "暂无空闲队友" else "选择在岗队友", fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                candidates.forEach { row ->
                    val pid = row.num("playerId")
                    Text(row.str("name") + " · " + row.str("game"),
                        color = if (target == pid) AppColors.VoiceBlue else AppColors.InkSecondary,
                        modifier = Modifier.clickable { target = pid }.padding(vertical = 12.dp))
                }
            }
        }
        if (action == "invite") {
            UnderlineTextField(count, { count = it.take(1) }, "总人数（2 至 5 人）")
            UnderlineTextField(bps, { bps = it }, "队友占实付百分比，如 25")
            PrimaryButton("发出邀请", {
                val share = bps.cents()
                val size = count.toIntOrNull()
                if (!selected || size == null || size !in 2..5 || share == null || share !in 1L until data.num("poolBps"))
                    store.showToast("请选择队友，分成须小于分成池")
                else live.submit(path + "teammates", body("playerId" to target,"shareBps" to share,"size" to size)) {
                    target = 0L; action = ""; bps = ""
                }
            })
        } else {
            val all = action == "replace-all"
            Text(if (all) "全队退出，审批后重新派单" else "本人退出，由选中的队友接力", fontSize = 13.sp)
            UnderlineTextField(reason, { reason = it.take(500) }, "申请原因")
            Text("原队员各自保留的分成比例（%）", fontSize = 12.sp)
            UnderlineTextField(retained, { retained = it }, "已完成百分比")
            PrimaryButton("提交换人审批", {
                val keep = retained.cents()
                if ((!selected && !all) || keep == null || keep !in 0..9999L || reason.isBlank())
                    store.showToast("请核对接力人、保留比例和原因")
                else live.submit(path + action, body("targetId" to if (all) null else target,
                    "reason" to reason.trim(), "retainedBps" to keep)) { action = "" }
            })
        }
    }
    if (active) SurfaceCard {
        val orderPath = (if (store.demo) "demo/" else "") + path
        UnderlineTextField(detail, { detail = it.take(1000) }, "填写本次服务进度")
        MediaField(live, "进度截图", "EVIDENCE", media) { media = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton("上报进度", {
                if (detail.isBlank()) store.showToast("请填写本次进度")
                else live.submit(orderPath + "progress", body("detail" to detail.trim(), "mediaId" to media.takeIf { it > 0 })) {
                    detail = ""; media = 0L; store.showToast("进度已上报", ToastTone.SUCCESS)
                }
            }, compact = true)
            if (leader) PrimaryButton("提交验收", {
                store.showConfirm("确认提交验收？", "提交后等待玩家验收。", "确认提交", onConfirm = {
                    live.submit(orderPath + "complete", body("detail" to detail.ifBlank { "已完成服务" },
                        "mediaId" to media.takeIf { it > 0 })) { store.work(); store.showToast("已提交验收") }
                })
            }, compact = true)
        }
    }
}
