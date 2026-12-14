package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.*

// The editor receives one server snapshot. Never rebuild the selected set from display
// names, ROLE codes, concatenated SQL strings, or a different account's cached grants.
class MerchantRbac(client: ClubApi, source: JsonElement) {
    companion object { const val PATH = "rbac/editor" }
    data class Permission(val domain: String, val code: String, val label: String)
    data class Event(val code: String, val label: String, val needs: Set<String>)
    data class Role(val id: Long, val name: String, val permissions: Set<String>, val push: Set<String>,
                    val preset: Boolean, val owner: Boolean, val assignable: Boolean, val editable: Boolean)
    data class Staff(val id: Long, val name: String, val active: Boolean, val onDuty: Boolean,
                     val self: Boolean, val owner: Boolean, val roleIds: Set<Long>, val editable: Boolean)
    class Change internal constructor(val path: String, val method: String, val payload: JsonObject)

    private fun JsonElement.array(field: String) = jsonObject.getValue(field).jsonArray
    private fun JsonElement.codes(field: String) = array(field).map { it.jsonPrimitive.content }.toSet()
    private fun JsonElement.id(field: String) = jsonObject.getValue(field).jsonPrimitive.long.also { require(it > 0) }

    val revision = source.str("revision")
    val catalog = source.array("catalog").map { Permission(it.str("domain"), it.str("code"), it.str("label")) }
    val grantable = source.codes("grantable")
    val events = source.array("events").map { Event(it.str("code"), it.str("label"), it.codes("needs")) }
    val roles = source.array("roles").map {
        Role(it.id("roleId"), it.str("name"), it.codes("permissions"), it.codes("pushEvents"),
            it.flag("preset"), it.flag("owner"), it.flag("assignable"), it.flag("editable"))
    }
    val staff = source.array("staff").map { row ->
        Staff(row.id("staffId"), row.str("name"), row.str("status") == "ACTIVE", row.str("dutyStatus") == "ON_DUTY",
            row.flag("self"), row.flag("owner"), row.array("roleIds").map { it.jsonPrimitive.long }.toSet(), row.flag("editable"))
    }
    private val byId = roles.associateBy { it.id }
    private val labels = catalog.associate { it.code to it.label }

    init {
        require(client.signedIn && client.mode == Mode.MERCHANT_MODE && source.id("clubId") == client.club)
        require(revision.matches(Regex("[a-f0-9]{64}")) && "rbac.manage" in grantable)
        require(labels.keys.containsAll(grantable) && byId.size == roles.size)
        require(staff.all { byId.keys.containsAll(it.roleIds) })
    }

    fun permissionNames(codes: Set<String>) = codes.joinToString("、") { labels[it] ?: "受限权限" }
    fun roleName(role: Role) = if (roles.count { it.name == role.name } > 1) role.name + " #" + role.id else role.name
    fun roleNames(ids: Set<Long>) = ids.joinToString("、") { roleName(byId.getValue(it)) }

    private fun change(path: String, method: String, data: JsonObject) =
        Change(path + "?revision=" + revision, method, data)

    fun saveRole(id: Long?, name: String, permissions: Set<String>, push: Set<String>): Change {
        if (id != null) {
            val role = byId.getValue(id)
            require(role.editable && !role.owner && !role.preset)
        }
        require(name.isNotBlank() && name.length <= 64 && permissions.isNotEmpty() && grantable.containsAll(permissions))
        require(push.all { code -> events.any { it.code == code && permissions.containsAll(it.needs) } })
        fun codes(values: Set<String>) = JsonArray(values.sorted().map { JsonPrimitive(it) })
        return change("rbac/roles" + (id?.let { "/$it" } ?: ""), if (id == null) "POST" else "PUT",
            body("name" to name, "permissions" to codes(permissions), "pushEvents" to codes(push)))
    }

    private fun checkStaff(id: Long) {
        val person = staff.single { it.id == id }
        require(person.active && person.editable && !person.self && !person.owner)
    }

    fun assign(id: Long?, ids: Set<Long>, name: String = "", boss: String = ""): Change {
        require(ids.isNotEmpty() && ids.all { byId[it]?.let { role -> role.assignable && !role.owner } == true })
        val exact = JsonArray(ids.sorted().map { JsonPrimitive(it) })
        if (id == null) {
            require(name.isNotBlank() && name.length <= 64 && boss.matches(Regex("[0-9]{7,8}")))
            return change("staff", "POST", body("name" to name, "bossShortId" to boss, "roleIds" to exact))
        }
        checkStaff(id)
        return change("staff/$id/roles", "PUT", body("roleIds" to exact))
    }

    fun suspendStaff(id: Long): Change {
        checkStaff(id)
        return change("staff/$id/suspend", "POST", body())
    }

    fun disable(id: Long): Change {
        checkStaff(id)
        return change("staff/$id", "DELETE", body())
    }
}
