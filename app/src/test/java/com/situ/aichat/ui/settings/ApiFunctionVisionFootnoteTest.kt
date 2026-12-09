package com.situ.aichat.ui.settings

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.VisionMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-8：设置页三态视觉联动推导 `resolveChatVisionHint` 与暖陶/琉璃共用单源 `chatVisionFootnote` 文案测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ApiFunctionVisionFootnoteTest {

    @get:Rule
    val compose = createComposeRule()

    private fun cfg(uuid: String, vision: VisionMode) = ApiConfigEntity(
        uuid = uuid,
        providerName = uuid,
        apiKeyId = "k-$uuid",
        baseURL = "https://example.test/v1",
        modelName = "m-$uuid",
        creationDate = 0L,
        visionModeRaw = vision.raw,
    )

    @Test
    fun `resolveChatVisionHint 精准覆盖四态`() {
        val textCfg = cfg("text", VisionMode.DISABLED)
        val visionCfg = cfg("vision", VisionMode.ENABLED)
        val all = listOf(textCfg, visionCfg)

        assertEquals(
            FunctionVisionHint.NO_CONFIG,
            resolveChatVisionHint(emptyMap(), emptyList(), null),
        )
        assertEquals(
            FunctionVisionHint.HAS_VISION,
            resolveChatVisionHint(mapOf(ApiFunction.CHAT to "vision"), all, textCfg),
        )
        assertEquals(
            FunctionVisionHint.BRIDGED_BY_IMAGE_MODEL,
            resolveChatVisionHint(
                mapOf(ApiFunction.CHAT to "text", ApiFunction.IMAGE_UNDERSTANDING to "vision"),
                all,
                textCfg,
            ),
        )
        assertEquals(
            FunctionVisionHint.NO_VISION,
            resolveChatVisionHint(mapOf(ApiFunction.CHAT to "text"), all, textCfg),
        )
    }

    @Test
    fun `chatVisionFootnote 渲染借眼配眼睛文案`() {
        compose.setContent {
            val text = chatVisionFootnote(FunctionVisionHint.BRIDGED_BY_IMAGE_MODEL).orEmpty()
            Text(text)
        }
        compose.onNodeWithText("配好眼睛", substring = true).assertIsDisplayed()
        compose.onNodeWithText("略多等几秒", substring = true).assertIsDisplayed()
    }
}
