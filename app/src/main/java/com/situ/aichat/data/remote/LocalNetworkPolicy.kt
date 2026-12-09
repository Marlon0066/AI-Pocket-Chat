package com.situ.aichat.data.remote

import java.net.URI

enum class HostNetworkScope {
    /** 本机回环：localhost / *.localhost / 127.0.0.0/8 / ::1 / ::ffff:127.x.x.x。允许 http，无需 ACCESS_LOCAL_NETWORK。 */
    LOOPBACK,
    /** 本地局域网：RFC1918 / 169.254/16 / 100.64/10 / 224/4 / 255.255.255.255 / fe80::/10 / fc00::/7 / ff00::/8 / *.local。允许 http，Android 17+ 需 ACCESS_LOCAL_NETWORK。 */
    LOCAL_NETWORK,
    /** 公网及非法主机：必须 https，无需 ACCESS_LOCAL_NETWORK。 */
    PUBLIC,
}

/**
 * 主机三态分类与 API URL 准入规则单源（性能卷三 · Android 17 `ACCESS_LOCAL_NETWORK` 适配）。
 * 纯字符串与数值解析，绝不发起任何 DNS / 网络调用、绝不触碰 Android Context。
 */
object LocalNetworkPolicy {

    fun classifyHost(rawHost: String?): HostNetworkScope {
        val trimmed = rawHost?.trim()?.lowercase() ?: return HostNetworkScope.PUBLIC
        if (trimmed.isEmpty()) return HostNetworkScope.PUBLIC
        val open = trimmed.startsWith("[")
        val close = trimmed.endsWith("]")
        if (open != close) return HostNetworkScope.PUBLIC
        val h = trimmed.removePrefix("[").removeSuffix("]").substringBefore('%')
        if (h.isEmpty() || (open && ':' !in h)) return HostNetworkScope.PUBLIC

        if (':' in h) {
            val groups = parseIpv6(h) ?: return HostNetworkScope.PUBLIC
            return classifyIpv6(groups)
        }
        parseIpv4(h)?.let { (a, b, c, d) -> return classifyIpv4(a, b, c, d) }

        val domain = if (h.endsWith('.') && !h.endsWith("..")) h.dropLast(1) else h
        if (domain.isEmpty() || domain.startsWith('.') || ".." in domain) return HostNetworkScope.PUBLIC
        if (domain == "localhost" || (domain.endsWith(".localhost") && domain.length > ".localhost".length)) {
            return HostNetworkScope.LOOPBACK
        }
        if (domain.endsWith(".local") && domain.length > ".local".length) {
            return HostNetworkScope.LOCAL_NETWORK
        }
        return HostNetworkScope.PUBLIC
    }

    fun hostOfUrl(rawUrl: String): String? {
        val uri = parseHttpUri(rawUrl) ?: return null
        return uri.host?.takeIf { it.isNotBlank() }
    }

    fun classifyUrl(rawUrl: String): HostNetworkScope =
        hostOfUrl(rawUrl)?.let(::classifyHost) ?: HostNetworkScope.PUBLIC

    fun isAllowedApiBaseUrl(rawUrl: String): Boolean {
        val uri = parseHttpUri(rawUrl) ?: return false
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return false
        return uri.scheme.equals("https", ignoreCase = true) || classifyHost(host) != HostNetworkScope.PUBLIC
    }

    fun isLocalPlainHttpUrl(rawUrl: String): Boolean {
        val uri = parseHttpUri(rawUrl) ?: return false
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return false
        return uri.scheme.equals("http", ignoreCase = true) && classifyHost(host) != HostNetworkScope.PUBLIC
    }

    fun requiresLocalNetworkPermission(rawUrl: String): Boolean =
        hostOfUrl(rawUrl)?.let { classifyHost(it) == HostNetworkScope.LOCAL_NETWORK } == true

    private fun parseHttpUri(rawUrl: String): URI? {
        val s = rawUrl.trim().trimEnd('#').trim()
        if (s.isEmpty()) return null
        val uri = runCatching { URI(s) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        return if (scheme == "http" || scheme == "https") uri else null
    }

    private fun classifyIpv4(a: Int, b: Int, c: Int, d: Int): HostNetworkScope = when {
        a == 127 -> HostNetworkScope.LOOPBACK
        a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) -> HostNetworkScope.LOCAL_NETWORK
        (a == 169 && b == 254) || (a == 100 && b in 64..127) -> HostNetworkScope.LOCAL_NETWORK
        a in 224..239 || (a == 255 && b == 255 && c == 255 && d == 255) -> HostNetworkScope.LOCAL_NETWORK
        else -> HostNetworkScope.PUBLIC
    }

    private fun classifyIpv6(g: IntArray): HostNetworkScope {
        val prefixZero = g[0] == 0 && g[1] == 0 && g[2] == 0 && g[3] == 0 && g[4] == 0
        if (prefixZero && g[5] == 0 && g[6] == 0 && g[7] == 1) return HostNetworkScope.LOOPBACK
        if (prefixZero && g[5] == 0xffff) {
            return classifyIpv4((g[6] ushr 8) and 0xff, g[6] and 0xff, (g[7] ushr 8) and 0xff, g[7] and 0xff)
        }
        return when (g[0]) {
            in 0xfe80..0xfebf, in 0xfc00..0xfdff, in 0xff00..0xffff -> HostNetworkScope.LOCAL_NETWORK
            else -> HostNetworkScope.PUBLIC
        }
    }

    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            // 拒收带前导零的段（如 010.0.0.1 / 0177.0.0.1），杜绝八进制歧义绕过公网明文拦截。
            if (p.isEmpty() || p.length > 3 || (p.length > 1 && p[0] == '0') || p.any { it !in '0'..'9' }) return null
            val v = p.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v
        }
        return out
    }

    private fun parseIpv6(raw: String): IntArray? {
        val normalized = if ('.' in raw) {
            val lastColon = raw.lastIndexOf(':')
            if (lastColon < 0) return null
            val ipv4 = parseIpv4(raw.substring(lastColon + 1)) ?: return null
            val hi = ((ipv4[0] shl 8) or ipv4[1]).toString(16)
            val lo = ((ipv4[2] shl 8) or ipv4[3]).toString(16)
            "${raw.substring(0, lastColon + 1)}$hi:$lo"
        } else {
            raw
        }
        if (":::" in normalized) return null
        val dc = normalized.indexOf("::")
        if (dc >= 0 && normalized.indexOf("::", dc + 2) >= 0) return null

        val result = IntArray(8)
        if (dc < 0) {
            val parts = normalized.split(':')
            if (parts.size != 8) return null
            for (i in 0 until 8) result[i] = parseHexGroup(parts[i]) ?: return null
            return result
        }
        val leftParts = normalized.substring(0, dc).let { if (it.isEmpty()) emptyList() else it.split(':') }
        val rightParts = normalized.substring(dc + 2).let { if (it.isEmpty()) emptyList() else it.split(':') }
        val missing = 8 - leftParts.size - rightParts.size
        if (missing < 1) return null
        var idx = 0
        for (p in leftParts) result[idx++] = parseHexGroup(p) ?: return null
        idx += missing
        for (p in rightParts) result[idx++] = parseHexGroup(p) ?: return null
        return result
    }

    private fun parseHexGroup(group: String): Int? =
        if (group.isEmpty() || group.length > 4 || group.any { it !in '0'..'9' && it !in 'a'..'f' }) null
        else group.toIntOrNull(16)
}
