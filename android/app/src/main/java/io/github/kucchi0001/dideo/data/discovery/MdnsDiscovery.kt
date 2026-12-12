package io.github.kucchi0001.dideo.data.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * 局域网里能连的 Dideo 服务器。
 *
 * @param name    广播时带的实例名，如 "Dideo@nas"
 * @param host    解析出的 IP
 * @param port    端口
 */
data class DiscoveredServer(
    val name: String,
    val host: String,
    val port: Int,
) {
    val baseUrl: String get() = "http://$host:$port"
}

/**
 * 基于系统 NsdManager 的 DNS-SD 发现。
 *
 * 只需要 `CHANGE_WIFI_MULTICAST_STATE` 权限（清单里已声明），
 * 不需要位置权限 —— 这点比扫描整个网段干净得多。
 *
 * **注意**：Docker 默认 bridge 网络不转发组播，所以用 Docker 部署时
 * 这里通常什么也搜不到，属于预期。手动输入 IP 仍然是主路径。
 */
class MdnsDiscovery(private val context: Context) {

    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    /**
     * 持续发现，直到收集器取消。
     *
     * Android 的 NsdManager 同时只允许一个进行中的 discover，
     * 所以调用方要保证同一时刻只有一个收集者。
     */
    fun discover(timeoutMs: Long = 4000): Flow<DiscoveredServer> = callbackFlow {
        val manager = nsdManager
        if (manager == null) {
            close()
            return@callbackFlow
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceType?.startsWith(SERVICE_TYPE) != true) return
                manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val host = serviceInfo.host?.hostAddress ?: return
                        trySend(
                            DiscoveredServer(
                                name = serviceInfo.serviceName ?: host,
                                host = host.trimStart('[').trimEnd(']'),
                                port = serviceInfo.port,
                            ),
                        )
                    }
                })
            }

            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }

        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: IllegalArgumentException) {
            // 已有发现在进行中，或 manifest 缺权限
            close(e)
            return@callbackFlow
        }

        awaitClose {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
    }

    private companion object {
        /** 和服务端 mdns.py 里的类型一致，注意结尾的点 */
        const val SERVICE_TYPE = "_dideo._tcp."
    }
}

/**
 * 跑一次发现，收集到超时为止。
 *
 * `withTimeoutOrNull` 会取消 collect，从而触发 callbackFlow 的 awaitClose
 * 停掉 NsdManager 的发现 —— 这一点很关键，不取消的话下次调用会
 * 抛「已有发现在进行中」。
 */
suspend fun MdnsDiscovery.discoverOnce(timeoutMs: Long = 4000): List<DiscoveredServer> {
    val found = mutableListOf<DiscoveredServer>()
    kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
        discover().collect { server ->
            if (found.none { it.baseUrl == server.baseUrl }) found.add(server)
        }
    }
    return found.toList()
}
