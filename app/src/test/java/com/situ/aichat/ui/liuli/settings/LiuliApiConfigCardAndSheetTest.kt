package com.situ.aichat.ui.liuli.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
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
import com.situ.aichat.ui.settings.ApiSaveFeedback
import com.situ.aichat.ui.settings.FunctionVisionHint
import com.situ.aichat.ui.settings.ModelCatalogUiState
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
 * T2-6（琉璃脸 · E3–E10）：镜像覆盖 T2-5 全部核心断言 + 探测中禁用重新检测 + 不确定红字提示 + 删除/空列表自动收起弹层。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliApiConfigCardAndSheetTest {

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
    fun 未加载不闪现空态_加载为空后展示首次内联表单() {
        val loaded = mutableStateOf(false)
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiConfigContent(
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
    fun 探测中禁用重测_不确定显红字_余额刷新与溢出菜单删除确认() {
        val cfg1 = sampleConfig("u1", ApiProviderType.DEEPSEEK, "@preset/story-claude-sonnet-4-5-extended", active = true)
        val configsState = mutableStateOf(listOf(cfg1))
        var redetectCalls = 0
        var balanceRefreshes = 0
        var deletedUuid: String? = null

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiConfigContent(
                        configs = configsState.value,
                        configsLoaded = true,
                        activeConfig = configsState.value.firstOrNull(),
                        detecting = setOf("u1"),
                        undetermined = setOf("u1"),
                        modelCatalogState = ModelCatalogUiState.Idle,
                        balances = mapOf("u1" to ApiBalanceResult.DeepSeek(3.25)),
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
                        onClone = {},
                        onExportQr = {},
                        onDismissExportQr = {},
                        onRedetect = { redetectCalls++ },
                        onRefreshBalance = { balanceRefreshes++ },
                        onDelete = { deletedUuid = it.uuid },
                        onSelectGroup = { _, _ -> },
                        onCacheSaverChange = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("我的模型配置（1）").assertIsDisplayed()
        compose.onAllNodesWithText("@preset/story-claude-sonnet-4-5-extended")[0].assertIsDisplayed()
        compose.onNodeWithText("检测中…").assertIsDisplayed()
        compose.onNodeWithText("检测无法判定", substring = true).assertExists()

        // 点击低余额胶囊刷新余额
        compose.onNodeWithText("¥3.25").performClick()
        assertEquals(1, balanceRefreshes)

        // 探测中「重新检测能力」置灰禁用，点击不触发重复检测也不误关菜单
        compose.onAllNodes(hasContentDescription("更多"))[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("重新检测能力").assertIsNotEnabled().performClick()
        compose.waitForIdle()
        assertEquals(0, redetectCalls)

        // 菜单保持展开，直接点「删除配置」验证并发删空自动收起确认弹窗
        compose.onNodeWithText("删除配置").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("删除这项 AI 配置？").assertIsDisplayed()
        compose.runOnIdle { configsState.value = emptyList() }
        compose.waitForIdle()
        compose.onNodeWithText("删除这项 AI 配置？").assertDoesNotExist()
        assertEquals(null, deletedUuid)
    }

    @Test
    fun 扫码拉起新建弹层_单弹层双页切目录与失败保留key() {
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
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiConfigContent(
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

        // 向下滚动确认板块顺序
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("quick-assign")
        compose.onNodeWithText("各场景用哪个模型").assertIsDisplayed()
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("cache-saver")
        compose.onNodeWithText("省流与缓存").assertIsDisplayed()

        // 扫码拉起新建弹层
        val qrPayload = ApiConfigShareCodec.encode(
            ApiProviderType.OPENROUTER,
            "https://openrouter.ai/api/v1",
            "openai/gpt-4o",
            "sk-secret-liuli",
        )
        compose.runOnIdle { scanned.value = qrPayload }
        compose.waitForIdle()
        assertEquals(1, scanConsumed)
        compose.onNodeWithText("添加模型配置").assertIsDisplayed()

        // 单弹层内切目录页搜索并选定
        compose.onNodeWithText("选模型").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("选择在线模型（2）").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("claude")
        compose.waitForIdle()
        compose.onNodeWithText("anthropic/claude-sonnet-4-5").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("添加模型配置").assertIsDisplayed()

        // 保存失败不关弹层
        compose.runOnIdle { feedback.tryEmit(ApiSaveFeedback.DbFailed) }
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
            "sk-delay-liuli",
        )
        val configsState = mutableStateOf<List<ApiConfigEntity>>(emptyList())
        val loadedState = mutableStateOf(false)
        val scannedState = mutableStateOf<String?>(qrPayload)
        var scanConsumed = 0

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiConfigContent(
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
        assertEquals(0, scanConsumed)
        compose.onNodeWithText("添加模型配置").assertDoesNotExist()

        compose.runOnIdle {
            configsState.value = listOf(cfg1)
            loadedState.value = true
        }
        compose.waitForIdle()
        assertEquals(1, scanConsumed)
        compose.onNodeWithText("添加模型配置").assertIsDisplayed()
        compose.onNodeWithText("已识别配置，请核对后保存").assertIsDisplayed()
    }
}
