package com.situ.aichat.ui.worldbook

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.situ.aichat.data.local.dao.WorldNativeDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.WorldNativeStateEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.worldbook.WorldBookRepository
import com.situ.aichat.world.member.WorldMembershipService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * T2-8（性能优化卷四 §7 · E10/E11）：[WorldBookDetailViewModel] 世界总开关关/开双态下的角色绑定行为。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldBookDetailViewModelWorldToggleTest {

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private class Harness(
        val vm: WorldBookDetailViewModel,
        val repo: WorldBookRepository,
        val membership: WorldMembershipService,
        val worldNativeDao: WorldNativeDao,
        val settingsFlow: MutableStateFlow<AppSettings>,
    )

    private fun buildHarness(worldOn: Boolean): Harness {
        val joinedChar = CharacterEntity(uuid = "c-joined", name = "苏晚", creationDate = 0L, joinedWorld = true)
        val nativeChar = CharacterEntity(uuid = "c-native", name = "陆远", creationDate = 0L, joinedWorld = true)
        val nativeRow = WorldNativeStateEntity(nativeId = "native:lu", recruitedCharacterUuid = "c-native")

        val repo = mockk<WorldBookRepository>(relaxed = true) {
            every { observeBook("book-1") } returns flowOf(null)
            every { observeEntriesForBook("book-1") } returns flowOf(emptyList())
            every { observeBoundCharacterUuids("book-1") } returns flowOf(emptyList())
        }
        val characterRepo = mockk<CharacterRepository>(relaxed = true) {
            every { observeAll() } returns flowOf(listOf(joinedChar, nativeChar))
            coEvery { this@mockk.get("c-joined") } returns joinedChar
            coEvery { this@mockk.get("c-native") } returns nativeChar
        }
        val worldNativeDao = mockk<WorldNativeDao> {
            every { observeAll() } returns flowOf(listOf(nativeRow))
            coEvery { getByRecruitedUuid("c-joined") } returns null
            coEvery { getByRecruitedUuid("c-native") } returns nativeRow
        }
        val membership = mockk<WorldMembershipService>(relaxed = true)
        val settingsFlow = MutableStateFlow(AppSettings(worldSystemEnabled = worldOn))
        val settingsRepo = mockk<SettingsRepository> {
            every { appSettings } returns settingsFlow
            coEvery { getAppSettings() } answers { settingsFlow.value }
        }
        val vm = WorldBookDetailViewModel(
            repository = repo,
            characterRepo = characterRepo,
            worldNativeDao = worldNativeDao,
            membershipService = membership,
            settingsRepository = settingsRepo,
            savedStateHandle = SavedStateHandle(mapOf("bookUuid" to "book-1")),
        )
        return Harness(vm, repo, membership, worldNativeDao, settingsFlow)
    }

    @Test
    fun `关闭态_已入世普通角色与原住民均可直接绑定解绑_零订阅nativeDao_零触membership`() {
        val h = buildHarness(worldOn = false)
        val scope = CoroutineScope(Dispatchers.Main + Job())
        try {
            scope.launch { h.vm.worldSystemEnabled.collect {} }
            scope.launch { h.vm.nativeCharacterUuids.collect {} }
            idle()

            assertFalse(h.vm.worldSystemEnabled.value)
            assertTrue(h.vm.nativeCharacterUuids.value.isEmpty())
            verify(exactly = 0) { h.worldNativeDao.observeAll() }

            h.vm.toggleCharacter("c-joined", bound = true)
            h.vm.toggleCharacter("c-native", bound = true)
            h.vm.toggleCharacter("c-native", bound = false)
            idle()

            coVerify(exactly = 1) { h.repo.bind("c-joined", "book-1") }
            coVerify(exactly = 1) { h.repo.bind("c-native", "book-1") }
            coVerify(exactly = 1) { h.repo.unbind("c-native", "book-1") }
            coVerify(exactly = 0) { h.membership.leaveAndBindWorldBook(any(), any(), any(), any()) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `开启态_恢复原住民集合与入世和原住民新绑阻拦_并允许原住民摘除关闭期残留绑定`() {
        val h = buildHarness(worldOn = true)
        val scope = CoroutineScope(Dispatchers.Main + Job())
        try {
            scope.launch { h.vm.worldSystemEnabled.collect {} }
            scope.launch { h.vm.nativeCharacterUuids.collect {} }
            idle()

            assertTrue(h.vm.worldSystemEnabled.value)
            assertEquals(setOf("c-native"), h.vm.nativeCharacterUuids.value)

            h.vm.toggleCharacter("c-joined", bound = true)
            h.vm.toggleCharacter("c-native", bound = true)
            idle()

            coVerify(exactly = 0) { h.repo.bind("c-joined", "book-1") }
            coVerify(exactly = 0) { h.repo.bind("c-native", "book-1") }

            // 卷四 R1 🟡-1：开启态下允许解绑关闭期给原住民/入世角色临时绑定的世界书，杜绝详情页死锁
            h.vm.toggleCharacter("c-native", bound = false)
            h.vm.toggleCharacter("c-joined", bound = false)
            idle()
            coVerify(exactly = 1) { h.repo.unbind("c-native", "book-1") }
            coVerify(exactly = 1) { h.repo.unbind("c-joined", "book-1") }
        } finally {
            scope.cancel()
        }
    }
}
