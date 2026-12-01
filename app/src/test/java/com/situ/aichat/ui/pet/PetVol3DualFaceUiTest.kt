package com.situ.aichat.ui.pet

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.DiaryEntryEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.ui.chat.MessageRow
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.diary.DiaryEntryCard
import com.situ.aichat.ui.world.InteriorPcard
import com.situ.aichat.world.stage.StagedPet
import com.situ.aichat.ui.liuli.chat.LiuliFoldState
import com.situ.aichat.ui.liuli.chat.LiuliMessageRow
import com.situ.aichat.ui.liuli.chat.LiuliReactionState
import com.situ.aichat.ui.liuli.chat.liuliNoopRowActions
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-2：宠物重构卷三双脸 UI 屏测（Robolectric `zh-rCN-w411dp-h891dp`）。
 * 覆盖：暖陶 `MessageRow` / 琉璃 `LiuliMessageRow` 萌宠气泡（Chunk 2）、后续追加日记卡与世界卡片（Chunk 3/4）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class PetVol3DualFaceUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    private val samplePet = CharacterPetEntity(
        uuid = "pet-1",
        name = "奶团",
        speciesRaw = "cat",
        personalityTypeRaw = "lively",
        growthStageRaw = "adult",
        hunger = 20,
        cleanliness = 90,
        happiness = 95,
        health = 100,
        petMetadataJson = PetJson.encodeMetadata(PetMetadata.EMPTY),
        characterUuid = "char-1",
    )

    private val samplePetMessage = MessageEntity(
        messageUUID = "m-pet-1",
        conversationUuid = "conv-1",
        roleRaw = "assistant",
        content = "喵~ 蹭蹭你",
        timestamp = 1_764_576_000_000L,
        isPetMessage = true,
        isContentRevealed = true,
    )

    @Test
    fun 暖陶MessageRow渲染宠物气泡_展示署名与正文并点击触发onOpenPet() {
        var openedCount = 0
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                MessageRow(
                    message = samplePetMessage,
                    topPadding = 0.dp,
                    characterName = "小雨",
                    avatarPath = null,
                    userName = "阿哲",
                    userAvatarPath = null,
                    customStickers = emptyList(),
                    isVoicePlaying = false,
                    voiceProgress = { 0f },
                    actions = liuliNoopRowActions,
                    canRegenerate = false,
                    deliveryRead = null,
                    pet = samplePet,
                    onOpenPet = { openedCount++ },
                )
            }
        }

        compose.onNodeWithText("奶团 · 🐾", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("喵~ 蹭蹭你", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("奶团", substring = true).performClick()
        assertEquals(1, openedCount)
    }

    @Test
    fun 琉璃LiuliMessageRow渲染宠物气泡_展示署名与正文并点击触发onOpenPet() {
        var openedCount = 0
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                LiuliMessageRow(
                    message = samplePetMessage,
                    topPadding = 0.dp,
                    characterName = "小雨",
                    avatarPath = null,
                    userName = "阿哲",
                    userAvatarPath = null,
                    customStickers = emptyList(),
                    isVoicePlaying = false,
                    voiceProgress = { 0f },
                    actions = liuliNoopRowActions,
                    canRegenerate = false,
                    deliveryRead = null,
                    flightTracking = false,
                    reaction = LiuliReactionState(),
                    reduceMotion = true,
                    fold = LiuliFoldState(),
                    pet = samplePet,
                    onOpenPet = { openedCount++ },
                )
            }
        }

        compose.onNodeWithText("奶团 · 🐾", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("喵~ 蹭蹭你", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("奶团", substring = true).performClick()
        assertEquals(1, openedCount)
    }

    @Test
    fun DiaryEntryCard渲染宠物日记_匹配对应宠物并显示宠物日记角标() {
        val petDiary = DiaryEntryEntity(
            uuid = "diary-pet-1",
            content = "今天奶团晒了很久太阳，还抓到了一片落叶。",
            timestamp = 1_764_576_000_000L,
            moodEmoji = "😸",
            isAutoGenerated = true,
            isDraft = false,
            isPetDiary = true,
            petSpeciesRaw = "cat",
        )
        compose.setContent {
            DiaryEntryCard(
                entry = petDiary,
                commentCount = 0,
                pets = listOf(samplePet),
            )
        }

        compose.onNodeWithText("奶团的日记", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun InteriorPcard渲染世界宠物卡_展示宠物名与软萌近况副标() {
        val staged = StagedPet(
            petUuid = "pet-1",
            ownerUuid = "char-1",
            name = "奶团",
            speciesRaw = "cat",
            growthStageRaw = "adult",
            appearanceHash = "",
            moodHeadline = "元气满满，想贴贴",
        )
        compose.setContent {
            androidx.compose.foundation.layout.Row {
                InteriorPcard(
                    name = staged.name,
                    avatarPath = null,
                    statusLine = staged.moodHeadline,
                    isPet = true,
                    a11y = "宠物 奶团 带近况",
                    reduceMotion = true,
                    onClick = {},
                    pet = staged,
                )
                InteriorPcard(
                    name = staged.name,
                    avatarPath = null,
                    statusLine = "",
                    isPet = true,
                    a11y = "宠物 奶团 无近况",
                    reduceMotion = true,
                    onClick = {},
                    pet = staged,
                )
            }
        }

        val withHeadline = compose.onNodeWithContentDescription("宠物 奶团 带近况")
        val withoutHeadline = compose.onNodeWithContentDescription("宠物 奶团 无近况")
        withHeadline.assertIsDisplayed()
        withoutHeadline.assertIsDisplayed()
        val withHeight = withHeadline.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        val withoutHeight = withoutHeadline.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        org.junit.Assert.assertTrue(
            "带近况副标的宠物卡高度($withHeight)应严格高于无副标卡($withoutHeight)",
            withHeight > withoutHeight,
        )
    }
}
