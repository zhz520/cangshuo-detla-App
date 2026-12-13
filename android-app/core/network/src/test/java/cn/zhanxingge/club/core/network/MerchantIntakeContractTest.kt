package cn.zhanxingge.club.core.network

import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MerchantIntakeContractTest {
    @Test fun encryptedPreApplicationUsesTheActualAccountAndCannotActivateAClub() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val seed = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && !seed.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        val guest = ClubApi(origin,"2.0.4-debug")
        runBlocking {
            val auth = guest.write(API+"auth/password-login",body("bossShortId" to "3902785","password" to seed))
            val owner = ClubApi(origin,"2.0.4-debug",auth.str("accessToken"),2)
            val merchant = owner.at(2,Mode.MERCHANT_MODE)
            val account = owner.at(0)
            val current = API+"account/merchant-intake"
            try {
                assertFalse(merchant.get(MERCHANT+"promoter/store-entry-switch").flag("canManage"))
                val entry = owner.get(STORE+"merchant-entry")
                assertTrue(entry.flag("canApply"))
                assertFalse(entry.flag("showPromoterJoinInMine"))
                assertTrue(account.get(current).flag("available"))
                val docs = account.get(API+"merchant-agreements").rows()
                val form = body("clubName" to "本地测试","companyName" to "本地测试企业","settlementName" to "本地测试企业",
                    "licenseType" to "ENTERPRISE","creditCode" to "9"+"1".repeat(17),"declaredDelegate" to true,
                    "consent" to true,"serviceSha256" to docs[0].str("sha256"),"mandateSha256" to docs[1].str("sha256"))
                val key = UUID.randomUUID().toString()
                val receipt = owner.write(STORE+"merchant-intake",form,key=key)
                try {
                    assertEquals("PENDING_IDENTITY",receipt.str("state"))
                    assertTrue(receipt.flag("declaredDelegate"))
                    assertTrue(receipt.str("applicationId").isNotBlank())
                    assertFalse(receipt.toString().contains("本地测试企业"))
                    assertFalse(receipt.flag("signed"))
                    assertTrue(receipt.str("clubId").isBlank())
                    assertEquals(receipt,owner.write(STORE+"merchant-intake",form,key=key))
                    assertEquals(receipt,account.get(current))
                    assertTrue(owner.get(STORE+"merchant-entry").flag("pending"))
                } finally {
                    val withdrawn = account.write(current+"/"+receipt.str("applicationId")+"/withdraw")
                    assertEquals("WITHDRAWN",withdrawn.str("state"))
                }
                assertEquals("NONE",account.get(current).str("state"))
            } finally {
                account.close()
                merchant.close()
                owner.close()
                guest.close()
            }
        }
    }
}
