package com.situ.aichat.ui.pet

import androidx.lifecycle.SavedStateHandle
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.economy.CurrencyService
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetItemCatalog
import com.situ.aichat.pet.PetItemCategory
import com.situ.aichat.pet.PetShopService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-2：商店 3D 实时试穿纯内存态（零写库）、复位清除试穿、3 分类（含 PROP）过滤、
 * 以及购买严格直调既有 [PetShopService.purchase]（钱路原子性零退化）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PetShopTryOnViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(testDispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun createVm(
        petFlow: MutableStateFlow<CharacterPetEntity?>,
        shopService: PetShopService,
    ): PetShopViewModel {
        val petRepo = mockk<PetRepository> {
            every { observeForCharacter("c1") } returns petFlow
        }
        val currency = mockk<CurrencyService> {
            every { observeUserCoinBalance() } returns MutableStateFlow(1000)
        }
        return PetShopViewModel(
            savedStateHandle = SavedStateHandle(mapOf(PetShopViewModel.ARG_CHARACTER_UUID to "c1")),
            petRepository = petRepo,
            petShopService = shopService,
            currencyService = currency,
        )
    }

    @Test fun `togglePreview mutates only in-memory overrides with zero DB writes and resetPreview clears all`() = runTest {
        val pet = CharacterPetEntity(uuid = "p1", name = "球球", speciesRaw = "cat", characterUuid = "c1")
        val petFlow = MutableStateFlow<CharacterPetEntity?>(pet)
        val petRepo = mockk<PetRepository>(relaxed = true) {
            every { observeForCharacter("c1") } returns petFlow
        }
        val shopService = mockk<PetShopService>(relaxed = true)
        val currency = mockk<CurrencyService> {
            every { observeUserCoinBalance() } returns MutableStateFlow(500)
        }
        val vm = PetShopViewModel(
            savedStateHandle = SavedStateHandle(mapOf(PetShopViewModel.ARG_CHARACTER_UUID to "c1")),
            petRepository = petRepo,
            petShopService = shopService,
            currencyService = currency,
        )

        val crown = PetItemCatalog.find("pet_costume_crown")!!
        val yarn = PetItemCatalog.find("pet_prop_yarn")!!
        val biscuit = PetItemCatalog.find("pet_food_biscuit")!!

        // 零食不进入试穿态
        vm.togglePreview(biscuit)
        assertFalse(vm.previewOverrides.value.hasAny)

        // 装扮与摆件独立试穿，合成预览实体生效但原实体与仓库零修改
        vm.togglePreview(crown)
        vm.togglePreview(yarn)
        val ov = vm.previewOverrides.value
        assertEquals("crown", ov.headAccId)
        assertEquals("yarn", ov.propAccId)
        assertEquals("毛线球", ov.previewingItemName)
        val previewResolved = PetAppearanceCatalog.resolve(ov.applyTo(pet))
        assertEquals("crown", previewResolved.headAccId)
        assertEquals("yarn", previewResolved.propAccId)
        assertEquals("none", PetAppearanceCatalog.resolve(pet).headAccId) // 原实体未污染

        // 再点同件取消该槽试穿
        vm.togglePreview(yarn)
        assertNull(vm.previewOverrides.value.propAccId)
        assertEquals("crown", vm.previewOverrides.value.headAccId)

        // 复位清空全部试穿
        vm.resetPreview()
        assertFalse(vm.previewOverrides.value.hasAny)
        assertNull(vm.previewOverrides.value.previewingItemName)

        // 全程零写库、零扣币
        coVerify(exactly = 0) { petRepo.upsert(any()) }
        coVerify(exactly = 0) { shopService.purchase(any(), any(), any()) }
    }

    @Test fun `displayedItems covers PROP category and purchase delegates directly to PetShopService`() = runTest {
        val pet = CharacterPetEntity(uuid = "p1", name = "球球", speciesRaw = "dog", characterUuid = "c1")
        val petFlow = MutableStateFlow<CharacterPetEntity?>(pet)
        val shopService = mockk<PetShopService>()
        val yarn = PetItemCatalog.find("pet_prop_yarn")!!
        coEvery { shopService.purchase(yarn, "p1", any()) } returns PetShopService.PurchaseOutcome.Success(880)

        val vm = createVm(petFlow, shopService)
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.pet.collect() }
        advanceUntilIdle()

        assertEquals(3, vm.displayedItems(pet, PetItemCategory.PROP).size)
        assertEquals(11, vm.displayedItems(pet, PetItemCategory.COSTUME).size)

        val outcome = vm.purchase(yarn)
        assertEquals(PetShopService.PurchaseOutcome.Success(880), outcome)
        coVerify(exactly = 1) { shopService.purchase(yarn, "p1", any()) }

        // 余额不足 / 已拥有均透传 PetShopService 原子结果
        val crown = PetItemCatalog.find("pet_costume_crown")!!
        coEvery { shopService.purchase(crown, "p1", any()) } returns PetShopService.PurchaseOutcome.AlreadyOwned(crown.id)
        assertEquals(PetShopService.PurchaseOutcome.AlreadyOwned(crown.id), vm.purchase(crown))
        job.cancel()
    }
}
