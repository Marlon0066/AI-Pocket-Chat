package com.situ.aichat.data.remote

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** 局域网安全防线异常基类：继承 [IOException]，在上下文日志中自动归入既有 `LlmFailureKind.NETWORK`。 */
sealed class LocalNetworkGuardException(message: String) : IOException(message)

/** 拦截发往公网主机的明文 HTTP 请求（含 3xx 重定向降级）。 */
class PublicCleartextBlockedException(host: String) :
    LocalNetworkGuardException("Blocked plaintext HTTP request to public host: $host")

/** Android 17+ 缺少 `ACCESS_LOCAL_NETWORK` 权限时秒拒局域网请求（避免内核静默丢包干等 30 秒超时）。 */
class LocalNetworkPermissionDeniedException(host: String) :
    LocalNetworkGuardException("Local network permission required for host: $host")

/**
 * 全 App 唯一 `OkHttpClient` 出口的局域网安全拦截器（应用层 + 网络层双挂）。
 *
 * 1. 公网主机禁止任何明文 HTTP 外发（含服务端 3xx 降级重定向）；
 * 2. 局域网主机在未获 `ACCESS_LOCAL_NETWORK` 权限时立即快速失败；
 * 3. 本机回环（`localhost` / `127.0.0.1` / `::1`）允许明文且无需局域网权限。
 *
 * 绝不修改请求头/请求体、绝不记录 API Key 或正文日志。
 */
class LocalNetworkGuardInterceptor(
    private val isLocalNetworkGranted: () -> Boolean,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        val scope = LocalNetworkPolicy.classifyHost(url.host)
        if (url.scheme.equals("http", ignoreCase = true) && scope == HostNetworkScope.PUBLIC) {
            throw PublicCleartextBlockedException(url.host)
        }
        if (scope == HostNetworkScope.LOCAL_NETWORK && !isLocalNetworkGranted()) {
            throw LocalNetworkPermissionDeniedException(url.host)
        }
        return chain.proceed(request)
    }
}
