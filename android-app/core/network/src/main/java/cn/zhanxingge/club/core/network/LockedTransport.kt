package cn.zhanxingge.club.core.network

import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.*
import okhttp3.CacheControl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET

/** Only the digest survives an on-duty check; no agreement text or workspace DTO leaves the core. */
internal data class ListeningProof(val club: Long, val build: Int, private val digest: String) {
    companion object {
        private fun canonical(value: JsonElement): JsonElement = when (value) {
            is JsonObject -> JsonObject(value.toSortedMap().mapValues { canonical(it.value) })
            is JsonArray -> JsonArray(value.map(::canonical))
            else -> value
        }

        fun from(init: JsonElement, build: Int): ListeningProof {
            val policy = init.androidPolicy()
            val club = init.num("lastActiveClubId")
            val data = init as? JsonObject ?: throw PolicyUnavailable()
            val clubs = data["clubs"] as? JsonArray ?: throw PolicyUnavailable()
            val joined = clubs.singleOrNull { it.num("clubId") == club }
            if (club <= 0 || policy.release.action(build) == ReleaseAction.REQUIRED ||
                init.child("maintenance")["enabled"] != JsonPrimitive(false) ||
                !init.officialVisit(club) && (joined == null || joined.str("status") != "ACTIVE" ||
                    !joined.flag("active") || !joined.flag("booster")) ||
                init.rows("identities").none { it.num("clubId") == club && it.str("mode") == Mode.BOOSTER_MODE.name })
                throw PolicyUnavailable()
            val keys = setOf("version", "maintenance", "privacyVersion", "agreement", "clubs",
                "identities", "externalPromoter", "officialExperienceClubId", "lastActiveClubId")
            val snapshot = canonical(JsonObject(data.filterKeys { it in keys }))
            val bytes = MessageDigest.getInstance("SHA-256").digest(snapshot.toString().encodeToByteArray())
            return ListeningProof(club, build, Base64.getEncoder().encodeToString(bytes))
        }
    }
}

private const val LOCKED = BOOSTER + "announcements/locked"
private const val POLICY = API + "bootstrap"
private interface LockedEndpoints {
    @GET(LOCKED) suspend fun duty(): Response<JsonObject>
    @GET(POLICY) suspend fun policy(): Response<JsonObject>
}

/** Two literal GET routes. No @Url, mutable request context, redirects, shared cache or general client. */
internal class LockedTransport(
    http: OkHttpClient, origin: String, version: String,
    private val expected: ListeningProof, sign: (Request.Builder) -> Unit
) {
    private val service = Retrofit.Builder().baseUrl(origin).callFactory { request ->
        val path = request.url.encodedPath
        val mode = when (path) {
            LOCKED -> Mode.BOOSTER_MODE
            POLICY -> Mode.PLAYER_MODE
            else -> throw PolicyUnavailable()
        }
        if (request.method != "GET" || request.url.toString() != origin + path.drop(1) ||
            http.followRedirects || http.followSslRedirects) throw PolicyUnavailable()
        val builder = request.newBuilder()
            .cacheControl(CacheControl.Builder().noCache().noStore().build())
            .header("X-Client-Type", "APP_ANDROID").header("X-App-Version", version)
            .header("X-App-Build", expected.build.toString())
            .header("X-Workspace-Mode", mode.name).header("X-Club-Id", expected.club.toString())
        sign(builder)
        http.newCall(builder.build())
    }.addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
        .build().create(LockedEndpoints::class.java)

    private fun read(result: Response<JsonObject>): JsonObject {
        if (!result.isSuccessful) {
            result.errorBody()?.close()
            throw Rejected(result.code() * 100)
        }
        val response = result.body() ?: throw PolicyUnavailable()
        val code = response.num("code")
        if (code != 200L) throw Rejected(if (code == 42600L) 42600 else 40302)
        return response["data"] as? JsonObject ?: throw PolicyUnavailable()
    }

    suspend fun policyMatches(): Boolean = ListeningProof.from(read(service.policy()), expected.build) == expected

    class Duty(val remainingMs: Long, val offers: List<DispatchWindow.Offer>)
    suspend fun duty(): Duty {
        val data = read(service.duty())
        val rows = data["offers"] as? JsonArray ?: throw PolicyUnavailable()
        val left = data.num("remainingMs")
        if (data["on"] != JsonPrimitive(true) || left <= 0L || rows.size > 100) throw PolicyUnavailable()
        return Duty(left.coerceAtMost(60_000L), rows.map { row ->
            val id = row.num("orderId")
            if (id <= 0 || row !is JsonObject) throw PolicyUnavailable()
            DispatchWindow.Offer(id.toString(), row["permitted"] == JsonPrimitive(true), row["assigned"] == JsonPrimitive(true))
        })
    }
}
