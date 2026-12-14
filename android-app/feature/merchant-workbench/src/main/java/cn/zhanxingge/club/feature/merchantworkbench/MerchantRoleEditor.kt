package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.network.MerchantRbac
import cn.zhanxingge.club.core.network.str
import cn.zhanxingge.club.core.network.num

internal fun LazyListScope.rbacItems(state: MerchantData, editor: MerchantRbac?, people: Boolean) {
    if (state.error.isNotEmpty()) return
    if (editor == null) {
        item { Caption("权限目录不完整，请下拉刷新") }
        return
    }
    val revision = editor.revision
    if (people) {
        item(key = "hire:$revision") { StaffEditor(state, editor, null) }
        items(editor.staff, key = { "staff:$revision:" + it.id }) { StaffEditor(state, editor, it) }
    } else {
        item(key = "new:$revision") { RoleEditor(state, editor, null) }
        items(editor.roles, key = { "role:$revision:" + it.id }) { RoleEditor(state, editor, it) }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean = true, detail: String = "",
                     onSelect: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox, onSelect)
        .heightIn(min = 48.dp).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp, color = if (enabled) AppColors.InkPrimary else AppColors.InkMuted)
            if (detail.isNotBlank()) Caption(detail)
        }
        Spacer(Modifier.width(10.dp))
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
    }
}

private fun MerchantData.confirmEdit(editor: MerchantRbac, change: MerchantRbac.Change, title: String, detail: String) {
    val state = this
    store.showConfirm(title, detail, danger = change.method == "DELETE", onConfirm = {
        if (state.fetching || state.error.isNotEmpty() || state.data.str("revision") != editor.revision)
            store.showToast("角色信息已变化，请刷新后重试")
        else state.send(change.path, change.payload, change.method, success = "") { result ->
            if (result.str("status") in setOf("SUSPENDED","INACTIVE")) {
                store.showToast("已撤权，已交接 ${result.num("transferred")} 项，待接手 ${result.num("pending")} 项")
            } else store.showToast("已保存")
        }
    })
}

private fun MerchantRbac.summary(role: MerchantRbac.Role): String {
    val eventsText = events.filter { it.code in role.push }.joinToString("、") { it.label }
    return permissionNames(role.permissions) + if (eventsText.isEmpty()) "" else " · 订阅：" + eventsText
}

@Composable
private fun RoleEditor(state: MerchantData, editor: MerchantRbac, role: MerchantRbac.Role?) {
    val store = state.store
    SurfaceCard {
        val title = role?.let { editor.roleName(it) } ?: "新建自定义角色"
        if (role != null && !role.editable) {
            Heading(title)
            Caption(when {
                role.owner -> "店主专属"
                role.preset -> "系统预设 · 只读"
                else -> "只读"
            })
            Caption(editor.summary(role))
            return@SurfaceCard
        }
        var open by remember { mutableStateOf(false) }
        SettingRowItem(title, trailingText = if (open) "收起" else "编辑", showChevron = false, onClick = { open = !open })
        if (!open) {
            if (role != null) Caption(editor.summary(role))
            return@SurfaceCard
        }
        val name = FormField("角色名称", role?.name.orEmpty())
        var grants by remember { mutableStateOf(role?.permissions.orEmpty()) }
        var push by remember { mutableStateOf(role?.push.orEmpty()) }
        editor.catalog.groupBy { it.domain }.forEach { (domain, options) ->
            Heading(domain)
            options.forEach { option ->
                CheckRow(option.label, option.code in grants, option.code in editor.grantable) { selected ->
                    grants = if (selected) grants + option.code else grants - option.code
                }
            }
        }
        Heading("推送订阅")
        editor.events.forEach { event ->
            val missing = event.needs.toSet() - grants
            CheckRow(event.label, event.code in push, missing.isEmpty() || event.code in push,
                if (missing.isEmpty()) "" else "需要：" + editor.permissionNames(missing)) { selected ->
                push = if (selected) push + event.code else push - event.code
            }
        }
        val affected = editor.staff.count { it.active && role != null && role.id in it.roleIds }
        PrimaryButton("保存角色", {
            when {
                name.length !in 1..64 -> store.showToast("请填写 1 至 64 字角色名")
                grants.isEmpty() -> store.showToast("至少勾选一项权限")
                editor.events.any { it.code in push && !grants.containsAll(it.needs) } ->
                    store.showToast("请取消缺少权限的推送订阅，或补选所需权限")
                else -> state.confirmEdit(editor, editor.saveRole(role?.id, name, grants, push), "保存「$name」？",
                    "已选 ${grants.size} 项权限、${push.size} 项订阅。" +
                        if (affected == 0) "不会自动分配给员工。" else "修改将影响持有该角色的 $affected 名在职员工。")
            }
        }, compact = true)
    }
}

