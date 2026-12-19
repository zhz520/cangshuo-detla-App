package cn.zhanxingge.club.core.network

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Url

const val API = "/api/v1/"
const val STORE = API + "club/"
const val BOOSTER = API + "player/"
const val MERCHANT = "/merchant-api/v1/"
enum class Mode(val prefix: String) { PLAYER_MODE(API), BOOSTER_MODE(BOOSTER), MERCHANT_MODE(MERCHANT) }

fun JsonElement.str(key: String): String = (this as? JsonObject)?.get(key)?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
fun JsonElement.num(key: String) = str(key).toLongOrNull() ?: 0L
fun JsonElement.flag(key: String) = str(key) in setOf("true", "1")
fun JsonElement.rows(key: String? = null): List<JsonObject> =
    ((if (key == null) this else (this as? JsonObject)?.get(key)) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
fun JsonElement.child(key: String) = ((this as? JsonObject)?.get(key) as? JsonObject) ?: body()
fun body(vararg values: Pair<String, Any?>) = buildJsonObject {
    values.forEach { (key, v) ->
        when (v) {
            null -> Unit
            is JsonElement -> put(key, v)
            is Boolean -> put(key, v)
            is Number -> put(key, v)
            is String -> put(key, v)
            else -> error("Unsupported field $key")
        }
    }
}

class Rejected(val code: Int) : IOException(when (code) {
    40000 -> "请检查输入内容"
    40001 -> "请重新选择工作台"
    40100 -> "请重新登录或核对账号和密码"
    40203 -> "本店微信分账授权暂不可用"
    42600 -> "请先更新应用"
    40301 -> "请重新选择已加入的俱乐部"
    40302 -> "当前身份无权操作"
    40318 -> "需要完成成年人认证"
    40319 -> "未成年人不能消费"
    40320 -> "该规格未获准销售或已下架"
    40400 -> "未找到对应记录"
    40900 -> "提交内容已变化，请刷新"
    40901 -> "正在其他店服务"
    40902 -> "该老板已在锁客期内"
    40903 -> "上次未成交，仍在冷却期内"
    40904 -> "不能推广自己或同一主体的俱乐部"
    40905 -> "请检查可退额度及双人复核要求"
    40906 -> "余额不足或仍有未结事项"
    40907 -> "状态已变化，请刷新"
    41300 -> "文件过大"
    42900 -> "操作过于频繁，请稍后重试"
    50300 -> "渠道暂未开通"
    else -> "服务异常 ($code)"
})

private interface Endpoints {
    @GET suspend fun get(@Url url: String): retrofit2.Response<JsonObject>
    @POST suspend fun post(@Url url: String, @Header("Idempotency-Key") key: String, @Body data: JsonObject): retrofit2.Response<JsonObject>
    @PUT suspend fun put(@Url url: String, @Header("Idempotency-Key") key: String, @Body data: JsonObject): retrofit2.Response<JsonObject>
    @PATCH suspend fun patch(@Url url: String, @Header("Idempotency-Key") key: String, @Body data: JsonObject): retrofit2.Response<JsonObject>
    @DELETE suspend fun delete(@Url url: String, @Header("Idempotency-Key") key: String): retrofit2.Response<JsonObject>
    @Multipart @POST suspend fun archiveComplaint(@Url url: String, @Header("Idempotency-Key") key: String,
        @Part("reason") reason: RequestBody, @Part file: MultipartBody.Part?): retrofit2.Response<JsonObject>
    @Multipart @POST suspend fun card(@Url url: String, @Header("Idempotency-Key") key: String,
        @Part parts: List<MultipartBody.Part>): retrofit2.Response<JsonObject>
    @Multipart @POST suspend fun upload(@Url url: String, @Header("Idempotency-Key") key: String,
        @Part part: MultipartBody.Part): retrofit2.Response<JsonObject>
}

// The account credential stays in this network module. A listening run can retain the
// fixed channel's signer by reference, never a general client or a second bearer.
private class AccountHeader(private val token: String) {
    val signedIn get() = token.isNotEmpty()
    val identity = Any()
    fun applyTo(request: Request.Builder) {
        if (signedIn) request.header("Authorization", "Bearer $token")
    }
}

// 每个账号、工作台和店铺使用不可变的请求上下文；切换时仅释放旧会话请求，保留共用连接池。
class ClubApi private constructor(
    private val origin: String,
    private val version: String,
    private val account: AccountHeader,
    val club: Long = 0,
    val mode: Mode = Mode.PLAYER_MODE,
    private val buildCode: Int? = null,
    private val lease: PolicyLease? = null
) {
    constructor(origin: String, version: String, token: String = "", club: Long = 0,
                mode: Mode = Mode.PLAYER_MODE, buildCode: Int? = null, lease: PolicyLease? = null) :
        this(origin, version, AccountHeader(token), club, mode, buildCode, lease)

    init {
        require((buildCode == null || buildCode > 0) && (lease == null || lease.buildCode == buildCode))
    }
    val policyActive get() = !supportClosed && (lease == null || lease.remaining() > 0)
    private fun requireActive() { if (!policyActive) throw PolicyUnavailable() }
    val signedIn get() = account.signedIn
    internal val playerSession get() = signedIn && policyActive && club > 0 && mode == Mode.PLAYER_MODE
    internal val localCashier get() = origin.matches(Regex("http://127[.]0[.]0[.]1:[1-9][0-9]{0,4}/")) &&
        origin.substringAfterLast(':').dropLast(1).toInt() <= 65535
    fun currentBossId(profileValue: String): String? = profileValue.takeIf {
        signedIn && policyActive && club > 0 && mode == Mode.PLAYER_MODE &&
            it.length in 7..8 && it.all { digit -> digit in '0'..'9' }
    }
    internal val canSearch get() = policyActive && club > 0 && mode == Mode.PLAYER_MODE
    /** Only public store images or private media in this storefront. Voice, evidence and reviewer paths never qualify. */
    fun storeImage(url: String): String {
        if (!canSearch) return ""
        val public = origin + "media/public/"
        return url.takeIf {
            (it.startsWith(public) && it.removePrefix(public).matches(Regex("[a-f0-9]{64}[.](jpg|png)"))) ||
                it.matches(Regex("/api/v1/club/media/$club/[1-9][0-9]*"))
        }.orEmpty()
    }
    internal fun localSearchScope(namespace: String): String {
        if (!signedIn && namespace.isEmpty()) return ""
        if (!signedIn || !namespace.matches(Regex("[a-f0-9]{64}"))) throw Rejected(40301)
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest("$origin|$club|$namespace".encodeToByteArray())
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
    val root get() = mode.prefix
    fun at(id: Long, workspace: Mode = Mode.PLAYER_MODE) =
        ClubApi(origin, version, account, id, workspace, buildCode, lease)
    fun forSession(id: Long, admission: PolicyLease): ClubApi {
        require(lease == null && policyActive && buildCode == admission.buildCode)
        return ClubApi(origin, version, account, id, Mode.PLAYER_MODE, buildCode, admission)
    }

    // Exiting the same generation is always a local action, even during denial/expiry.
    fun permitsReset(current: Boolean, next: String?): Boolean =
        current && (next == "" || policyActive)

    val policyCanRoll get() = lease?.canRoll() == true
    suspend fun renewVisiblePolicy(stillCurrent: () -> Boolean): PolicyRenewal {
        val active = lease ?: return PolicyRenewal.DENIED
        if (!policyActive || mode != Mode.PLAYER_MODE || club <= 0 || !stillCurrent()) return PolicyRenewal.DENIED
        val ticket = active.beginRenewal(foreground = true) ?: return PolicyRenewal.DENIED
        val bootstrap = get(API + "bootstrap")
        if (!policyActive || !stillCurrent()) return PolicyRenewal.DENIED
        return active.renew(ticket, bootstrap, club)
    }

    fun beginListening(): ListeningPort? {
        val active = lease ?: return null
        if (!playerSession) return null
        val proof = active.listeningProof(club) ?: return null
        return ListeningPort(active, proof, account.identity, active.clock(),
            LockedTransport(http, origin, version, proof, account::applyTo))
    }

    fun releaseForeground(port: ListeningPort) = lease?.let { port.detach(it, account.identity) } == true
    fun acceptListening(port: ListeningPort) = playerSession &&
        lease?.let { port.adopt(it, account.identity, club) } == true

    companion object {
        private var cacheDir: java.io.File? = null
        fun configure(parent: java.io.File) { cacheDir = java.io.File(parent, "media_cache") }
        private val http by lazy {
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 24
            }
            OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .addInterceptor { chain ->
                    chain.request().tag(ClubApi::class.java)?.requireActive()
                    val response = chain.proceed(chain.request())
                    if (response.code == 426) {
                        response.close()
                        chain.request().tag(ClubApi::class.java)?.lease?.blockBuild()
                        throw Rejected(42600)
                    }
                    response
                }
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(true)
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .cache(cacheDir?.let { Cache(it, 60L * 1024 * 1024) })
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .pingInterval(25, TimeUnit.SECONDS)
                .build()
        }
        private var legacyChecked = false
        /** Older clients could persist STORE thumbnails under private/no-cache. Keep immutable public assets. */
        @Synchronized fun discardPrivateMedia() {
            if (legacyChecked) return
            val entries = http.cache?.urls() ?: return
            while (entries.hasNext()) {
                val path = entries.next().substringAfter("://").substringAfter('/', "")
                if (path.startsWith("api/") || path.startsWith("merchant-api/")) entries.remove()
            }
            legacyChecked = true
        }
        fun diskBytes(): Long = http.cache?.size() ?: 0L
        fun clearDisk() = http.cache?.evictAll()
    }
    private fun signed(req: Request): Request {
        requireActive()
        if (!req.url.toString().startsWith(origin) || !origin.endsWith("/")) throw IOException("Invalid origin")
        val b = req.newBuilder().tag(ClubApi::class.java,this)
            .cacheControl(CacheControl.Builder().noCache().noStore().build())
            .header("X-Client-Type","APP_ANDROID").header("X-App-Version",version)
            .header("X-Workspace-Mode",mode.name)
        if (buildCode != null) b.header("X-App-Build", buildCode.toString())
        account.applyTo(b)
        if (club > 0) b.header("X-Club-Id",club.toString())
        return b.build()
    }
    private fun endpoints(client: OkHttpClient) = Retrofit.Builder().baseUrl(origin).callFactory { client.newCall(signed(it)) }
        .addConverterFactory(Json.asConverterFactory("application/json".toMediaType())).build().create(Endpoints::class.java)
    private val service by lazy { endpoints(http) }
    private val rotationService by lazy { endpoints(http.newBuilder()
        .retryOnConnectionFailure(false).callTimeout(12, TimeUnit.SECONDS).build()) }

    private fun refreshContext(refresh: String) =
        !signedIn && club == 0L && mode == Mode.PLAYER_MODE && refresh.matches(mobileRefreshFormat)

    suspend fun rotateSession(refresh: String): MobileCredentials {
        require(refreshContext(refresh))
        val value = unpack(rotationService.post(API + "auth/refresh", UUID.randomUUID().toString(), body("refreshToken" to refresh)))
        return MobileCredentials(value.str("accessToken"), value.str("refreshToken"))
    }

    suspend fun revokeRefresh(refresh: String) {
        require(refreshContext(refresh))
        val result = write(API + "auth/refresh/logout", body("refreshToken" to refresh))
        if (!result.flag("revoked")) throw IOException("无法验证会话撤销状态")
    }

    private fun revokeAuthenticatedSocket(code: Int?) {
        when (code) {
            40100 -> if (signedIn) lease?.revoke()
            42600 -> lease?.blockBuild()
        }
    }

    private fun unpack(result: retrofit2.Response<JsonObject>): JsonElement {
        if (!policyActive) { result.errorBody()?.close(); throw PolicyUnavailable() }
        val envelope = result.body() ?: result.errorBody()?.use { Json.parseToJsonElement(it.string()).jsonObject }
            ?: throw Rejected(50000)
        val code = envelope.num("code").toInt()
        // Ordinary order/workbench conflicts and resource denials are not identity revocations.
        if (code == 42600) lease?.blockBuild()
        if (!result.isSuccessful || code != 200) throw Rejected(code)
        return envelope.getValue("data")
    }
    suspend fun get(path: String) = withContext(Dispatchers.IO) {
        try { unpack(service.get(path)) }
        catch (e: Rejected) {
            // An authenticated private read can request a fresh bootstrap. Never replay a read or
            // write in this client, and never treat a wrong password or order error as session expiry.
            if (e.code == 40100 && signedIn && listOf(API + "account/", STORE, BOOSTER, MERCHANT)
                    .any(path::startsWith)) lease?.revoke()
            throw e
        }
    }

    suspend fun boosterAnnouncements(): JsonElement {
        require(signedIn && mode == Mode.BOOSTER_MODE && club > 0)
        val admission = requireNotNull(lease)
        try {
            return get(BOOSTER + "announcements")
        } catch (error: Rejected) {
            // Only this read-only on-duty probe has no order, document or password operand.
            if (error.code in setOf(40100, 40301, 40302, 40318, 40319)) admission.revoke()
            throw error
        }
    }
    suspend fun write(path: String, data: JsonObject = body(), method: String = "POST",
                      key: String = UUID.randomUUID().toString()): JsonElement {
        return unpack(when (method) {
            "POST" -> service.post(path, key, data)
            "PUT" -> service.put(path, key, data)
            "PATCH" -> service.patch(path, key, data)
            "DELETE" -> service.delete(path, key)
            else -> error(method)
        })
    }
    internal suspend fun archiveComplaint(order: Long, reason: String, image: ByteArray?, mime: String, key: String): JsonElement {
        require(signedIn && club > 0 && mode == Mode.PLAYER_MODE && order > 0 && reason.isNotBlank() && reason.length <= 1000)
        val part = image?.let {
            require(mime in setOf("image/png","image/jpeg") && it.size in 1..5*1024*1024)
            MultipartBody.Part.createFormData("file","asset",it.toRequestBody(mime.toMediaType()))
        }
        return unpack(service.archiveComplaint(API+"orders/$order/complaints?scope=archive",key,
            reason.toRequestBody("text/plain; charset=utf-8".toMediaType()),part))
    }
    suspend fun submitCard(draft: JsonObject, voice: ByteArray?, key: String): JsonElement {
        require(signedIn && mode == Mode.BOOSTER_MODE && club > 0)
        val parts = mutableListOf(MultipartBody.Part.createFormData("draft", "draft.json",
            draft.toString().toRequestBody("application/json".toMediaType())))
        if (voice != null) {
            require(voice.size in 46..864044)
            parts += MultipartBody.Part.createFormData("voice", "intro.wav", voice.toRequestBody("audio/wav".toMediaType()))
        }
        return unpack(service.card(BOOSTER+"profile/revisions", key, parts))
    }
    suspend fun upload(bytes: ByteArray, mime: String, avatar: Boolean = false, scope: String? = null): JsonElement {
        require(scope == null || scope in setOf("AVATAR","CHAT","EVIDENCE","VOICE","REVIEW"))
        val kind = scope ?: if (avatar) "AVATAR" else null
        val url = root + "media" + if (kind != null) "?scope=$kind" else ""
        return unpack(service.upload(url, UUID.randomUUID().toString(),
            MultipartBody.Part.createFormData("file","asset",bytes.toRequestBody(mime.toMediaType()))))
    }
    suspend fun uploadWithdrawalEvidence(withdrawId: Long, bytes: ByteArray, mime: String): JsonElement {
        require(mode == Mode.MERCHANT_MODE && signedIn && club > 0 && withdrawId > 0)
        require(mime in setOf("image/png", "image/jpeg") && bytes.size in 1..5*1024*1024)
        return unpack(service.upload(MERCHANT+"withdraws/$withdrawId/evidence", UUID.randomUUID().toString(),
            MultipartBody.Part.createFormData("file","asset",bytes.toRequestBody(mime.toMediaType()))))
    }
    suspend fun media(url: String): ByteArray = withContext(Dispatchers.IO) {
        val req = if (url.startsWith(origin+"media/public/")) {
            require(url.removePrefix(origin+"media/public/").matches(Regex("[a-f0-9]{64}[.](jpg|png|m4a|wav)")))
            Request.Builder().url(url).tag(ClubApi::class.java, this@ClubApi).apply {
                if (buildCode != null) header("X-App-Build", buildCode.toString())
            }.build()
        } else {
            require(url.matches(Regex("/api/v1/club/media/$club/[0-9]+")) ||
                (mode == Mode.PLAYER_MODE && club > 0 && url.matches(Regex("/api/v1/club/players/[1-9][0-9]*/voice/[1-9][0-9]*"))) ||
                (mode == Mode.MERCHANT_MODE && signedIn && club > 0 &&
                  url.matches(Regex("/merchant-api/v1/profile-reviews/[1-9][0-9]*/[1-9][0-9]*/voice"))) ||
                (mode == Mode.MERCHANT_MODE && (url.matches(Regex("/merchant-api/v1/club/media/$club/[0-9]+")) ||
                  url.matches(Regex("/merchant-api/v1/(demo/)?complaints/[0-9]+/evidence")) ||
                  (signedIn && club > 0 && url.matches(Regex("/merchant-api/v1/withdraws/[1-9][0-9]*/evidence/[1-9][0-9]*"))) ||
                  url.matches(Regex("/merchant-api/v1/players/[0-9]+/proof")))))
            signed(Request.Builder().url(origin.dropLast(1)+url).build())
        }
        var lastErr: IOException? = null
        repeat(2) {
            currentCoroutineContext().ensureActive()
            requireActive()
            try {
                return@withContext http.newCall(req).execute().use {
                    if (!it.isSuccessful) throw IOException("Media HTTP ${it.code}")
                    it.body!!.bytes().also { requireActive() }
                }
            } catch (e: IOException) {
                lastErr = e
            }
        }
        throw lastErr ?: IOException("Media")
    }
    // Only the merchant's explicitly reviewed, redacted copy. Never upload as STORE or EVIDENCE.
    suspend fun publishLicense(expected: Long, bytes: ByteArray, key: String): JsonElement {
        require(mode == Mode.MERCHANT_MODE && club > 0 && expected >= 0 && bytes.size in 1..2_097_152)
        return unpack(service.upload(MERCHANT + "license/$expected/publish?redacted=true", key,
            MultipartBody.Part.createFormData("file","disclosure.jpg",bytes.toRequestBody("image/jpeg".toMediaType()))))
    }
    fun messages() = callbackFlow<Long> {
        val socket = http.newWebSocket(signed(Request.Builder().url(origin.dropLast(1) + API + "ws/chat").build()),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (!policyActive) { webSocket.cancel(); return }
                    if (text != "PONG") trySend(Json.parseToJsonElement(text).num("conversationId"))
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    revokeAuthenticatedSocket(response?.code?.times(100))
                    close()
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    checkUpgradeClose(code, reason)
                    close()
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    checkUpgradeClose(code, reason)
                    close()
                }
            })
        supportSockets.add(socket)
        if (!policyActive) socket.cancel()
        awaitClose { supportSockets.remove(socket); socket.cancel() }
    }
    internal fun checkUpgradeClose(code: Int, reason: String) {
        if (code == 1008 && reason == "ANDROID_UPDATE_REQUIRED") lease?.blockBuild()
    }

    private val supportSockets = java.util.concurrent.ConcurrentHashMap.newKeySet<WebSocket>()
    @Volatile private var supportClosed = false
    init { lease?.bind(this) }

    // null 只接收个人队列变化，正数仅订阅该会话。0 为初始化/队列刷新信号，不表示收到正文。
    fun supportSignals(room: Long? = null) = callbackFlow<Long> {
        require(mode == Mode.MERCHANT_MODE && club > 0 && signedIn && (room == null || room > 0))
        val request = Request.Builder().url(origin.dropLast(1) + MERCHANT + "ws/chat")
        if (room != null) request.header("X-Conversation-Id", room.toString())
        val socket = http.newWebSocket(signed(request.build()), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!policyActive) { webSocket.cancel(); return }
                if (!webSocket.send("PING")) channel.close(IOException("接待握手失败"))
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!policyActive) { webSocket.cancel(); return }
                if (text == "PONG") { trySend(0L); return }
                if (text.length > 256) return
                val event = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return
                if (room == null && event.str("type") == "QUEUE") trySend(0L)
                if (room != null && event.str("type") == "MESSAGE" && event.num("conversationId") == room &&
                    event.num("messageId") > 0) trySend(event.num("messageId"))
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                checkUpgradeClose(code, reason)
                channel.close(if (code == 1008) Rejected(40302) else null)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                checkUpgradeClose(code, reason)
                channel.close(if (code == 1008) Rejected(40302) else null)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                revokeAuthenticatedSocket(response?.code?.times(100))
                channel.close(when (response?.code) {
                    401 -> Rejected(40100)
                    403 -> Rejected(40302)
                    426 -> Rejected(42600)
                    else -> IOException("接待连接中断")
                })
            }
        })
        supportSockets.add(socket)
        if (!policyActive) socket.cancel()
        awaitClose { supportSockets.remove(socket); socket.cancel() }
    }
    fun close() {
        supportClosed = true
        lease?.unbind(this)
        supportSockets.forEach { it.cancel() }
        supportSockets.clear()
        (http.dispatcher.queuedCalls()+http.dispatcher.runningCalls()).filter {
            it.request().tag(ClubApi::class.java) === this
        }.forEach { it.cancel() }
    }
}
