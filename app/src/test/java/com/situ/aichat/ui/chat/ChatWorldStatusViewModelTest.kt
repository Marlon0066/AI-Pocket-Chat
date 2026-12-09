package com.situ.aichat.ui.chat

import android.os.Looper
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.world.stage.WorldPresenceLine
import com.situ.aichat.world.stage.WorldStageResolver.PlaceType
import com.situ.aichat.world.stage.WorldStageService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * [ChatWorldStatusViewModel] T2-6（W13 图纸 §7）：五态 → (emoji/text/focusSpec) 映射逐条（含 interior/town spec 格式）+
 * null→pill 为 null。MockK 假 stage service·Robolectric zh-rCN 资源·主循环驱动 refresh。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class ChatWorldStatusViewModelTest {

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private val yunye = "city_yunye"

    private fun build(
        line: WorldPresenceLine?,
        worldOn: Boolean = true,
        settingsFlow: MutableStateFlow<AppSettings> = MutableStateFlow(AppSettings(worldSystemEnabled = worldOn)),
    ): Pair<ChatWorldStatusViewModel, WorldStageService> {
        val stage = mockk<WorldStageService> {
            coEvery { presenceLineFor("c1", any()) } returns line
        }
        val settingsRepo = mockk<SettingsRepository> {
            every { appSettings } returns settingsFlow
            coEvery { getAppSettings() } answers { settingsFlow.value }
        }
        return ChatWorldStatusViewModel(stage, settingsRepo, RuntimeEnvironment.getApplication()) to stage
    }

    private fun pillFor(line: WorldPresenceLine?): ChatWorldPill? {
        val (vm, _) = build(line, worldOn = true)
        vm.refresh("c1")
        idle()
        return vm.pill.value
    }

    @Test
    fun `AT_PLACE_emoji按型_text带地名_interior spec`() {
        val p = pillFor(
            WorldPresenceLine(WorldPresenceLine.Kind.AT_PLACE, "拾光咖啡馆", PlaceType.CAFE, "yunye_cafe", yunye, "云野镇", null, null),
        )!!
        assertEquals("☕", p.emoji)
        assertEquals("在拾光咖啡馆", p.text)
        assertEquals("interior:city_yunye:yunye_cafe", p.focusSpec)
    }

    @Test
    fun `AT_HOME_town spec`() {
        val p = pillFor(WorldPresenceLine(WorldPresenceLine.Kind.AT_HOME, null, null, null, yunye, "云野镇", null, null))!!
        assertEquals("🏠", p.emoji)
        assertEquals("在家", p.text)
        assertEquals("town:city_yunye", p.focusSpec)
    }

    @Test
    fun `SLEEPING_town spec`() {
        val p = pillFor(WorldPresenceLine(WorldPresenceLine.Kind.SLEEPING, null, null, null, yunye, "云野镇", null, null))!!
        assertEquals("💤", p.emoji)
        assertEquals("睡着了", p.text)
        assertEquals("town:city_yunye", p.focusSpec)
    }

    @Test
    fun `IN_TOWN_带城名_town spec`() {
        val p = pillFor(WorldPresenceLine(WorldPresenceLine.Kind.IN_TOWN, null, null, null, yunye, "云野镇", null, null))!!
        assertEquals("🏘️", p.emoji)
        assertEquals("在云野镇街上", p.text)
        assertEquals("town:city_yunye", p.focusSpec)
    }

    @Test
    fun `TRAVELING_带目的城_town目的城 spec`() {
        val p = pillFor(
            WorldPresenceLine(WorldPresenceLine.Kind.TRAVELING, null, null, null, yunye, "云野镇", "city_taoqiu", "陶丘"),
        )!!
        assertEquals("🚌", p.emoji)
        assertEquals("在去陶丘的路上", p.text)
        assertEquals("town:city_taoqiu", p.focusSpec)
    }

    @Test
    fun `null位置行_pill为null`() {
        assertNull(pillFor(null))
    }

    @Test
    fun `卷四_关闭态refresh零调stage且动态切关立即清空pill`() {
        val settingsFlow = MutableStateFlow(AppSettings(worldSystemEnabled = false))
        val line = WorldPresenceLine(WorldPresenceLine.Kind.AT_HOME, null, null, null, yunye, "云野镇", null, null)
        val (vm, stage) = build(line, worldOn = false, settingsFlow = settingsFlow)
        vm.refresh("c1")
        idle()
        assertNull(vm.pill.value)
        coVerify(exactly = 0) { stage.presenceLineFor(any(), any()) }

        // 开启后正常出 pill，再动态切关立刻清空
        settingsFlow.value = AppSettings(worldSystemEnabled = true)
        vm.refresh("c1")
        idle()
        assertNotNull(vm.pill.value)

        settingsFlow.value = AppSettings(worldSystemEnabled = false)
        idle()
        assertNull(vm.pill.value)
    }
}
