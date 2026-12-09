package com.situ.aichat.data.remote.llm

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 应用进程级工具调用会话熔断表（内存级，不落库）：
 * 记录已确认以非媒体 HTTP 400/422 拒收 `tools` 参数的 `(baseUrl, modelName)`，
 * 避免本进程后续每轮聊天重复白烧一次 400；编辑保存或重新检测配置时由 `ApiConfigRepository` 清除对应条目。
 */
@Singleton
class ToolRejectionMemory @Inject constructor() {

    private val rejected = ConcurrentHashMap<String, Boolean>()

    private fun key(baseUrl: String, modelName: String): String =
        "${baseUrl.trim()}|${modelName.trim()}"

    fun isRejected(config: ApiConfigValues): Boolean =
        rejected.containsKey(key(config.baseUrl, config.modelName))

    fun markRejected(config: ApiConfigValues) {
        rejected[key(config.baseUrl, config.modelName)] = true
    }

    fun clear(config: ApiConfigValues) {
        clear(config.baseUrl, config.modelName)
    }

    fun clear(baseUrl: String, modelName: String) {
        rejected.remove(key(baseUrl, modelName))
    }
}
