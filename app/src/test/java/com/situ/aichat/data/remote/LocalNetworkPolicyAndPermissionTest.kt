package com.situ.aichat.data.remote

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1：主机三态分类（LOOPBACK / LOCAL_NETWORK / PUBLIC）、URL 准入判定与
 * Android 17+ `LocalNetworkPermission.isRequiredOnDevice` 规格反推纯 JVM 测试（覆盖 E1 / E4 / E11）。
 */
class LocalNetworkPolicyAndPermissionTest {

    @Test
    fun classifyHost_loopbackFamily_returnsLoopback() {
        val cases = listOf(
            "localhost",
            "LOCALHOST",
            "localhost.",
            "api.localhost",
            "api.localhost.",
            "sub.api.localhost",
            "127.0.0.1",
            "127.255.255.254",
            "::1",
            "[::1]",
            "0:0:0:0:0:0:0:1",
            "[0:0:0:0:0:0:0:1]",
            "::ffff:127.0.0.1",
            "[::ffff:127.0.0.1]",
            "::ffff:7f00:0001",
        )
        for (host in cases) {
            assertEquals("host=$host", HostNetworkScope.LOOPBACK, LocalNetworkPolicy.classifyHost(host))
        }
    }

    @Test
    fun classifyHost_localNetworkFamily_returnsLocalNetwork() {
        val cases = listOf(
            // RFC1918
            "10.0.0.1",
            "10.255.255.254",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.0.1",
            "192.168.1.10",
            // Link-Local / CGNAT / Multicast / Broadcast
            "169.254.0.1",
            "169.254.255.254",
            "100.64.0.1",
            "100.127.255.254",
            "224.0.0.1",
            "239.255.255.250",
            "255.255.255.255",
            // mDNS（含标准 FQDN 尾随单点）
            "ollama.local",
            "ollama.local.",
            "my-mac.local",
            "NAS.LOCAL",
            "NAS.LOCAL.",
            // IPv6 Link-Local / ULA / Multicast / IPv4-mapped private
            "fe80::1",
            "[fe80::1%wlan0]",
            "[fe80::1%25wlan0]",
            "febf::1234",
            "fc00::1",
            "[fd00::1]",
            "fd12:3456:789a::1",
            "ff02::1",
            "[ff02::1%eth0]",
            "::ffff:192.168.1.5",
            "[::ffff:192.168.1.5]",
            "::ffff:10.0.0.2",
            "::ffff:172.16.5.4",
            "::ffff:100.64.0.9",
        )
        for (host in cases) {
            assertEquals("host=$host", HostNetworkScope.LOCAL_NETWORK, LocalNetworkPolicy.classifyHost(host))
        }
    }

    @Test
    fun classifyHost_publicAndNearMissAndMalformed_returnsPublic() {
        val cases = listOf(
            null,
            "",
            "   ",
            "api.deepseek.com",
            "openrouter.ai",
            // 严禁误判 fc/fd 开头的公网域名为 IPv6 ULA
            "fc.example.com",
            "fd-api.com",
            "fd.example.com",
            "fe80.example.com",
            // 临近私网边界
            "172.15.255.255",
            "172.32.0.1",
            "100.63.255.255",
            "100.128.0.1",
            "169.253.0.1",
            "169.255.0.1",
            "192.167.1.1",
            "192.169.1.1",
            "11.0.0.1",
            "126.0.0.1",
            "128.0.0.1",
            "223.255.255.255",
            "240.0.0.1",
            "8.8.8.8",
            // 越界/非法 IPv4（含前导零八进制歧义）
            "192.168.1.999",
            "192.168.1.256",
            "192.168.1.-1",
            "192.168.1",
            "192.168.1.1.1",
            "010.0.0.1",
            "0177.0.0.1",
            "0192.168.1.1",
            "192.168.001.1",
            "::ffff:010.0.0.1",
            "192.168.1.1.",
            // 非法 mDNS / localhost（含空 label 与双尾点）
            ".local",
            ".local.",
            "a..local",
            "a..local.",
            "ollama.local..",
            ".localhost",
            ".localhost.",
            "localhost..",
            "a..localhost",
            "local",
            // 公网 IPv6 与畸形 IPv6
            "2001:4860:4860::8888",
            "[2606:4700:4700::1111]",
            "::ffff:8.8.8.8",
            "[::ffff:172.32.0.1]",
            "fe7f::1",
            "fec0::1",
            "fbff::1",
            "fe00::1",
            "[::1",
            "::1]",
            "[192.168.1.1]",
            "1::2::3",
            "1:::2",
            "1:2:3:4:5:6:7:8:9",
            "gggg::1",
        )
        for (host in cases) {
            assertEquals("host=$host", HostNetworkScope.PUBLIC, LocalNetworkPolicy.classifyHost(host))
        }
    }

