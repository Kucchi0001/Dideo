package io.github.kucchi0001.dideo.ui.connect

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kucchi0001.dideo.DideoApp
import io.github.kucchi0001.dideo.data.discovery.DiscoveredServer
import io.github.kucchi0001.dideo.data.discovery.MdnsDiscovery
import io.github.kucchi0001.dideo.data.discovery.discoverOnce
import io.github.kucchi0001.dideo.data.remote.DideoClient
import io.github.kucchi0001.dideo.data.remote.SystemInfo
import io.github.kucchi0001.dideo.data.remote.toFriendlyMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 连接页的完整状态机 */
sealed interface ConnectUiState {
    /** 正在读上次保存的地址（App 刚启动的那一瞬） */
    data object Booting : ConnectUiState

    /** 无历史记录，等用户输入 */
    data class Idle(
        val input: String = "",
        val error: String? = null,
        /** 局域网里搜到的服务器 */
        val discovered: List<DiscoveredServer> = emptyList(),
        val searching: Boolean = false,
        val searched: Boolean = false,
    ) : ConnectUiState

    data class Connecting(val input: String) : ConnectUiState

    /** 连接成功，交给上层跳到播放页 */
    data class Connected(
        val baseUrl: String,
        val info: SystemInfo,
    ) : ConnectUiState

    /** 服务器要求口令，等用户输入 */
    data class NeedPassword(
        val baseUrl: String,
        val password: String = "",
        val error: String? = null,
        val submitting: Boolean = false,
    ) : ConnectUiState

    /** 上次记住的服务器连不上，但地址还在，可以重试或改 */
    data class Failed(
        val input: String,
        val error: String,
        val hadSaved: Boolean,
    ) : ConnectUiState
}

class ConnectionViewModel(app: Application) : AndroidViewModel(app) {

    private val store = (app as DideoApp).serverStore
    private val _state = MutableStateFlow<ConnectUiState>(ConnectUiState.Booting)
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = store.baseUrl.first()
            if (saved.isNullOrBlank()) {
                _state.value = ConnectUiState.Idle()
            } else {
                // 有历史记录就直接试一次，成功的话用户完全看不到连接页
                attempt(saved, hadSaved = true, remember = false)
            }
        }
    }

    private val discovery = MdnsDiscovery(app)

    /**
     * 扫一次局域网。
     *
     * Docker 部署时组播出不了容器，多半搜不到 —— 这是预期行为，
     * 所以搜完无论有没有结果，都只是把 searched 置为 true 让界面给出提示，
     * 手动输入始终可用。
     */
    fun searchLan() {
        val current = _state.value as? ConnectUiState.Idle ?: return
        if (current.searching) return
        _state.value = current.copy(searching = true, searched = false)
        viewModelScope.launch {
            val found = runCatching { discovery.discoverOnce(4000) }.getOrDefault(emptyList())
            val s = _state.value as? ConnectUiState.Idle ?: return@launch
            _state.value = s.copy(discovered = found, searching = false, searched = true)
        }
    }

    /** 用户点了搜索列表里的某一台 */
    fun pickDiscovered(server: DiscoveredServer) {
        val current = _state.value as? ConnectUiState.Idle ?: return
        _state.value = current.copy(input = server.baseUrl)
        viewModelScope.launch { attempt(server.baseUrl, hadSaved = false, remember = true) }
    }

    fun onInputChange(text: String) {
        val current = _state.value
        if (current is ConnectUiState.Idle) {
            _state.value = current.copy(input = text, error = null)
        } else if (current is ConnectUiState.Failed) {
            _state.value = ConnectUiState.Idle(input = text)
        }
    }

    fun connect() {
        val current = _state.value
        val raw = when (current) {
            is ConnectUiState.Idle -> current.input
            is ConnectUiState.Failed -> current.input
            else -> return
        }
        val normalized = normalizeServerUrl(raw)
        if (normalized == null) {
            _state.value = ConnectUiState.Idle(raw, "请输入服务器地址，例如 192.168.1.10:2400")
            return
        }
        viewModelScope.launch { attempt(normalized, hadSaved = false, remember = true) }
    }

    private var pendingClient: DideoClient? = null
    private var pendingInfo: SystemInfo? = null

    fun onPasswordChange(text: String) {
        val s = _state.value as? ConnectUiState.NeedPassword ?: return
        _state.value = s.copy(password = text, error = null)
    }

    /** 提交口令 */
    fun submitPassword() {
        val s = _state.value as? ConnectUiState.NeedPassword ?: return
        val client = pendingClient ?: return
        if (s.password.isBlank()) {
            _state.value = s.copy(error = "请输入口令")
            return
        }
        _state.value = s.copy(submitting = true, error = null)
        viewModelScope.launch {
            runCatching { client.login(s.password) }
                .onSuccess { auth ->
                    if (!auth.authed) {
                        _state.value = s.copy(submitting = false, error = "口令不正确")
                        return@onSuccess
                    }
                    store.save(s.baseUrl, s.baseUrl.removePrefix("http://"))
                    val info = pendingInfo ?: runCatching { client.ping() }.getOrNull()
                    if (info != null) {
                        _state.value = ConnectUiState.Connected(s.baseUrl, info)
                    } else {
                        _state.value = s.copy(submitting = false, error = "已登录但读取不到服务器信息")
                    }
                }
                .onFailure { e ->
                    _state.value = s.copy(submitting = false, error = e.toFriendlyMessage())
                }
        }
    }

    /** 从失败态重试 */
    fun retry() {
        val current = _state.value as? ConnectUiState.Failed ?: return
        viewModelScope.launch { attempt(current.input, hadSaved = current.hadSaved, remember = true) }
    }

    /** 换一台服务器：清掉记住的地址，回到输入态 */
    fun forget() {
        store.clear()
        _state.value = ConnectUiState.Idle()
    }

    private suspend fun attempt(baseUrl: String, hadSaved: Boolean, remember: Boolean) {
        _state.value = ConnectUiState.Connecting(baseUrl)
        val client = DideoClient(baseUrl)

        // 顺序很重要：/api/auth/state 永远公开，而 /api/system 在配置了口令时
        // 会直接 401。先 ping 的话，需要口令的服务器会被误判成「连不上」。
        val auth = runCatching { client.authState() }.getOrNull()
        if (auth?.required == true && !auth.authed) {
            pendingClient = client
            pendingInfo = null
            _state.value = ConnectUiState.NeedPassword(baseUrl)
            return@attempt
        }

        runCatching { client.ping() }
            .onSuccess { info ->
                if (remember) store.save(baseUrl, displayNameOf(baseUrl))
                _state.value = ConnectUiState.Connected(baseUrl, info)
            }
            .onFailure { throwable ->
                _state.value = ConnectUiState.Failed(
                    input = baseUrl,
                    error = throwable.toFriendlyMessage(),
                    hadSaved = hadSaved,
                )
            }
    }

    private fun displayNameOf(baseUrl: String): String =
        baseUrl.removePrefix("http://").removePrefix("https://")
}

