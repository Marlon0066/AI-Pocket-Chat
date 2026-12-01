package com.situ.aichat.ui.pet

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.pet.PetFinish
import com.situ.aichat.pet.PetGrowthStage
import com.situ.aichat.pet.PetSpecies
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.designsystem.LocalAppSkin
import com.situ.aichat.ui.liuli.glass.LiuliGlassHost
import com.situ.aichat.ui.liuli.pet.LiuliPetAppearanceSheet
import com.situ.aichat.ui.theme.AIPocketChatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-7：验证暖陶与琉璃两套外观抽屉均展示 3 种物理质感与当前物种全部毛色、点击回调正确，
 * 且满级星光光环开关仅在 SPECIAL 阶段显示。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class PetAppearanceSheetTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `clay appearance sheet shows 3 finishes and species coats and hides aura below SPECIAL`() {
        val pickedFinishes = mutableListOf<PetFinish>()
        val pickedCoats = mutableListOf<String>()

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                    PetAppearanceSheet(
                        species = PetSpecies.CAT,
                        growthStage = PetGrowthStage.ADULT,
                        selectedFinish = PetFinish.FLOCKED,
                        selectedCoatId = "ginger",
                        auraEnabled = true,
                        onSelectFinish = { pickedFinishes += it },
                        onSelectCoat = { pickedCoats += it },
                        onToggleAura = {},
                        onDismiss = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("外观与质感").assertIsDisplayed()
        compose.onNodeWithText("植绒毛绒").assertIsDisplayed()
        compose.onNodeWithText("哑光瓷偶").assertIsDisplayed()
        compose.onNodeWithText("琉璃镜面").assertIsDisplayed()
        compose.onNodeWithText("奶油暖橘").assertIsDisplayed()
        compose.onNodeWithText("银渐层").assertIsDisplayed()
        compose.onNodeWithText("温柔三花").assertIsDisplayed()
        compose.onNodeWithText("雪白异瞳").assertIsDisplayed()
        compose.onNodeWithText("满级星光光环").assertDoesNotExist()

        compose.onNodeWithText("哑光瓷偶").performClick()
        compose.onNodeWithText("温柔三花").performClick()
        compose.waitForIdle()

        assertEquals(listOf(PetFinish.PORCELAIN), pickedFinishes)
        assertEquals(listOf("calico"), pickedCoats)
    }

    @Test
    fun `liuli appearance sheet inside LiuliGlassHost shows SPECIAL aura toggle and fires callbacks`() {
        val pickedFinishes = mutableListOf<PetFinish>()
        val pickedCoats = mutableListOf<String>()
        var auraToggled = 0

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(
                    LocalAppSkin provides AppSkin.LIULI,
                    LocalAppHaptics provides AppHaptics(null),
                ) {
                    LiuliGlassHost(
                        modifier = Modifier.fillMaxSize(),
                        content = {
                            Box(Modifier.fillMaxSize())
                            LiuliPetAppearanceSheet(
                                species = PetSpecies.DRAGON,
                                growthStage = PetGrowthStage.SPECIAL,
                                selectedFinish = PetFinish.FLOCKED,
                                selectedCoatId = "matcha",
                                auraEnabled = true,
                                onSelectFinish = { pickedFinishes += it },
                                onSelectCoat = { pickedCoats += it },
                                onToggleAura = { auraToggled++ },
                                onDismiss = {},
                            )
                        },
                        overlay = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("植绒毛绒").assertIsDisplayed()
        compose.onNodeWithText("抹茶薄荷").assertIsDisplayed()
        compose.onNodeWithText("晚霞蜜桃").assertIsDisplayed()
        compose.onNodeWithText("星空蓝金").assertIsDisplayed()
        compose.onNodeWithText("满级星光光环").assertIsDisplayed()

        compose.onNodeWithText("琉璃镜面").performClick()
        compose.onNodeWithText("星空蓝金").performClick()
        compose.onNode(isToggleable()).performClick()
        compose.waitForIdle()

        assertEquals(listOf(PetFinish.VINYL), pickedFinishes)
        assertEquals(listOf("starlight"), pickedCoats)
        assertEquals(1, auraToggled)
    }
}