    @Test
    fun isAllowedApiBaseUrl_enforcesHttpsForPublicAndAllowsHttpForLocalAndLoopback() {
        // 公网 HTTPS 允许
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("https://api.deepseek.com/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("https://openrouter.ai/api/v1#"))
        // 公网 HTTP 禁止
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://api.deepseek.com/v1"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://fc.example.com/v1"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://fd-api.com/v1"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://172.32.0.1:11434/v1"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://100.128.0.1:11434/v1"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://010.0.0.1:11434/v1"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://0177.0.0.1:11434/v1"))
        // 局域网与回环 HTTP / HTTPS 均允许
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://192.168.1.10:11434/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("https://192.168.1.10:11434/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://10.0.0.5:8000"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://172.16.0.8:1234/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://100.64.0.12:11434"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://ollama.local:11434/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://localhost:11434/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://127.0.0.1:11434/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://[::1]:11434/v1"))
        assertTrue(LocalNetworkPolicy.isAllowedApiBaseUrl("http://[fd00::1]:11434/v1"))
        // 非法 / 空态 / 缺 host / 非 http(s)
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl(""))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("   "))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("https://#"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("ftp://192.168.1.10/v1"))
        assertFalse(LocalNetworkPolicy.isAllowedApiBaseUrl("http://192.168.1.10 bad/v1"))
    }

    @Test
    fun isLocalPlainHttpUrl_andRequiresLocalNetworkPermission_matchSpec() {
        // 局域网明文 HTTP：是本地明文 + 需要局域网权限
        assertTrue(LocalNetworkPolicy.isLocalPlainHttpUrl("http://192.168.1.10:11434/v1"))
        assertTrue(LocalNetworkPolicy.requiresLocalNetworkPermission("http://192.168.1.10:11434/v1"))
        // 局域网 HTTPS：非明文 + 仍需局域网权限
        assertFalse(LocalNetworkPolicy.isLocalPlainHttpUrl("https://ollama.local/v1"))
        assertTrue(LocalNetworkPolicy.requiresLocalNetworkPermission("https://ollama.local/v1"))
        // 本机回环 HTTP：是本地明文 + 无需局域网权限（B3）
        assertTrue(LocalNetworkPolicy.isLocalPlainHttpUrl("http://localhost:11434/v1"))
        assertFalse(LocalNetworkPolicy.requiresLocalNetworkPermission("http://localhost:11434/v1"))
        assertTrue(LocalNetworkPolicy.isLocalPlainHttpUrl("http://127.0.0.1:11434/v1"))
        assertFalse(LocalNetworkPolicy.requiresLocalNetworkPermission("http://127.0.0.1:11434/v1"))
        assertTrue(LocalNetworkPolicy.isLocalPlainHttpUrl("http://[::1]:11434/v1"))
        assertFalse(LocalNetworkPolicy.requiresLocalNetworkPermission("http://[::1]:11434/v1"))
        // 公网 URL：均 false
        assertFalse(LocalNetworkPolicy.isLocalPlainHttpUrl("https://api.deepseek.com/v1"))
        assertFalse(LocalNetworkPolicy.isLocalPlainHttpUrl("http://api.deepseek.com/v1"))
        assertFalse(LocalNetworkPolicy.requiresLocalNetworkPermission("https://api.deepseek.com/v1"))
        assertFalse(LocalNetworkPolicy.requiresLocalNetworkPermission("http://api.deepseek.com/v1"))
        // 非法 URL：安全降级不抛异常（E11）
        assertNull(LocalNetworkPolicy.hostOfUrl("https://#"))
        assertEquals(HostNetworkScope.PUBLIC, LocalNetworkPolicy.classifyUrl("http://bad url"))
        assertFalse(LocalNetworkPolicy.isLocalPlainHttpUrl("http://"))
        assertFalse(LocalNetworkPolicy.requiresLocalNetworkPermission("not-a-url"))
    }

    @Test
    fun localNetworkPermission_sdkThresholdLockedAtApi37() {
        assertEquals(37, LocalNetworkPermission.MIN_SDK)
        assertEquals(Build.VERSION_CODES.CINNAMON_BUN, LocalNetworkPermission.MIN_SDK)
        assertEquals("android.permission.ACCESS_LOCAL_NETWORK", LocalNetworkPermission.PERMISSION)
        assertFalse(LocalNetworkPermission.isRequiredOnDevice(sdkInt = 34))
        assertFalse(LocalNetworkPermission.isRequiredOnDevice(sdkInt = 36))
        assertTrue(LocalNetworkPermission.isRequiredOnDevice(sdkInt = 37))
        assertTrue(LocalNetworkPermission.isRequiredOnDevice(sdkInt = 38))
    }
}