/**
 * 把用户的输入补成完整 baseUrl。
 *
 * 接受：`192.168.1.10`、`192.168.1.10:2400`、`nas.local:2400`、
 *      `http://192.168.1.10:2400`、`[::1]:2400`、`https://…`
 *
 * 端口策略分两种，不能一刀切：
 *  - http / 裸地址  → 缺省补 2400（Dideo 自己的默认端口，用户少打一次）
 *  - https          → 不补端口，交给 443（走反向代理的场景）
 *
 * IPv6 必须加方括号，否则 `fe80::1:2400` 无法解析 ——
 * mDNS 解析出来的地址经常是 IPv6，这条不是理论问题。
 */
internal fun normalizeServerUrl(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null

    // 顺序很关键：先剥 scheme 再 trim 斜杠。
    // 反过来做的话，"http://" 会先被 trimEnd('/') 变成 "http:"，
    // scheme 识别就失效了，最后拼出 "http://http:2400" 这种东西。
    val hasScheme = text.startsWith("http://") || text.startsWith("https://")
    val scheme = if (text.startsWith("https://")) "https://" else "http://"
    val rest = (if (hasScheme) text.removePrefix(scheme) else text).trim('/')
    if (rest.isBlank()) return null

    val hostPart = rest.substringBefore('/')
    val tailPath = rest.substring(hostPart.length)
    if (hostPart.isBlank()) return null
    // 主机部分必须含至少一个字母或数字，挡住 ":" "//" 这类残渣
    if (hostPart.none { it.isLetterOrDigit() }) return null

    val (host, port) = splitHostPort(hostPart)
    if (host.isBlank()) return null

    // 含冒号且不是已方括号化的，说明是裸 IPv6
    val finalHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host

    return when {
        port != null -> "$scheme$finalHost:$port$tailPath"
        scheme == "https://" -> "$scheme$finalHost$tailPath"
        else -> "$scheme$finalHost:2400$tailPath"
    }
}

/**
 * 拆 host 与 port，兼容 `[::1]:2400`、`fe80::1`、`nas.local:2400` 三种形态。
 * port 为 null 表示用户没写。
 */
private fun splitHostPort(hostPart: String): Pair<String, String?> {
    if (hostPart.startsWith("[")) {
        val close = hostPart.indexOf(']')
        if (close > 0) {
            val host = hostPart.substring(1, close)
            val after = hostPart.substring(close + 1)
            val port = after.removePrefix(":").takeIf { after.startsWith(":") && it.isNotBlank() }
            return host to port
        }
        // 只有半边方括号，当成裸地址处理
        return hostPart.trim('[', ']') to null
    }
    return when (hostPart.count { it == ':' }) {
        1 -> {
            val h = hostPart.substringBefore(':')
            val p = hostPart.substringAfter(':')
            h to p.ifBlank { null }
        }
        // 0 个（普通域名/IPv4）或 ≥2 个（裸 IPv6）
        else -> hostPart to null
    }
}