@Composable
private fun StaffEditor(state: MerchantData, editor: MerchantRbac, person: MerchantRbac.Staff?) {
    val store = state.store
    SurfaceCard {
        val title = person?.let { it.name + " #" + it.id } ?: "添加员工"
        val subtitle = person?.let {
            when {
                !it.active -> "已停用"
                it.onDuty -> "在岗"
                else -> "下班"
            } + if (it.owner) " · 店主" else if (it.self) " · 本人" else ""
        }
        val previous = person?.roleIds.orEmpty()
        val saved = editor.roleNames(previous).ifBlank { "未分配角色" }
        if (person != null && !person.editable) {
            Heading(title)
            Caption("$subtitle · 只读")
            Caption(saved)
            return@SurfaceCard
        }
        var open by remember { mutableStateOf(false) }
        SettingRowItem(title, subtitle, if (open) "收起" else "选角色", showChevron = false, onClick = { open = !open })
        if (!open) {
            if (person != null) Caption(saved)
            return@SurfaceCard
        }
        val name = if (person == null) FormField("员工名称") else person.name
        val boss = if (person == null) FormField("本店成员的老板短 ID") else ""
        var ids by remember { mutableStateOf(previous) }
        Heading("角色 · 可多选")
        editor.roles.filter { it.assignable }.forEach { role ->
            CheckRow(editor.roleName(role), role.id in ids, detail = editor.summary(role)) { selected ->
                ids = if (selected) ids + role.id else ids - role.id
            }
        }
        val added = ids - previous
        val removed = previous - ids
        if (ids.isNotEmpty()) Caption("保存后的全部角色：" + editor.roleNames(ids))
        if (added.isNotEmpty()) Caption("新增：" + editor.roleNames(added))
        if (removed.isNotEmpty()) Caption("移除：" + editor.roleNames(removed))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(if (person == null) "添加员工" else "更新角色", {
                when {
                    person == null && (name.length !in 1..64 || !boss.matches(Regex("[0-9]{7,8}"))) ->
                        store.showToast("请填写员工名称和 7 至 8 位短 ID")
                    ids.isEmpty() -> store.showToast("至少选择一个角色")
                    ids == previous -> store.showToast("角色没有变化")
                    else -> state.confirmEdit(editor, editor.assign(person?.id, ids, name, boss),
                        if (person == null) "添加 $name（$boss）？" else "更新 $title 的角色？",
                        "新增 ${added.size} 个、移除 ${removed.size} 个，保存后共 ${ids.size} 个角色。")
                }
            }, compact = true)
            if (person != null) {
                val detail = "立即收回本店权限、取消排班，交接会话与待核查事项。锁客归因不变，已认领打款禁止重付。"
                OutlineButton("停职", {
                    state.confirmEdit(editor, editor.suspendStaff(person.id), "停职 $title？", detail)
                }, compact = true)
                OutlineButton("离职", {
                    state.confirmEdit(editor, editor.disable(person.id), "确认 $title 离职？", detail)
                }, compact = true)
            }
        }
    }
}
