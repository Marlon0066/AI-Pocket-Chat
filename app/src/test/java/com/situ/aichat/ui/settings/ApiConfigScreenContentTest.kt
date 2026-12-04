package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.APIModelOption
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.remote.llm.ApiBalanceResult
import com.situ.aichat.share.ApiConfigShareCodec
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-5（暖陶脸 · E3–E10）：API 配置页内容层行为验证。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ApiConfigScreenContentTest {

    @get:Rule
    val compose = createComposeRule()

    private fun sampleConfig(
        uuid: String,
        provider: ApiProviderType = ApiProviderType.DEEPSEEK,
        model: String = "deepseek-chat",
        active: Boolean = false,
    ) = ApiConfigEntity(
        uuid = uuid,
        providerName = provider.displayName,
        providerTypeRaw = provider.raw,
        apiKeyId = "k-$uuid",
        baseURL = provider.defaultBaseUrl,
        modelName = model,
        isActive = active,
        creationDate = 0L,
    )

    @Test
    fun 未加载不闪现空态_加载为空后内联渲染首次表单() {
        val loaded = mutableStateOf(false)
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiConfigScreenContent(
                        configs = emptyList(),
                        configsLoaded = loaded.value,
                        activeConfig = null,
                        detecting = emptySet(),
                        undetermined = emptySet(),
                        modelCatalogState = ModelCatalogUiState.Idle,
                        balances = emptyMap(),
                        assignments = emptyMap(),
                        chatVisionHint = FunctionVisionHint.NO_CONFIG,
                        imageVisionHint = FunctionVisionHint.NO_CONFIG,
                        exportPayload = null,
                        cacheSaverEnabled = false,
                        feedbackFlow = MutableSharedFlow(),
                        scannedConfig = null,
                        onBack = {},
                        onEditConfig = {},
                        onOpenScan = {},
                        onScanConsumed = {},
                        onOpenApiFunctions = {},
                        onClearModels = {},
                        onFetchModels = { _, _, _ -> },
                        onSaveConfig = { _, _, _, _ -> },
                        onActivate = {},
                        onClone = {},
                        onExportQr = {},
                        onDismissExportQr = {},
                        onRedetect = {},
                        onRefreshBalance = {},
                        onDelete = {},
                        onSelectGroup = { _, _ -> },
                        onCacheSaverChange = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("添加你的第一个 AI 模型").assertDoesNotExist()

        compose.runOnIdle { loaded.value = true }
        compose.waitForIdle()
        compose.onNodeWithText("添加你的第一个 AI 模型").assertIsDisplayed()
        compose.onNodeWithText("保存并启用").assertExists()
    }

    @Test
    fun 非空态板块顺序_余额刷新_溢出菜单删除二次确认() {
        val cfg1 = sampleConfig("u1", ApiProviderType.DEEPSEEK, "@preset/story-claude-sonnet-4-5-extended", active = true)
        val cfg2 = sampleConfig("u2", ApiProviderType.ANTHROPIC, "claude-sonnet-4-5", active = false)
        var balanceRefreshes = 0
        var deletedUuid: String? = null
        var clonedUuid: String? = null

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiConfigScreenContent(
                        configs = listOf(cfg1, cfg2),
                        configsLoaded = true,
                        activeConfig = cfg1,
                        detecting = emptySet(),
                        undetermined = setOf("u2"),
                        modelCatalogState = ModelCatalogUiState.Idle,
                        balances = mapOf("u1" to ApiBalanceResult.DeepSeek(5.5)),
                        assignments = emptyMap(),
                        chatVisionHint = FunctionVisionHint.HAS_VISION,
                        imageVisionHint = FunctionVisionHint.NO_VISION,
                        exportPayload = null,
                        cacheSaverEnabled = false,
                        feedbackFlow = MutableSharedFlow(),
                        scannedConfig = null,
                        onBack = {},
                        onEditConfig = {},
                        onOpenScan = {},
                        onScanConsumed = {},
                        onOpenApiFunctions = {},
                        onClearModels = {},
                        onFetchModels = { _, _, _ -> },
                        onSaveConfig = { _, _, _, _ -> },
                        onActivate = {},
                        onClone = { clonedUuid = it },
                        onExportQr = {},
                        onDismissExportQr = {},
                        onRedetect = {},
                        onRefreshBalance = { balanceRefreshes++ },
                        onDelete = { deletedUuid = it.uuid },
                        onSelectGroup = { _, _ -> },
                        onCacheSaverChange = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        // 首屏先见「我的模型配置（2）」与长模型全称、余额胶囊点击刷新
        compose.onNodeWithText("我的模型配置（2）").assertIsDisplayed()
        compose.onAllNodesWithText("@preset/story-claude-sonnet-4-5-extended")[0].assertIsDisplayed()
        compose.onNodeWithText("¥5.50").performClick()
        assertEquals(1, balanceRefreshes)

        // 溢出菜单：复制 + 删除二次确认
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("更多"))[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("复制配置").performClick()
        assertEquals("u1", clonedUuid)

        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("更多"))[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("删除配置").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("删除").performClick()
        compose.waitForIdle()
        assertEquals("u1", deletedUuid)

        // 向下滚动验证分工与省流缓存板块按序存在
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("quick-assign")
        compose.onNodeWithText("各场景用哪个模型").assertIsDisplayed()
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("cache-saver")
        compose.onNodeWithText("省流与缓存").assertIsDisplayed()
    }

    @Test
    fun 非空态新建弹层_表单与目录双页切换_扫码拉起与失败保key() {
        val cfg1 = sampleConfig("u1", ApiProviderType.DEEPSEEK, "deepseek-chat", active = true)
        val feedback = MutableSharedFlow<ApiSaveFeedback>(extraBufferCapacity = 2)
        val scanned = mutableStateOf<String?>(null)
        var scanConsumed = 0
        val catalog = ModelCatalogUiState.Loaded(
            listOf(
                APIModelOption(id = "anthropic/claude-sonnet-4-5"),
                APIModelOption(id = "google/gemini-2.5-flash"),
            ),
        )

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiConfigScreenContent(
                        configs = listOf(cfg1),
                        configsLoaded = true,
                        activeConfig = cfg1,
                        detecting = emptySet(),
                        undetermined = emptySet(),
                        modelCatalogState = catalog,
                        balances = emptyMap(),
                        assignments = emptyMap(),
                        chatVisionHint = FunctionVisionHint.NO_CONFIG,
                        imageVisionHint = FunctionVisionHint.NO_CONFIG,
                        exportPayload = null,
                        cacheSaverEnabled = false,
                        feedbackFlow = feedback,
                        scannedConfig = scanned.value,
                        onBack = {},
                        onEditConfig = {},
                        onOpenScan = {},
                        onScanConsumed = { scanConsumed++ },
                        onOpenApiFunctions = {},
                        onClearModels = {},
                        onFetchModels = { _, _, _ -> },
                        onSaveConfig = { _, _, _, _ -> },
                        onActivate = {},
                        onClone = {},
                        onExportQr = {},
                        onDismissExportQr = {},
                        onRedetect = {},
                        onRefreshBalance = {},
                        onDelete = {},
                        onSelectGroup = { _, _ -> },
                        onCacheSaverChange = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        // 扫码预填自动拉起新建弹层
        val qrPayload = ApiConfigShareCodec.encode(
            ApiProviderType.OPENROUTER,
            "https://openrouter.ai/api/v1",
            "openai/gpt-4o",
            "sk-secret-keep",
        )
        compose.runOnIdle { scanned.value = qrPayload }
        compose.waitForIdle()
        assertEquals(1, scanConsumed)
        compose.onNodeWithText("添加模型配置").assertIsDisplayed()

        // 点「选模型」切到单弹层内的目录页，选定后回到表单页且不丢数据
        compose.onNodeWithText("选模型").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("选择在线模型（2）").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("flash")
        compose.waitForIdle()
        compose.onNodeWithText("google/gemini-2.5-flash").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("添加模型配置").assertIsDisplayed()

        // 模拟 Keychain 失败：弹层保持打开、不清空 apiKey
        compose.runOnIdle { feedback.tryEmit(ApiSaveFeedback.KeychainFailed) }
        compose.waitForIdle()
        compose.onNodeWithText("添加模型配置").assertIsDisplayed()
    }

    @Test
    fun 扫码先于库首帧到达时_等待加载完成后再拉起新建弹层且提示不被取消() {
        val cfg1 = sampleConfig("u1", ApiProviderType.DEEPSEEK, "deepseek-chat", active = true)
        val qrPayload = ApiConfigShareCodec.encode(
            ApiProviderType.OPENROUTER,
            "https://openrouter.ai/api/v1",
            "openai/gpt-4o",
            "sk-delay-test",
        )
        val configsState = mutableStateOf<List<ApiConfigEntity>>(emptyList())
        val loadedState = mutableStateOf(false)
        val scannedState = mutableStateOf<String?>(qrPayload)
        var scanConsumed = 0

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiConfigScreenContent(
                        configs = configsState.value,
                        configsLoaded = loadedState.value,
                        activeConfig = configsState.value.firstOrNull(),
                        detecting = emptySet(),
                        undetermined = emptySet(),
                        modelCatalogState = ModelCatalogUiState.Idle,
                        balances = emptyMap(),
                        assignments = emptyMap(),
                        chatVisionHint = FunctionVisionHint.NO_CONFIG,
                        imageVisionHint = FunctionVisionHint.NO_CONFIG,
                        exportPayload = null,
                        cacheSaverEnabled = false,
                        feedbackFlow = MutableSharedFlow(),
                        scannedConfig = scannedState.value,
                        onBack = {},
                        onEditConfig = {},
                        onOpenScan = {},
                        onScanConsumed = {
                            scanConsumed++
                            scannedState.value = null
                        },
                        onOpenApiFunctions = {},
                        onClearModels = {},
                        onFetchModels = { _, _, _ -> },
                        onSaveConfig = { _, _, _, _ -> },
                        onActivate = {},
                        onClone = {},
                        onExportQr = {},
                        onDismissExportQr = {},
                        onRedetect = {},
                        onRefreshBalance = {},
                        onDelete = {},
                        onSelectGroup = { _, _ -> },
                        onCacheSaverChange = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        // 库首帧未到前绝不提前消费扫码负载
        assertEquals(0, scanConsumed)
        compose.onNodeWithText("添加模型配置").assertDoesNotExist()

        // 库首帧到达且非空后：消费扫码、拉起新建弹层，且清空 scannedConfig 后提示仍不被协程取消打断
        compose.runOnIdle {
            configsState.value = listOf(cfg1)
            loadedState.value = true
        }
        compose.waitForIdle()
        assertEquals(1, scanConsumed)
        compose.onNodeWithText("添加模型配置").assertIsDisplayed()
        compose.onNodeWithText("已识别配置，请核对后保存").assertIsDisplayed()
    }

    @Test
    fun 目录弹层处于Idle态时展示兜底空提示而非留白() {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ApiModelCatalogSheetBody(
                        catalogState = ModelCatalogUiState.Idle,
                        selectedModelId = "",
                        onRefresh = {},
                        onPickModel = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("未返回模型", substring = true).assertIsDisplayed()
    }
}
