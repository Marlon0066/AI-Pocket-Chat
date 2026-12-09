package com.situ.aichat.ui.chat

import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.ToolRejectionMemory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * T1-8（E10）：`ToolFallbackPolicy` 分诊与 `ToolRejectionMemory` 会话熔断及清除。
 */
class ToolFallbackPolicyTest {

    @Test
    fun `only non-media HTTP 400 and 422 allow plain-text fallback`() {
        assertTrue(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(400, "tools is not supported by this model")))
        assertTrue(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(422, "Unprocessable Entity: invalid tools schema")))
        assertTrue(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(400, null)))

        // 媒体拒收 400/422 绝不走工具降级（留给外层 MediaFallbackPolicy）
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(400, "image_url is not supported")))
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(400, "input_audio not allowed")))
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(422, "This model does not support Vision inputs")))
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(400, "Multimodal content rejected")))
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(400, "Audio input is not supported")))
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(400, "Image input is not supported")))

        // 鉴权/限流/服务端/超时/网络错 绝不降级
        for (code in listOf(401, 402, 403, 408, 429, 500, 502, 503)) {
            assertFalse("HTTP $code 绝不降级", ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Http(code, "err")))
        }
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(LlmError.Timeout))
        assertFalse(ToolFallbackPolicy.shouldFallbackToPlainText(IOException("reset")))
    }

    @Test
    fun `ToolRejectionMemory marks and clears per baseUrl and modelName`() {
        val memory = ToolRejectionMemory()
        val cfgA = ApiConfigValues(ApiProviderType.OPENAI_COMPATIBLE, "k", "https://api.a.com/v1", "model-a")
        val cfgB = ApiConfigValues(ApiProviderType.OPENAI_COMPATIBLE, "k", "https://api.a.com/v1", "model-b")

        assertFalse(memory.isRejected(cfgA))
        memory.markRejected(cfgA)
        assertTrue(memory.isRejected(cfgA))
        assertFalse("不同模型互不影响", memory.isRejected(cfgB))

        memory.clear(cfgA.baseUrl, cfgA.modelName)
        assertFalse(memory.isRejected(cfgA))
    }
}
