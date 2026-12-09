package com.situ.aichat.ui.settings

import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * T2-1：外观设置 VM 的选脸与旧 DataStore `"glass_tier"` 遗留键兼容（卷二 §5 E1 / §7 T2-1）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppearanceSettingsViewModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun buildVm(
        skin: AppSkin,
        mode: AppearanceMode = AppearanceMode.SYSTEM,
        prefs: SettingsPreferences = mockk(relaxed = true),
    ): Pair<AppearanceSettingsViewModel, SettingsPreferences> {
        every { prefs.appSkin } returns flowOf(skin)
        every { prefs.appearanceMode } returns flowOf(mode)
        every { prefs.useDynamicColor } returns flowOf(false)
        every { prefs.bottomNavOpacity } returns flowOf(0.90f)
        every { prefs.currentAppSkin } returns skin
        every { prefs.currentAppearanceMode } returns mode
        every { prefs.currentUseDynamicColor } returns false
        every { prefs.currentBottomNavOpacity } returns 0.90f
        coEvery { prefs.setAppSkin(any()) } returns Unit
        return AppearanceSettingsViewModel(prefs) to prefs
    }

    private fun <T> withSubscriptions(vm: AppearanceSettingsViewModel, block: () -> T): T {
        val scope = CoroutineScope(Dispatchers.Main + Job())
        val flows: List<StateFlow<*>> = listOf(vm.skin, vm.mode, vm.useDynamicColor)
        flows.forEach { flow -> scope.launch { flow.collect {} } }
        idle()
        return try {
            block()
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    @Test
    fun `选脸与模式回显·琉璃 + 浅色`() {
        val (vm, _) = buildVm(AppSkin.LIULI, AppearanceMode.LIGHT)
        withSubscriptions(vm) {
            assertEquals(AppSkin.LIULI, vm.skin.value)
            assertEquals(AppearanceMode.LIGHT, vm.mode.value)
        }
    }

    @Test
    fun `选脸与模式回显·暖陶 + 深色（反向值防对称写错）`() {
        val (vm, _) = buildVm(AppSkin.CLAY, AppearanceMode.DARK)
        withSubscriptions(vm) {
            assertEquals(AppSkin.CLAY, vm.skin.value)
            assertEquals(AppearanceMode.DARK, vm.mode.value)
        }
    }

    @Test
    fun `setSkin 写 DataStore 的 setAppSkin`() {
        val (vm, prefs) = buildVm(AppSkin.CLAY)
        vm.setSkin(AppSkin.LIULI)
        idle()
        coVerify(exactly = 1) { prefs.setAppSkin(AppSkin.LIULI) }
    }

    @Test
    fun `老 DataStore 遗留 glass_tier 键静默忽略不影响读取（E1）`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tmp.root, "legacy_glass_tier.preferences_pb") },
            )
            store.edit { p ->
                p[stringPreferencesKey("glass_tier")] = "frosted"
                p[stringPreferencesKey("theme_palette")] = AppSkin.LIULI.raw
                p[stringPreferencesKey("appearance_mode")] = AppearanceMode.DARK.raw
            }
            val prefs = SettingsPreferences(store)
            assertEquals(AppSkin.LIULI, prefs.appSkin.first())
            assertEquals(AppearanceMode.DARK, prefs.appearanceMode.first())
            assertFalse(prefs.useDynamicColor.first())
            // 验证同步内存快照已被流回写，且 VM 初值直接读取同步快照（useDynamicColor 默认 false）
            val vm = AppearanceSettingsViewModel(prefs)
            assertEquals(AppSkin.LIULI, vm.skin.value)
            assertEquals(AppearanceMode.DARK, vm.mode.value)
            assertFalse(vm.useDynamicColor.value)
        } finally {
            scope.cancel()
        }
    }
}
