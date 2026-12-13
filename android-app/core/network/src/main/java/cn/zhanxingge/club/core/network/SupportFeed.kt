package cn.zhanxingge.club.core.network

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

// WebSocket 不是消息真相源，只唤醒带鉴权的分页补拉。首屏取最近一页，恢复时只读本房间新游标。
class SupportFeed(private val client: ClubApi, room: Long) {
    init { require(client.mode == Mode.MERCHANT_MODE && client.signedIn && client.club > 0 && room > 0) }
    private val path = MERCHANT + "conversations/$room"
    private val operation = "cs-read-$room"

    // 代理可能返回 HTML、空响应或非约定 JSON。只把协议解码失败归为临时错误，不吞掉生命周期取消。
    private suspend fun <T> response(action: suspend () -> T): T = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        throw IOException("接待响应格式异常", e)
    } catch (e: NoSuchElementException) {
        throw IOException("接待响应不完整", e)
    }

    private suspend fun page(query: String): List<JsonObject> {
        val data = response { client.get("$path/messages?$query") } as? JsonArray
            ?: throw IOException("接待列表格式异常")
        val rows = data.rows()
        if (rows.size > 100 || rows.size != data.size || rows.any { it.num("messageId") <= 0 } ||
            !rows.zipWithNext().all { (a,b) -> a.num("messageId") < b.num("messageId") })
            throw IOException("会话游标无效")
        return rows
    }

    // 每次最多三页，返回 true 表示还有可能存在下一页。只在页面消费成功后推进游标。
    suspend fun catchUp(after: Long?, accept: (List<JsonObject>) -> Unit): Boolean {
        require(after == null || after >= 0)
        var cursor = after ?: 0L
        repeat(3) {
            val batch = page(if (after == null) "latest=true" else "after=$cursor")
            if (batch.isEmpty()) return false
            if (batch.first().num("messageId") <= cursor) throw IOException("会话游标未前进")
            accept(batch)
            cursor = batch.last().num("messageId")
            if (after == null || batch.size < 100) return false
        }
        return true
    }

    suspend fun older(before: Long): List<JsonObject> {
        require(before > 0)
        return page("before=$before").also {
            if (it.any { row -> row.num("messageId") >= before }) throw IOException("回溯游标无效")
        }
    }

    suspend fun markRead(visible: Long) {
        require(visible > 0)
        val key = "$operation-$visible"
        var wait = 1000L
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val result = response { client.write("$path/read", body("messageId" to visible), key = key) }
                if (!result.flag("read")) throw IOException("已读回执不完整")
                return
            } catch (e: Rejected) {
                if (e.code < 50000 && e.code != 42900) throw e
            } catch (_: IOException) { /* 在同一已读位置、同一幂等键重传 */ }
            delay(wait)
            wait = (wait * 2).coerceAtMost(30000L)
        }
    }

    suspend fun reply(text: String, key: String) {
        require(text.isNotBlank() && text.length <= 2000)
        val result = response { client.write("$path/messages", body("clientMessageId" to key, "body" to text), key = key) }
        if (result.num("messageId") <= 0) throw IOException("发送回执不完整")
    }
}
