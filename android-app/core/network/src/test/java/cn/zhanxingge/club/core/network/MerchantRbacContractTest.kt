package cn.zhanxingge.club.core.network

import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MerchantRbacContractTest {
    @Test fun liveEditorUsesCompleteExplicitRoleSetsAndNoImplicitGrants() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val seed = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && !seed.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        val guest = ClubApi(origin, "2.0.4-debug")
        runBlocking {
            val auth = guest.write(API + "auth/password-login", body("bossShortId" to "3902785", "password" to seed))
            val admin = ClubApi(origin, "2.0.4-debug", auth.str("accessToken"), 2, Mode.MERCHANT_MODE)
            suspend fun read() = MerchantRbac(admin, admin.get(MERCHANT + MerchantRbac.PATH))
            suspend fun save(change: MerchantRbac.Change, key: String = UUID.randomUUID().toString()) =
                admin.write(MERCHANT + change.path, change.payload, change.method, key)
            try {
                val first = read()
                assertEquals(listOf("店铺运营","商品与调度","达人管理","客服与业绩","财务与资金","员工与排班"),
                    first.catalog.map { it.domain }.distinct())
                val owner = first.roles.single { it.owner }
                assertFalse(owner.assignable)
                assertFalse(owner.editable)
                assertTrue(runCatching { first.assign(202L, setOf(owner.id)) }.isFailure)
                assertTrue(runCatching { first.disable(first.staff.single { it.self }.id) }.isFailure)
                assertTrue(runCatching { first.saveRole(null, "客服", setOf("cs.lock"), setOf("chat")) }.isFailure)
                assertTrue(runCatching { first.saveRole(null, "越权", setOf("payment.configure"), emptySet()) }.isFailure)

                val role = save(first.saveRole(null, "只读岗位", setOf("staff.read"), emptySet())).num("roleId")
                val editor = read()
                assertEquals(setOf("staff.read"), editor.roles.single { it.id == role }.permissions)
                assertTrue(editor.roles.single { it.id == role }.push.isEmpty())
                val target = editor.staff.single { it.id == 202L }
                assertEquals("staff/202/suspend?revision="+editor.revision,editor.suspendStaff(target.id).path)
                val previous = target.roleIds
                assertEquals(setOf(302L), previous)
                val add = editor.assign(target.id, previous + role)
                assertEquals("staff/202/roles?revision=" + editor.revision, add.path)
                assertEquals(listOf(302L, role).sorted(), add.payload.getValue("roleIds").jsonArray.map { it.jsonPrimitive.long })
                val key = UUID.randomUUID().toString()
                try {
                    val done = save(add, key)
                    assertEquals(done, save(add, key))
                    val stale = runCatching { save(editor.assign(target.id, previous)) }.exceptionOrNull()
                    assertEquals(40907, (stale as Rejected).code)
                    assertEquals(previous + role, read().staff.single { it.id == target.id }.roleIds)
                } finally {
                    save(read().assign(target.id, previous))
                }
                assertEquals(previous, read().staff.single { it.id == target.id }.roleIds)
            } finally {
                admin.close()
                guest.close()
            }
        }
    }
}
