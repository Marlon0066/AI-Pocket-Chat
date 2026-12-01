package com.situ.aichat.pet

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.situ.aichat.R
import com.situ.aichat.data.local.dao.CharacterDao
import com.situ.aichat.data.local.dao.PetDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.dao.WorldDao
import com.situ.aichat.data.local.dao.WorldNativeDao
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.WorldStateEntity
import com.situ.aichat.widget.PetGlanceWidget
import com.situ.aichat.widget.displaySubtitle
import com.situ.aichat.world.cast.WorldAffinityService
import com.situ.aichat.world.stage.WorldStageService
import com.situ.aichat.world.travel.WorldTravelService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-5：桌面拍立得小组件数据与昼夜底色 + 世界系统 `WorldStageService.castOf` 宠物 3D 字段单测。
 */
class PetWidgetAndWorldStageTest {

    private val now = 1_764_576_000_000L

    @Test
    fun toPetWidgetData填入软状态短句与近24h共育留痕_排除adopt与超时条目() {
        val freshPet = CharacterPetEntity(
            uuid = "p1",
            name = "奶团",
            speciesRaw = "cat",
            growthStageRaw = "adult",
            hunger = 25,
            cleanliness = 90,
            happiness = 95,
            health = 100,
            petMetadataJson = PetJson.encodeMetadata(
                PetMetadata(
                    coParentNotes = listOf(
                        PetCoParentNote(id = "n0", timestamp = now - 1_000L, characterName = "小雨", actionKind = "adopt", summary = "刚领养"),
                        PetCoParentNote(id = "n1", timestamp = now - 86_500_000L, characterName = "小雨", actionKind = "play", summary = "超时的陪玩"),
                        PetCoParentNote(id = "n2", timestamp = now - 3_600_000L, characterName = "小雨", actionKind = "feed", summary = "刚给奶团拌了温热小鱼干"),
                    ),
                ),
            ),
            characterUuid = "c1",
        )
        val data = freshPet.toPetWidgetData(now)
        assertEquals(petNeedHeadline(freshPet).headline, data.statusHeadline)
        assertEquals("刚给奶团拌了温热小鱼干", data.coParentSnippet)

        val walkingPet = freshPet.copy(
            petMetadataJson = PetJson.encodeMetadata(
                PetMetadata(
                    walkStartTime = now - 60_000L,
                    walkDurationMs = 900_000L,
                    coParentNotes = listOf(
                        PetCoParentNote(id = "n0", timestamp = now - 1_000L, characterName = "小雨", actionKind = "adopt", summary = "刚领养"),
                    ),
                ),
            ),
        )
        val walkingData = walkingPet.toPetWidgetData(now)
        assertTrue(walkingData.isWalking)
        assertEquals("", walkingData.statusHeadline)
        assertEquals("", walkingData.coParentSnippet)
    }

    @Test
    fun PetGlanceWidget昼夜微光四时段映射准确() {
        assertEquals(Color(0x22FFD59A), PetGlanceWidget.dayPhaseTint(6))
        assertEquals(Color(0x22FFD59A), PetGlanceWidget.dayPhaseTint(10))
        assertEquals(Color(0x1CFFE4B8), PetGlanceWidget.dayPhaseTint(11))
        assertEquals(Color(0x1CFFE4B8), PetGlanceWidget.dayPhaseTint(16))
        assertEquals(Color(0x26FF9E7D), PetGlanceWidget.dayPhaseTint(17))
        assertEquals(Color(0x26FF9E7D), PetGlanceWidget.dayPhaseTint(20))
        assertEquals(Color(0x2E5C6BC0), PetGlanceWidget.dayPhaseTint(21))
        assertEquals(Color(0x2E5C6BC0), PetGlanceWidget.dayPhaseTint(3))
    }

    @Test
    fun displaySubtitle散步中优先于共育留痕与软状态() {
        val ctx = mockk<Context>()
        every { ctx.getString(R.string.pet_widget_mood_walking) } returns "正在散步 🐾"
        val walkingWithNote = PetWidgetData(
            characterUuid = "c1",
            petName = "奶团",
            speciesRaw = "cat",
            growthStageRaw = "adult",
            hunger = 20,
            cleanliness = 90,
            happiness = 90,
            health = 100,
            isWalking = true,
            statusHeadline = "",
            coParentSnippet = "刚给奶团拌了温热小鱼干",
        )
        assertEquals("正在散步 🐾", displaySubtitle(ctx, walkingWithNote))
        val idleWithNote = walkingWithNote.copy(isWalking = false, statusHeadline = "元气满满")
        assertEquals("刚给奶团拌了温热小鱼干", displaySubtitle(ctx, idleWithNote))
    }

    @Test
    fun WorldStageService_castOf为家城宠物填充3D外观字段与近况副标() = runBlocking {
        val pet = CharacterPetEntity(
            uuid = "p-home",
            name = "奶团",
            speciesRaw = "dog",
            growthStageRaw = "teen",
            hunger = 20,
            cleanliness = 95,
            happiness = 90,
            health = 100,
            adoptedDate = 1000L,
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(equippedHeadId = "beret")),
            characterUuid = "char-1",
        )
        val characterDao = mockk<CharacterDao>()
        coEvery { characterDao.getInWorld() } returns emptyList()
        val worldNativeDao = mockk<WorldNativeDao>()
        coEvery { worldNativeDao.getAll() } returns emptyList()
        val petDao = mockk<PetDao>()
        coEvery { petDao.getAll() } returns listOf(pet)
        val worldDao = mockk<WorldDao>()
        coEvery { worldDao.getState() } returns WorldStateEntity(
            seed = 1L,
            userHomeCityId = "yunye",
            userTimezoneId = "Asia/Shanghai",
            createdAt = 1L,
        )

        val stageService = WorldStageService(
            characterDao = characterDao,
            scheduleDao = mockk<ScheduleDao>(relaxed = true),
            worldNativeDao = worldNativeDao,
            petDao = petDao,
            worldDao = worldDao,
            travelService = mockk<WorldTravelService>(relaxed = true),
            affinityService = mockk<WorldAffinityService>(relaxed = true),
        )

        val cast = stageService.castOf("yunye", now)
        assertEquals(1, cast.pets.size)
        val staged = cast.pets.first()
        assertEquals("p-home", staged.petUuid)
        assertEquals("dog", staged.speciesRaw)
        assertEquals("teen", staged.growthStageRaw)
        assertEquals(
            PetAppearanceCatalog.appearanceHash(PetAppearanceCatalog.resolve(pet)),
            staged.appearanceHash,
        )
        assertEquals(petNeedHeadline(pet).headline, staged.moodHeadline)
    }
}
