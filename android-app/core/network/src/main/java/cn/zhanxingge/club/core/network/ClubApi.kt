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

// 每个账号、工作台和店铺使用不可变的请求上下文；切换时仅释放旧会话请求，保留共用连接池。
class ClubApi(
    private val origin: String,
    private val version: String,
    private val token: String = "",
    val club: Long = 0,
    val mode: Mode = Mode.PLAYER_MODE
) {
    val signedIn get() = token.isNotEmpty()
    internal val playerSession get() = signedIn && !supportClosed && club > 0 && mode == Mode.PLAYER_MODE
    internal val localCashier get() = origin.matches(Regex("http://127[.]0[.]0[.]1:[1-9][0-9]{0,4}/")) &&
        origin.substringAfterLast(':').dropLast(1).toInt() <= 65535
    fun currentBossId(profileValue: String): String? = profileValue.takeIf {
        signedIn && !supportClosed && club > 0 && mode == Mode.PLAYER_MODE &&
            it.length in 7..8 && it.all { digit -> digit in '0'..'9' }
    }
    internal val canSearch get() = !supportClosed && club > 0 && mode == Mode.PLAYER_MODE
    internal fun localSearchScope(namespace: String): String {
        if (!signedIn && namespace.isEmpty()) return ""
        if (!signedIn || !namespace.matches(Regex("[a-f0-9]{64}"))) throw Rejected(40301)
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest("$origin|$club|$namespace".encodeToByteArray())
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
    val root get() = mode.prefix
    fun at(id: Long, workspace: Mode = Mode.PLAYER_MODE) = ClubApi(origin, version, token, id, workspace)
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
        if (!req.url.toString().startsWith(origin) || !origin.endsWith("/")) throw IOException("Invalid origin")
        val b = req.newBuilder().tag(ClubApi::class.java,this)
            .cacheControl(CacheControl.Builder().noCache().noStore().build())
            .header("X-Client-Type","APP_ANDROID").header("X-App-Version",version)
            .header("X-Workspace-Mode",mode.name)
        if (signedIn) b.header("Authorization","Bearer $token")
        if (club > 0) b.header("X-Club-Id",club.toString())
        return b.build()
    }
    private val service by lazy { Retrofit.Builder().baseUrl(origin).callFactory { http.newCall(signed(it)) }
        .addConverterFactory(Json.asConverterFactory("application/json".toMediaType())).build().create(Endpoints::class.java) }

    private fun unpack(result: retrofit2.Response<JsonObject>): JsonElement {
        val envelope = result.body() ?: result.errorBody()?.use { Json.parseToJsonElement(it.string()).jsonObject }
            ?: throw Rejected(50000)
        val code = envelope.num("code").toInt()
        if (!result.isSuccessful || code != 200) throw Rejected(code)
        return envelope.getValue("data")
    }
    suspend fun get(path: String) = withContext(Dispatchers.IO) { unpack(service.get(path)) }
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
            Request.Builder().url(url).build()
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
            try {
                return@withContext http.newCall(req).execute().use {
                    if (!it.isSuccessful) throw IOException("Media HTTP ${it.code}")
                    it.body!!.bytes()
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
                    if (text != "PONG") trySend(Json.parseToJsonElement(text).num("conversationId"))
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { close() }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { close() }
            })
        awaitClose { socket.cancel() }
    }
    private val supportSockets = java.util.concurrent.ConcurrentHashMap.newKeySet<WebSocket>()
    @Volatile private var supportClosed = false

    // null 只接收个人队列变化，正数仅订阅该会话。0 为初始化/队列刷新信号，不表示收到正文。
    fun supportSignals(room: Long? = null) = callbackFlow<Long> {
        require(mode == Mode.MERCHANT_MODE && club > 0 && signedIn && (room == null || room > 0))
        val request = Request.Builder().url(origin.dropLast(1) + MERCHANT + "ws/chat")
        if (room != null) request.header("X-Conversation-Id", room.toString())
        val socket = http.newWebSocket(signed(request.build()), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!webSocket.send("PING")) channel.close(IOException("接待握手失败"))
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text == "PONG") { trySend(0L); return }
                if (text.length > 256) return
                val event = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return
                if (room == null && event.str("type") == "QUEUE") trySend(0L)
                if (room != null && event.str("type") == "MESSAGE" && event.num("conversationId") == room &&
                    event.num("messageId") > 0) trySend(event.num("messageId"))
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                channel.close(if (code == 1008) Rejected(40302) else null)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                channel.close(if (code == 1008) Rejected(40302) else null)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                channel.close(if (response?.code == 401 || response?.code == 403) Rejected(40302) else IOException("接待连接中断"))
            }
        })
        supportSockets.add(socket)
        if (supportClosed) socket.cancel()
        awaitClose { supportSockets.remove(socket); socket.cancel() }
    }
    fun close() {
        supportClosed = true
        supportSockets.forEach { it.cancel() }
        supportSockets.clear()
        (http.dispatcher.queuedCalls()+http.dispatcher.runningCalls()).filter {
            it.request().tag(ClubApi::class.java) === this
        }.forEach { it.cancel() }
    }
}
