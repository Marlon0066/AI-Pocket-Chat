package com.situ.aichat.data.remote.llm.tooldetection

/**
 * 工具能力探针 HTTP 状态码统一分类：
 * - `OK`（200）：协议被接受；
 * - `UNSUPPORTED`（400 / 422）：确定性参数或协议拒收；
 * - `UNKNOWN`（401 / 402 / 403 / 408 / 425 / 429 / 5xx 及其他）：瞬时限流、服务异常或鉴权问题，绝不永久写死不支持。
 */
internal enum class ToolProbeHttpKind { OK, UNSUPPORTED, UNKNOWN }

internal object ToolProbeHttpClassifier {
    fun classify(statusCode: Int): ToolProbeHttpKind = when (statusCode) {
        200 -> ToolProbeHttpKind.OK
        400, 422 -> ToolProbeHttpKind.UNSUPPORTED
        else -> ToolProbeHttpKind.UNKNOWN
    }
}
