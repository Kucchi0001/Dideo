package io.github.kucchi0001.dideo.ui.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 服务器地址归一化。
 *
 * 这层逻辑不联网、不碰 Android，却决定了「用户到底要打几个字」，
 * 而且 IPv6 一旦处理错，出错方式是连不上却看不出原因 —— 值得钉死。
 */
class ServerUrlNormalizeTest {

    @Test
    fun `空的或纯空白返回 null`() {
        assertNull(normalizeServerUrl(""))
        assertNull(normalizeServerUrl("   "))
        assertNull(normalizeServerUrl("http://"))
        assertNull(normalizeServerUrl("//"))
    }

    @Test
    fun `裸 IPv4 补默认端口 2400`() {
        assertEquals("http://192.168.1.10:2400", normalizeServerUrl("192.168.1.10"))
    }

    @Test
    fun `写了端口就尊重用户的端口`() {
        assertEquals("http://192.168.1.10:2900", normalizeServerUrl("192.168.1.10:2900"))
        assertEquals("http://192.168.1.10:80", normalizeServerUrl("192.168.1.10:80"))
    }

    @Test
    fun `主机名同样处理`() {
        assertEquals("http://nas.local:2400", normalizeServerUrl("nas.local"))
        assertEquals("http://nas.local:8080", normalizeServerUrl("nas.local:8080"))
    }

    @Test
    fun `已有 scheme 时保留，只补缺失的端口`() {
        assertEquals("http://192.168.1.10:2400", normalizeServerUrl("http://192.168.1.10"))
        assertEquals("http://192.168.1.10:2400", normalizeServerUrl("http://192.168.1.10:2400"))
    }

    @Test
    fun `https 不补端口，交给 443`() {
        // 走反向代理的部署，硬塞 2400 会直接连不上
        assertEquals("https://dideo.example.com", normalizeServerUrl("https://dideo.example.com"))
        assertEquals(
            "https://dideo.example.com:8443",
            normalizeServerUrl("https://dideo.example.com:8443"),
        )
    }

    @Test
    fun `尾部斜杠被去掉`() {
        assertEquals("http://192.168.1.10:2400", normalizeServerUrl("192.168.1.10/"))
        assertEquals("http://192.168.1.10:2400", normalizeServerUrl("http://192.168.1.10/"))
    }

    @Test
    fun `路径保留`() {
        assertEquals("http://example.com:2400/dideo", normalizeServerUrl("example.com/dideo"))
    }

    @Test
    fun `IPv6 必须加方括号`() {
        // 这是修复前的真 bug：会被拼成 http://fe80::1:2400:2400
        assertEquals("http://[fe80::1]:2400", normalizeServerUrl("fe80::1"))
        assertEquals("http://[fe80::1]:2400", normalizeServerUrl("[fe80::1]"))
        assertEquals("http://[fe80::1]:2910", normalizeServerUrl("[fe80::1]:2910"))
    }

    @Test
    fun `IPv6 全零地址`() {
        assertEquals("http://[::1]:2400", normalizeServerUrl("::1"))
        assertEquals("http://[::1]:2400", normalizeServerUrl("[::1]"))
        assertEquals("http://[::1]:2910", normalizeServerUrl("[::1]:2910"))
    }

    @Test
    fun `前后空白被吃掉`() {
        assertEquals("http://192.168.1.10:2400", normalizeServerUrl("  192.168.1.10  "))
    }

    @Test
    fun `结果总是能解析成合法 http URL`() {
        val inputs = listOf(
            "192.168.1.10",
            "192.168.1.10:2900",
            "nas.local",
            "https://example.com",
            "fe80::1",
            "[::1]:2400",
        )
        inputs.forEach { raw ->
            val url = normalizeServerUrl(raw)!!
            // 用 JDK 的 URI 反证一遍：主机不能为空，端口不能是 0
            val uri = java.net.URI(url)
            assert(uri.host?.isNotEmpty() == true) { "$raw -> $url 解析不出 host" }
            assert(uri.port == -1 || uri.port in 1..65535) { "$raw -> $url 端口非法" }
        }
    }
}
