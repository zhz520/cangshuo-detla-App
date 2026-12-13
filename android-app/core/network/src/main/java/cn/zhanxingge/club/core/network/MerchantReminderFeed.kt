package cn.zhanxingge.club.core.network

import java.io.IOException
import kotlinx.serialization.json.JsonArray

// Each lane retains its existing server permission. In particular, a dedicated
// finance reviewer needs no staff directory or order-reading permission.
class MerchantReminderFeed(private val client: ClubApi) {
    class Notice internal constructor(
        internal val owner: ClubApi, internal val lane: String, val key: String,
        val category: String, val time: String
    )

    init { require(client.mode==Mode.MERCHANT_MODE && client.signedIn && client.club>0) }

    suspend fun unread(): List<Notice>? {
        val notices=linkedMapOf<String,Notice>()
        var authorized=false
        for (lane in listOf("dispatch","cs","finance")) {
            val rows=try {
                client.get(MERCHANT+"reminders/"+lane) as? JsonArray ?: throw IOException()
            } catch (e: Rejected) {
                if(e.code==40302) continue
                throw e
            }
            authorized=true
            for (row in rows) {
                val key=row.str("noticeKey")
                val category=row.str("category")
                val time=row.str("createdAt").take(16).replace('T',' ')
                if(!key.matches(Regex("[0-9a-f]{32}")) || !time.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}"))) continue
                val compatible=when(category) {
                    "TEAM" -> lane=="dispatch" || lane=="cs"
                    "LOCK" -> lane=="cs"
                    "WITHDRAWAL" -> lane=="finance"
                    else -> false
                }
                if(compatible) notices.putIfAbsent(key,Notice(client,lane,key,category,time))
            }
        }
        return if(authorized) notices.values.sortedByDescending { it.time } else null
    }

    suspend fun markRead(notice: Notice) {
        require(notice.owner===client && notice.lane in setOf("dispatch","cs","finance")
            && notice.key.matches(Regex("[0-9a-f]{32}")))
        val result=client.write(MERCHANT+"reminders/"+notice.lane+"/"+notice.key+"/read",key="reminder-"+notice.key)
        if(!result.flag("read")) throw IOException()
    }
}
