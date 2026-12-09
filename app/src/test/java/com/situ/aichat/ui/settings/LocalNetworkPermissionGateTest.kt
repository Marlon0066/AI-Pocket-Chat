package com.situ.aichat.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.remote.LocalNetworkPermissionDeniedException
import com.situ.aichat.data.remote.llm.modelcatalog.ModelCatalogService
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ApiFunctionRouter
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.settings.LiuliApiConfigAddSheet
import com.situ.aichat.ui.liuli.settings.LiuliApiConfigForm
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-1（覆盖 E4 / E5 / E6）：暖陶 + 琉璃按需局域网权限门控弹窗、表单局域网 HTTP 放行与
 * `ApiConfigViewModel` 缺权限错误双语文案验证。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LocalNetworkPermissionGateTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun noPermissionNeeded_executesImmediatelyWithoutDialog() {
        var ran = 0
        var systemLaunched = 0
        val gate = LocalNetworkPermissionGateState(
            needsPermission = { false },
            launchSystemPermission = { systemLaunched++ },
            openAppSettings = {},
        )

        gate.requestIfNeeded("https://api.deepseek.com/v1") { ran++ }
        gate.requestIfNeeded("http://localhost:11434/v1") { ran++ }

        assertEquals(2, ran)
        assertEquals(0, systemLaunched)
        assertNull(gate.stage)
    }

    @Test
    fun warmDialog_rationaleToGrant_resumesPendingAction() {
        var ran = 0
        var systemLaunched = 0
        val gate = LocalNetworkPermissionGateState(
            needsPermission = { true },
            launchSystemPermission = { systemLaunched++ },
            openAppSettings = {},
        )

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    WarmLocalNetworkPermissionDialog(gate)
                }
            }
        }

        compose.runOnUiThread {
            gate.requestIfNeeded("http://192.168.1.10:11434/v1", continueEvenIfDenied = false) { ran++ }
        }
        compose.waitForIdle()

        compose.onNodeWithText("需要局域网访问权限").assertIsDisplayed()
        compose.onNodeWithText(
            "当前服务地址位于本地局域网。在 Android 17 及以上系统中，需要允许“本地网络”权限才能连接电脑或局域网内的本地模型。你的对话内容与密钥仅发往你填写的地址，不会上传到其他地方。",
        ).assertIsDisplayed()
        assertEquals(0, ran)

        compose.onNodeWithText("前往授权").performClick()
        compose.waitForIdle()
        assertEquals(1, systemLaunched)
        assertNull(gate.stage)

        compose.runOnUiThread { gate.onSystemPermissionResult(granted = true) }
        compose.waitForIdle()
        assertEquals(1, ran)
        assertNull(gate.stage)
    }

    @Test
    fun liuliDialog_systemDenied_showsSettingsGuideAndOpensSettings() {
        var ran = 0
        var openedSettings = 0
        val gate = LocalNetworkPermissionGateState(
            needsPermission = { true },
            launchSystemPermission = {},
            openAppSettings = { openedSettings++ },
        )

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliPage(title = "AI 服务", onBack = {}, collapsed = false) {
                        LiuliLocalNetworkPermissionDialog(gate)
                    }
                }
            }
        }

        compose.runOnUiThread {
            gate.requestIfNeeded("http://192.168.1.10:11434/v1", continueEvenIfDenied = false) { ran++ }
            gate.confirmGrant()
            gate.onSystemPermissionResult(granted = false)
        }
        compose.waitForIdle()

        compose.onNodeWithText("需要局域网访问权限").assertIsDisplayed()
        compose.onNodeWithText(
            "未获得本地网络权限，暂时无法连接局域网服务。你可以前往系统设置开启“本地网络 / 附近设备”权限后再试。",
        ).assertIsDisplayed()

        compose.onNodeWithText("去系统设置开启").performClick()
        compose.waitForIdle()

        assertEquals(1, openedSettings)
        assertEquals("拉模型路径拒权后绝不发无效请求", 0, ran)
        assertNull(gate.stage)
    }

    @Test
    fun savePath_continueEvenIfDenied_dismissStillSaves() {
        var saved = 0
        val gate = LocalNetworkPermissionGateState(
            needsPermission = { true },
            launchSystemPermission = {},
            openAppSettings = {},
        )

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    WarmLocalNetworkPermissionDialog(gate)
                }
            }
        }

        compose.runOnUiThread {
            gate.requestIfNeeded("http://192.168.1.10:11434/v1", continueEvenIfDenied = true) { saved++ }
        }
        compose.waitForIdle()

        compose.onNodeWithText("暂不").performClick()
        compose.waitForIdle()

        assertEquals("保存路径点「暂不」后仍完成本地加密保存", 1, saved)
        assertNull(gate.stage)
    }

    @Test
    fun draftValidation_allowsLanAndLoopbackHttp_blocksPublicHttp() {
        val lanDraft = ApiConfigFormDraft(
            provider = ApiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "http://192.168.1.10:11434/v1",
            model = "qwen3",
            apiKey = "ollama",
        )
        assertFalse(lanDraft.isUrlInsecure())
        assertTrue(lanDraft.isLocalPlainHttp())
        assertTrue(lanDraft.canSave())

        val loopbackDraft = lanDraft.copy(baseUrl = "http://localhost:11434/v1")
        assertFalse(loopbackDraft.isUrlInsecure())
        assertTrue(loopbackDraft.isLocalPlainHttp())
        assertTrue(loopbackDraft.canSave())

        val publicHttpDraft = lanDraft.copy(baseUrl = "http://api.deepseek.com/v1")
        assertTrue(publicHttpDraft.isUrlInsecure())
        assertFalse(publicHttpDraft.isLocalPlainHttp())
        assertFalse(publicHttpDraft.canSave())

        val publicHttpsDraft = lanDraft.copy(baseUrl = "https://api.deepseek.com/v1")
        assertFalse(publicHttpsDraft.isUrlInsecure())
        assertFalse(publicHttpsDraft.isLocalPlainHttp())
        assertTrue(publicHttpsDraft.canSave())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun apiConfigViewModel_localNetworkPermissionDenied_setsFlagAndRendersLockedError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = mockk<ApiConfigRepository>(relaxed = true) {
                every { observeAll() } returns emptyFlow()
                every { observeActive() } returns emptyFlow()
            }
            val catalog = mockk<ModelCatalogService>()
            coEvery { catalog.fetchModels(any()) } throws LocalNetworkPermissionDeniedException("192.168.1.10")
            val router = mockk<ApiFunctionRouter>(relaxed = true) {
                every { assignments } returns emptyFlow()
            }
            val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
                every { appSettings } returns emptyFlow()
            }
            val vm = ApiConfigViewModel(repo, catalog, router, settingsRepo)

            vm.fetchModels(ApiProviderType.OPENAI_COMPATIBLE, "http://192.168.1.10:11434/v1", "k")
            advanceUntilIdle()

            val failed = vm.modelCatalogState.value as ModelCatalogUiState.Failed
            assertTrue(failed.isLocalNetworkPermissionDenied)

            compose.setContent {
                AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                    val text = resolveCatalogErrorText(failed).orEmpty()
                    Text(text)
                }
            }
            compose.waitForIdle()
            compose.onNodeWithText("缺少局域网访问权限，请在系统设置中开启“本地网络”权限后重试").assertIsDisplayed()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun liuliApiConfigForm_showsLocalHttpHintAndPublicHttpError() {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliApiConfigForm(
                        provider = ApiProviderType.OPENAI_COMPATIBLE,
                        baseUrl = "http://192.168.1.10:11434/v1",
                        model = "qwen3",
                        apiKey = "ollama",
                        catalogState = ModelCatalogUiState.Idle,
                        providerMenuOpen = false,
                        onProviderMenuOpenChange = {},
                        onProviderChange = {},
                        onBaseUrlChange = {},
                        onModelChange = {},
                        onApiKeyChange = {},
                        onFetchModels = {},
                        onSave = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("已识别为局域网/本机明文地址，仅限可信本地网络使用").assertIsDisplayed()
    }

    @Test
    fun addSheet_onOpenCatalog_staysOnFormWhenPermissionDenied_andAdvancesWhenGranted() {
        var page = ApiAddSheetPage.Form
        var fetched = 0
        val gate = LocalNetworkPermissionGateState(
            needsPermission = { true },
            launchSystemPermission = {},
            openAppSettings = {},
        )
        val lanDraft = ApiConfigFormDraft(
            provider = ApiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "http://192.168.1.10:11434/v1",
            model = "",
            apiKey = "ollama",
        )
        val guardedOpenCatalog: () -> Unit = {
            gate.requestIfNeeded(lanDraft.baseUrl) {
                fetched++
                page = ApiAddSheetPage.Catalog
            }
        }

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliPage(title = "AI 服务", onBack = {}, collapsed = false) {
                        LiuliApiConfigAddSheet(
                            page = page,
                            onPageChange = { page = it },
                            draft = lanDraft,
                            catalogState = ModelCatalogUiState.Idle,
                            saving = false,
                            onProviderChange = {},
                            onBaseUrlChange = {},
                            onModelChange = {},
                            onApiKeyChange = {},
                            onFetchModels = {},
                            onSave = {},
                            onDismiss = {},
                            onOpenCatalog = guardedOpenCatalog,
                        )
                        LiuliLocalNetworkPermissionDialog(gate)
                    }
                }
            }
        }
        compose.waitForIdle()

        // 点「选模型」后弹出权限说明，未获权前绝不能切到 Catalog 空页
        compose.onNodeWithText("选模型").performClick()
        compose.waitForIdle()
        assertEquals(LocalNetworkDialogStage.Rationale, gate.stage)
        assertEquals(ApiAddSheetPage.Form, page)
        assertEquals(0, fetched)

        // 点「暂不」后仍停在 Form 页且不发起拉取
        compose.onNodeWithText("暂不").performClick()
        compose.waitForIdle()
        assertEquals(ApiAddSheetPage.Form, page)
        assertEquals(0, fetched)

        // 再次点击并授予权限后，拉取模型并顺畅切至 Catalog 页
        compose.onNodeWithText("选模型").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("前往授权").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { gate.onSystemPermissionResult(granted = true) }
        compose.waitForIdle()
        assertEquals(ApiAddSheetPage.Catalog, page)
        assertEquals(1, fetched)
    }
}
