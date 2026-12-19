package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class MobileSessionRecoveryTest {
    private fun token(char: Char) = "drt_" + char.toString().repeat(43)
    private fun pair(char: Char) = MobileCredentials("header.test.$char", token(char))

    @Test fun sameAccountSharesOneRotationAndAbandonedWorkspaceCannotCancelPersistence() = runBlocking {
        val old = pair('a')
        var stored = old
        var requests = 0
        var persisted = 0
        val ready = CompletableDeferred<Unit>()
        val response = CompletableDeferred<MobileCredentials>()
        val recovery = MobileSessionRecovery(this, { stored }, { stored = it; persisted++; true }, {
            assertEquals(old.refreshToken, it)
            requests++
            ready.complete(Unit)
            response.await()
        })
        val previous = launch { recovery.recover(old).await() }
        ready.await()
        val second = recovery.recover(old)
        assertSame(second, recovery.recover(old))
        previous.cancelAndJoin()
        response.complete(pair('b'))
        assertEquals(SessionRecoveryResult.ROTATED, second.await())
        assertEquals(1, requests)
        assertEquals(1, persisted)
        assertEquals(pair('b'), stored)
        assertEquals(SessionRecoveryResult.SUPERSEDED, recovery.recover(old).await())
    }

    @Test fun explicitExitWinsOverARotatedReplyAndRevokesNewUnusedRefresh() = runBlocking {
        val old = pair('a')
        val next = pair('b')
        var stored = old
        val ready = CompletableDeferred<Unit>()
        val response = CompletableDeferred<MobileCredentials>()
        val revoked = mutableListOf<String>()
        val recovery = MobileSessionRecovery(this, { stored }, { fail("A retired account must never persist"); false }, {
            ready.complete(Unit)
            response.await()
        }, revokeDiscarded = { revoked += it })
        val attempt = recovery.recover(old)
        ready.await()
        recovery.markExplicitExit(old)
        stored = MobileCredentials()
        response.complete(next)
        assertEquals(SessionRecoveryResult.SUPERSEDED, attempt.await())
        assertEquals(MobileCredentials(), stored)
        assertEquals(listOf(next.refreshToken), revoked)
        assertFalse(next.toString().contains(next.refreshToken))
    }

    @Test fun networkFailureAndForcedUpdateKeepCredentialsButTerminal401Clears() = runBlocking {
        val old = pair('c')
        var stored = old
        var mode = 0
        val recovery = MobileSessionRecovery(this, { stored }, { stored = it; true }, {
            when (mode) {
                0 -> throw IOException("offline")
                1 -> throw Rejected(42600)
                2 -> throw Rejected(40100)
                else -> pair('c') // Token was not actually rotated.
            }
        })
        assertEquals(SessionRecoveryResult.RETRY, recovery.recover(old).await())
        assertSame(old, stored)
        mode = 1
        assertEquals(SessionRecoveryResult.UPDATE_REQUIRED, recovery.recover(old).await())
        assertSame(old, stored)
        mode = 3
        assertEquals(SessionRecoveryResult.RETRY, recovery.recover(old).await())
        assertSame(old, stored)
        mode = 2
        assertEquals(SessionRecoveryResult.SIGNED_OUT, recovery.recover(old).await())
        assertEquals(MobileCredentials(), stored)
    }

    @Test fun lostSecureStorageDoesNotLeaveIssuedRotationUntracked() = runBlocking {
        val old = pair('a')
        val next = pair('b')
        var stored = old
        val revoked = mutableListOf<String>()
        val recovery = MobileSessionRecovery(this, { stored }, { stored = MobileCredentials(); false },
            { next }, revokeDiscarded = { revoked += it })
        assertEquals(SessionRecoveryResult.STORAGE_FAILED, recovery.recover(old).await())
        assertEquals(MobileCredentials(), stored)
        assertEquals(listOf(next.refreshToken), revoked)
    }

    @Test fun loopbackRefreshAndRevokeUseGuestAppMetadataAndTheExactReturnedRefresh() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.createContext(API + "auth/refresh") { req ->
            val path = req.requestURI.path
            requests += path
            val refreshing = path == API + "auth/refresh"
            val payload = runCatching { Json.parseToJsonElement(req.requestBody.bufferedReader().use { it.readText() }) }.getOrNull()
            val ok = req.requestMethod == "POST" && req.requestHeaders.getFirst("Authorization") == null &&
                req.requestHeaders.getFirst("X-Client-Type") == "APP_ANDROID" &&
                req.requestHeaders.getFirst("X-App-Build") == "1" &&
                payload?.str("refreshToken") == if (refreshing) token('a') else token('b')
            val data = if (refreshing) body("accessToken" to pair('b').accessToken, "refreshToken" to token('b')) else body("revoked" to true)
            val bytes = body("code" to if (ok) 200 else 40000, "data" to data).toString().encodeToByteArray()
            req.sendResponseHeaders(200, bytes.size.toLong())
            req.responseBody.use { it.write(bytes) }
        }
        server.start()
        val guest = ClubApi("http://127.0.0.1:${server.address.port}/", "2.0.4", buildCode = 1)
        try {
            runBlocking {
                val fresh = guest.rotateSession(token('a'))
                assertEquals(pair('b'), fresh)
                guest.revokeRefresh(fresh.refreshToken)
            }
            assertEquals(listOf(API + "auth/refresh", API + "auth/refresh/logout"), requests)
        } finally { guest.close(); server.stop(0) }
    }
}
