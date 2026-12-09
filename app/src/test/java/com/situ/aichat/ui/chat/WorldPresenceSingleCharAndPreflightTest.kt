package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.dao.CharacterDao
import com.situ.aichat.data.local.dao.PetDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.dao.WorldDao
import com.situ.aichat.data.local.dao.WorldNativeDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.WorldStateEntity
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.tts.TtsConfiguration
import com.situ.aichat.tts.TtsConfigurationRepository
import com.situ.aichat.tts.TtsProviderType
import com.situ.aichat.ui.voicecall.VoiceCallPreflightViewModel
import com.situ.aichat.ui.voicecall.VoiceSetupNeed
import com.situ.aichat.world.WorldIds
import com.situ.aichat.world.cast.WorldAffinityService
import com.situ.aichat.world.stage.WorldPresenceLine
import com.situ.aichat.world.stage.WorldStageService
import com.situ.aichat.world.travel.WorldPresence
import com.situ.aichat.world.travel.WorldTravelService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * T2-11（卷一 §3.2 #5 / E10）：
 * 1. `WorldStageService.presenceLineFor` 直调单角色 `stageCharacter`，0 次调用全城 `characterDao.getInWorld()` /
 *    `worldNativeDao.getAll()` / `petDao.getAll()`；
 * 2. `VoiceCallPreflightViewModel.check` 双空音色与 `TtsProviderType.SYSTEM` 均 0 次调用 `ttsConfigRepo.getApiKey()`。
 */
class WorldPresenceSingleCharAndPreflightTest {

    @Test
    fun worldStagePresenceLineFor_neverLoadsFullCityCast() = runBlocking {
        val charUuid = "char-in-world"
        val characterDao: CharacterDao = mockk(relaxed = true)
        coEvery { characterDao.getByUuid(charUuid) } returns CharacterEntity(
            uuid = charUuid,
            name = "林栀",
            creationDate = 100L,
            joinedWorld = true,
            worldHomeCityId = WorldIds.HOME_CITY_ID,
        )
        val scheduleDao: ScheduleDao = mockk(relaxed = true)
        coEvery { scheduleDao.scheduleFor(charUuid, any()) } returns null
        val worldNativeDao: WorldNativeDao = mockk(relaxed = true)
        val petDao: PetDao = mockk(relaxed = true)
        val worldDao: WorldDao = mockk(relaxed = true)
        coEvery { worldDao.getState() } returns WorldStateEntity(seed = 42L, createdAt = 100L)
        val travelService: WorldTravelService = mockk(relaxed = true)
        coEvery { travelService.characterPresence(charUuid, any()) } returns WorldPresence(
            cityId = WorldIds.HOME_CITY_ID,
            inTransitToCityId = null,
            arriveAtMs = null,
        )
        val affinityService: WorldAffinityService = mockk(relaxed = true)

        val service = WorldStageService(
            characterDao = characterDao,
            scheduleDao = scheduleDao,
            worldNativeDao = worldNativeDao,
            petDao = petDao,
            worldDao = worldDao,
            travelService = travelService,
            affinityService = affinityService,
        )

        val line = service.presenceLineFor(charUuid, nowMs = 1_700_000_000_000L)
        assertNotNull(line)
        assertEquals(WorldPresenceLine.Kind.IN_TOWN, line!!.kind)

        coVerify(exactly = 0) { characterDao.getInWorld() }
        coVerify(exactly = 0) { worldNativeDao.getAll() }
        coVerify(exactly = 0) { petDao.getAll() }
        coVerify(exactly = 0) { affinityService.ensureSeeded() }
    }

    @Test
    fun voiceCallPreflight_skipsApiKeyKeystoreReadForBlankVoicesAndSystemProvider() = runBlocking {
        val characterRepo: CharacterRepository = mockk(relaxed = true)
        val ttsConfigRepo: TtsConfigurationRepository = mockk(relaxed = true)

        // 1) 双空音色：直接返回 CHARACTER_VOICE，0 次查配置与 Keystore API Key
        coEvery { characterRepo.get("char-blank") } returns CharacterEntity(
            uuid = "char-blank",
            name = "无音色",
            creationDate = 100L,
            voiceIdentifier = "",
            remoteVoiceID = "",
        )
        val vm = VoiceCallPreflightViewModel(characterRepo, ttsConfigRepo)
        val blankInfo = vm.check("char-blank")
        assertNotNull(blankInfo)
        assertEquals(VoiceSetupNeed.CHARACTER_VOICE, blankInfo!!.need)
        coVerify(exactly = 0) { ttsConfigRepo.getConfiguration() }
        coVerify(exactly = 0) { ttsConfigRepo.getApiKey() }

        // 2) SYSTEM 引擎 + 已选系统音色：返回 null（可拨号），0 次查 Keystore API Key
        coEvery { characterRepo.get("char-sys") } returns CharacterEntity(
            uuid = "char-sys",
            name = "系统音色",
            creationDate = 100L,
            voiceIdentifier = "zh-CN-voice-1",
            remoteVoiceID = "",
        )
        coEvery { ttsConfigRepo.getConfiguration() } returns TtsConfiguration(providerType = TtsProviderType.SYSTEM)
        val sysInfo = vm.check("char-sys")
        assertNull("系统音色已配齐应直接放行", sysInfo)
        coVerify(exactly = 0) { ttsConfigRepo.getApiKey() }
    }
}
