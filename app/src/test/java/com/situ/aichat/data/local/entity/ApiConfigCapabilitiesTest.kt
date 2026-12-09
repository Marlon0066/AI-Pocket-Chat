package com.situ.aichat.data.local.entity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-9（E13）：`ToolCallingMode.AUTO` 仅在 `ToolSupportLevel.FULL` 时启用工具调用，`BASIC` 不再误启。
 */
class ApiConfigCapabilitiesTest {

    private fun config(
        toolMode: String = "auto",
        toolLevel: String = "unknown",
        thinkingMode: String = "standard",
        thinkingToolSupport: String = "unknown",
    ) = ApiConfigEntity(
        uuid = "cfg-1",
        providerName = "OpenAI",
        apiKeyId = "key-1",
        baseURL = "https://api.openai.com/v1",
        modelName = "gpt-4o",
        creationDate = 0L,
        toolCallingModeRaw = toolMode,
        detectedToolSupportLevelRaw = toolLevel,
        thinkingModelModeRaw = thinkingMode,
        detectedThinkingToolSupportRaw = thinkingToolSupport,
    )

    @Test
    fun `AUTO mode requires FULL level for standard models and rejects BASIC`() {
        assertFalse(config(toolMode = "auto", toolLevel = "basic").effectiveToolCallingEnabled())
        assertTrue(config(toolMode = "auto", toolLevel = "full").effectiveToolCallingEnabled())
        assertFalse(config(toolMode = "auto", toolLevel = "unsupported").effectiveToolCallingEnabled())
        assertFalse(config(toolMode = "auto", toolLevel = "unknown").effectiveToolCallingEnabled())
    }

    @Test
    fun `AUTO mode thinking model respects supportsThinkingToolCalling`() {
        assertTrue(config(toolMode = "auto", thinkingMode = "thinking", thinkingToolSupport = "supported", toolLevel = "basic").effectiveToolCallingEnabled())
        assertFalse(config(toolMode = "auto", thinkingMode = "thinking", thinkingToolSupport = "unsupported", toolLevel = "full").effectiveToolCallingEnabled())
        assertTrue(config(toolMode = "auto", thinkingMode = "thinking", thinkingToolSupport = "unknown", toolLevel = "full").effectiveToolCallingEnabled())
        assertFalse(config(toolMode = "auto", thinkingMode = "thinking", thinkingToolSupport = "unknown", toolLevel = "basic").effectiveToolCallingEnabled())
    }
}
