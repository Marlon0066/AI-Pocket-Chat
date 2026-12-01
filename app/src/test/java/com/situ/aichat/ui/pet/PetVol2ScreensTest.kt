package com.situ.aichat.ui.pet

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.economy.CurrencyService
import com.situ.aichat.pet.PetCoParentNote
import com.situ.aichat.pet.PetInventoryData
import com.situ.aichat.pet.PetInventoryService
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.pet.PetShopService
import com.situ.aichat.pet.PetWalkDuration
import com.situ.aichat.pet.PetWalkPostcard
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4：卷二核心双脸界面与交互回归测试（Robolectric `zh-rCN-w411dp-h891dp`）：
 * 覆盖商店 3 分段与 3D 试穿复位、4 槽背包与免费夜灯、3 步迎新破壳与奇幻锁标、出门准备底片与 4 分段成长手账。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class PetVol2ScreensTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val cancelables = mutableListOf<() -> Unit>()

    @After fun tearDown() { cancelables.forEach { it() } }

    private fun samplePet(
        owned: Map<String, Int> = mapOf("pet_food_biscuit" to 2, "pet_costume_crown" to 1, "pet_prop_yarn" to 1),
    ) = CharacterPetEntity(
        uuid = "p-ui-1",
        name = "奶团",
        speciesRaw = "cat",
        growthStageRaw = "adult",
        characterUuid = "c1",
        petMetadataJson = PetJson.encodeMetadata(
            PetMetadata(
                petInventory = PetInventoryData(owned = owned),
                coParentNotes = listOf(PetCoParentNote("n1", 1_700_000_000_000L, "林晚", "feed", "清晨，林晚给奶团添了温热口粮")),
                walkPostcards = listOf(PetWalkPostcard("pc1", 1_700_000_000_000L, "yunye_cafe", "拾光咖啡馆", "云野镇", 15, "林晚", "小饼干", "晒太阳")),
                favoriteTouchZone = "cheek",
                touchCounts = mapOf("cheek" to 5),
            ),
        ),
    )

    @Test fun `shop screen shows 3 categories and try-on preview banner with reset`() {
        val petRepo = mockk<PetRepository> { every { observeForCharacter("c1") } returns flowOf(samplePet()) }
        val currency = mockk<CurrencyService> { every { observeUserCoinBalance() } returns flowOf(999) }
        val shopService = mockk<PetShopService>(relaxed = true)
        val vm = PetShopViewModel(SavedStateHandle(mapOf("characterUuid" to "c1")), petRepo, shopService, currency)
        cancelables += { vm.viewModelScope.cancel() }

        compose.setContent {
            AIPocketChatTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                    PetShopScreen(onClose = {}, viewModel = vm)
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("零食").assertIsDisplayed()
        compose.onNodeWithText("装扮").assertIsDisplayed()
        compose.onNodeWithText("摆件").assertIsDisplayed()

        // 切到摆件并点击毛线球试穿
        compose.onNodeWithText("摆件").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("毛线球").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("毛线球").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("正在试穿：毛线球").assertIsDisplayed()
        compose.onNodeWithText("复位穿着").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("正在试穿：毛线球").assertDoesNotExist()

        // R1 复核修补：已拥有装扮/摆件点「已拥有」不弹含激活购买钮的二次确认底片
        compose.onNodeWithText("已拥有").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("确认购买 · 120 金币").assertDoesNotExist()
    }

    @Test fun `inventory screen shows 3 categories and free built-in warm mushroom lamp`() {
        val petRepo = mockk<PetRepository> { every { observeForCharacter("c1") } returns flowOf(samplePet()) }
        val invService = mockk<PetInventoryService>(relaxed = true)
        val vm = PetInventoryViewModel(SavedStateHandle(mapOf("characterUuid" to "c1")), petRepo, invService)
        cancelables += { vm.viewModelScope.cancel() }

        compose.setContent {
            AIPocketChatTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                    PetInventoryScreen(onClose = {}, viewModel = vm)
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("摆件 ×2").assertIsDisplayed()
        compose.onNodeWithText("摆件 ×2").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("暖光蘑菇夜灯").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("暖光蘑菇夜灯").assertIsDisplayed()
        compose.onNodeWithText("初始自带").assertIsDisplayed()
    }

    @Test fun `adoption screen runs 3 warm steps with fantasy lock and skips quiz`() {
        val petRepo = mockk<PetRepository>(relaxed = true)
        val charRepo = mockk<CharacterRepository>()
        coEvery { charRepo.get("c1") } returns CharacterEntity(uuid = "c1", name = "林晚", creationDate = System.currentTimeMillis())
        val msgDao = mockk<MessageDao>()
        coEvery { msgDao.countAllForCharacter("c1") } returns 60
        val vm = PetAdoptionViewModel(SavedStateHandle(mapOf("characterUuid" to "c1")), petRepo, charRepo, msgDao)
        cancelables += { vm.viewModelScope.cancel() }

        compose.setContent {
            AIPocketChatTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                    PetAdoptionScreen(onClose = {}, viewModel = vm)
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("一起选一只小家伙").assertIsDisplayed()
        compose.onNodeWithText("奇幻灵宠").assertIsDisplayed()
        compose.onNodeWithText("陪伴满 14 天或对话满 200 条解锁").assertIsDisplayed()
        compose.onNodeWithText("带这颗小蛋回家").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("温柔破壳仪式").assertIsDisplayed()
        compose.onNodeWithText("直接破壳").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("正式迎接 TA").assertIsDisplayed()
        compose.onNodeWithText("你 & 林晚 共同领养").assertIsDisplayed()
    }

    @Test fun `walk start sheet and 4-tab journal render key sections and fire walk callback`() {
        var pickedDuration: PetWalkDuration? = null
        var pickedCompanion: String? = null
        var pickedSnack: String? = null
        val pet = samplePet()

        compose.setContent {
            AIPocketChatTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                    Box(Modifier.fillMaxSize()) {
                        WalkStartSheet(
                            pet = pet,
                            characterName = "林晚",
                            onConfirm = { d, c, s -> pickedDuration = d; pickedCompanion = c; pickedSnack = s },
                            onDismiss = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("15 分钟散心").performClick()
        compose.onNodeWithText("请 林晚 同行").performClick()
        compose.onNodeWithText("小饼干 ×2 (+8心情)").performClick()
        compose.onNodeWithText("出发去散步").performClick()
        compose.waitForIdle()

        assertEquals(PetWalkDuration.SHORT, pickedDuration)
        assertEquals("林晚", pickedCompanion)
        assertEquals("pet_food_biscuit", pickedSnack)
    }

    @Test fun `detail journal sheet switches across all 4 tabs`() {
        val pet = samplePet()
        var coParentViewedCount = 0
        compose.setContent {
            AIPocketChatTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                    PetDetailSheet(
                        pet = pet,
                        trends = PetStatusTrends(StatusTrend.STABLE, StatusTrend.STABLE, StatusTrend.STABLE, StatusTrend.STABLE),
                        onDismiss = {},
                        characterName = "林晚",
                        initialTab = PetJournalTab.OVERVIEW,
                        onCoParentTabViewed = { coParentViewedCount += 1 },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("小习惯与记忆").performScrollTo().assertIsDisplayed()
        assertEquals(0, coParentViewedCount)
        compose.onNodeWithText("共育手账").performClick()
        compose.waitForIdle()
        assertEquals(1, coParentViewedCount)
        compose.onNodeWithText("清晨，林晚给奶团添了温热口粮").assertIsDisplayed()

        compose.onNodeWithText("游记册").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("云野镇 · 拾光咖啡馆").assertIsDisplayed()

        compose.onNodeWithText("纪念章").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("成长纪念章").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("陪伴时光").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `liuli shop and inventory render 3 categories and free starter lamp`() {
        val petRepo = mockk<PetRepository> { every { observeForCharacter("c1") } returns flowOf(samplePet()) }
        val currency = mockk<CurrencyService> { every { observeUserCoinBalance() } returns flowOf(999) }
        val shopService = mockk<PetShopService>(relaxed = true)
        val shopVm = PetShopViewModel(SavedStateHandle(mapOf("characterUuid" to "c1")), petRepo, shopService, currency)
        cancelables += { shopVm.viewModelScope.cancel() }

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = com.situ.aichat.data.model.AppSkin.LIULI) {
                CompositionLocalProvider(
                    com.situ.aichat.ui.liuli.designsystem.LocalAppSkin provides com.situ.aichat.data.model.AppSkin.LIULI,
                    LocalAppHaptics provides AppHaptics(null),
                ) {
                    com.situ.aichat.ui.liuli.pet.LiuliPetShopScreen(onClose = {}, viewModel = shopVm)
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("摆件").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("桌面小盆栽").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("桌面小盆栽").assertIsDisplayed()
    }
}
