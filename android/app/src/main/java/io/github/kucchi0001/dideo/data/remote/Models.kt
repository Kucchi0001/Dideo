package io.github.kucchi0001.dideo.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 与 Web 版后端的 REST 响应结构一一对应（端点见 docs/03-api.md）。
 *
 * 命名用 @SerialName 映射后端的 camelCase，Kotlin 属性保持惯用的 camelCase 即可。
 * 所有字段都给了默认值：后端加字段、或者某条记录缺字段，都不会让整个列表解析失败。
 */

@Serializable
data class Video(
    val id: Int,
    val title: String = "",
    val filename: String = "",
    val ext: String = "",
    val relPath: String = "",
    val duration: Double? = null,
    val width: Int? = null,
    val height: Int? = null,
    val sizeBytes: Long = 0,
    val aspectRatio: Double? = null,
    val status: String = "ok",
    @SerialName("mediaState") val mediaState: String = "pending",
    @SerialName("playable") val playable: String? = null,
    val container: String? = null,
    val vcodec: String? = null,
    @SerialName("coverUrl") val coverUrl: String? = null,
    @SerialName("streamUrl") val streamUrl: String = "",
    @SerialName("rootId") val rootId: Int? = null,
) {
    val isPlayable: Boolean get() = status == "ok"
}

@Serializable
data class VideoList(
    val items: List<Video> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class StreamPool(
    val degraded: String = "none",
    val reason: String? = null,
)

@Serializable
data class StreamBatch(
    val items: List<Video> = emptyList(),
    val pool: StreamPool? = null,
)

@Serializable
data class AuthState(
    val required: Boolean = false,
    val authed: Boolean = false,
)

@Serializable
data class LoginBody(val password: String)

@Serializable
data class SystemInfo(
    val version: String = "",
    val db: SystemDb = SystemDb(),
    val storage: SystemStorage = SystemStorage(),
) {
    @Serializable
    data class SystemDb(
        @SerialName("videoCount") val videoCount: Int = 0,
        @SerialName("readyCount") val readyCount: Int = 0,
        @SerialName("pendingCount") val pendingCount: Int = 0,
    )

    @Serializable
    data class SystemStorage(
        @SerialName("coversBytes") val coversBytes: Long = 0,
    )
}

@Serializable
data class HistoryBody(
    @SerialName("videoId") val videoId: Int,
    val position: Double = 0.0,
    val watched: Double = 0.0,
)

/** 后端统一错误体：{"error": {"code": "...", "message": "..."}} */
@Serializable
data class ApiErrorBody(val error: ApiErrorDetail? = null)

@Serializable
data class ApiErrorDetail(
    val code: String = "",
    val message: String = "",
)