package io.github.kucchi0001.dideo.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 一个服务器连接对应一个 DideoClient。
 *
 * 用 OkHttp 直接写 REST 调用而不引 Retrofit：
 * 端点只有十来个，且需要在运行时切换 baseUrl（用户随时可能换服务器），
 * Retrofit 的动态 baseUrl 反而更绕。
 *
 * Cookie 手工管理：后端用签名 Cookie 做会话，OkHttp 默认不持久化，
 * 这里用内存 CookieJar 保持同一次连接内的认证状态。
 */
class DideoClient(
    @Volatile var baseUrl: String,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {

    /** 只保留内存 Cookie：App 退出即失效，符合「口令不该被长期记住」的预期 */
    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = cookieStore.getOrPut(url.host) { mutableListOf() }
            cookies.forEach { incoming ->
                list.removeAll { it.name == incoming.name }
                list.add(incoming)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            cookieStore[url.host]?.filter { it.matches(url) } ?: emptyList()
    }

    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val okHttp: OkHttpClient get() = client

    // ── 底层请求 ────────────────────────────────────────────────

    private suspend fun rawGet(path: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url(path)).get().build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw toError(response.code, body)
            body
        }
    }

    private suspend fun rawPost(path: String, payload: String? = null): String =
        withContext(Dispatchers.IO) {
            val body = (payload ?: "").toRequestBody(JSON_MEDIA)
            val request = Request.Builder().url(url(path)).post(body).build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw toError(response.code, text)
                text
            }
        }

    private fun url(path: String): String = baseUrl.trimEnd('/') + path

    private fun toError(code: Int, body: String): DideoException {
        val detail = runCatching {
            json.decodeFromString<ApiErrorBody>(body).error
        }.getOrNull()
        return DideoException(
            code = detail?.code?.ifBlank { "HTTP_$code" } ?: "HTTP_$code",
            message = detail?.message?.ifBlank { "请求失败（HTTP $code）" } ?: "请求失败（HTTP $code）",
            status = code,
        )
    }

    // ── 业务接口 ────────────────────────────────────────────────

    /** 连通性探测：健康检查 + 版本信息。连接页用它验证地址是否可用 */
    suspend fun ping(): SystemInfo {
        val text = rawGet("/api/system")
        return json.decodeFromString(text)
    }

    suspend fun authState(): AuthState =
        json.decodeFromString(rawGet("/api/auth/state"))

    suspend fun login(password: String): AuthState {
        rawPost("/api/auth/login", json.encodeToString(LoginBody.serializer(), LoginBody(password)))
        return authState()
    }

    suspend fun logout() {
        runCatching { rawPost("/api/auth/logout") }
    }

    /**
     * 随机批次。
     * @param exclude 已看过的 id，后端据此去重
     */
    suspend fun nextBatch(limit: Int = 8, exclude: Set<Int> = emptySet()): StreamBatch {
        val query = buildString {
            append("/api/stream/next?limit=").append(limit)
            if (exclude.isNotEmpty()) {
                append("&exclude=").append(exclude.joinToString(","))
            }
        }
        return json.decodeFromString(rawGet(query))
    }

    /** 单条视频：从仓库点开某条时用来构建轨迹起点 */
    suspend fun videoById(id: Int): Video =
        json.decodeFromString(rawGet("/api/videos/$id"))

    suspend fun videos(
        limit: Int = 60,
        offset: Int = 0,
        query: String? = null,
        status: String = "ok",
    ): VideoList {
        val q = buildString {
            append("/api/videos?limit=").append(limit).append("&offset=").append(offset)
            if (status.isNotBlank()) append("&status=").append(status)
            if (!query.isNullOrBlank()) append("&q=").append(java.net.URLEncoder.encode(query, "UTF-8"))
        }
        return json.decodeFromString(rawGet(q))
    }

    suspend fun reportHistory(videoId: Int, position: Double, watched: Double) {
        runCatching {
            rawPost("/api/history", json.encodeToString(HistoryBody.serializer(), HistoryBody(videoId, position, watched)))
        }
    }

    /** 绝对地址：Media3 需要完整 URL */
    fun streamUrl(video: Video): String =
        if (video.streamUrl.startsWith("http")) video.streamUrl
        else baseUrl.trimEnd('/') + video.streamUrl

    fun coverUrl(video: Video): String? = video.coverUrl?.let {
        if (it.startsWith("http")) it else baseUrl.trimEnd('/') + it
    }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}

class DideoException(
    val code: String,
    message: String,
    val status: Int = 0,
) : IOException(message)

/** 把各种网络异常翻译成人话，连接页直接展示 */
fun Throwable.toFriendlyMessage(): String = when (this) {
    is DideoException -> message ?: "请求失败"
    is UnknownHostException -> "找不到这个地址，检查 IP 或域名"
    is ConnectException -> "连接被拒绝，服务器可能没启动或端口不对"
    is SocketTimeoutException -> "连接超时，检查网络或服务器是否可达"
    else -> message ?: this::class.simpleName ?: "未知错误"
}
