package com.situ.aichat.pet

import android.util.Log
import com.situ.aichat.data.local.dao.CharacterDao
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.economy.MilestoneRewardService
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 宠物启动批量维护：App 回前台时对所有宠物执行零负罪软衰减、旧负面态温柔自愈、
 * 本地 AI 伴侣代养与进化检查，再触发每日宠物日记。由 [com.situ.aichat.ui.AppViewModel] 在 ON_RESUME 调用。
 */
@Singleton
class PetMaintenanceService @Inject constructor(
    private val settingsRepo: SettingsRepository,
    private val petRepository: PetRepository,
    private val petWriteLock: PetWriteLock,
    private val petDiaryGenerationService: PetDiaryGenerationService,
    private val milestoneRewardService: MilestoneRewardService,
    private val characterDao: CharacterDao,
) {
    suspend fun runStartupMaintenance(
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val settings = settingsRepo.getAppSettings()
        if (!settings.petSystemEnabled) return

        // 软衰减 → 旧态自愈 → 本地 AI 代养 → 进化检查；单宠持锁串行，防与互动写库互覆。
        val pets = petRepository.getAll()
        var maintained = 0
        for (pet in pets) {
            val characterName = characterDao.getByUuid(pet.characterUuid)?.name.orEmpty()
            val written = petWriteLock.withPetLock(pet.uuid) {
                val fresh = petRepository.getByUuid(pet.uuid) ?: return@withPetLock null
                val decayed = PetCareService.applyDecay(fresh, settings, now, zone, characterName)
                val healed = PetCareService.healLegacyNeglectIfNeeded(decayed, characterName, now)
                val coParented = PetCoParentService.coParentIfDue(healed, characterName, now, zone).pet
                val evolveResult = PetGrowthService.checkAndEvolve(coParented, now)
                if (evolveResult.pet === fresh) return@withPetLock null
                petRepository.upsert(evolveResult.pet)
                evolveResult
            } ?: continue
            maintained++
            // 进化金币奖励在锁外发放（写用户钱包，不持宠物锁）。
            if (written.didEvolve) milestoneRewardService.rewardPetEvolution(written.pet.uuid, written.pet.name, written.newStage, now)
        }
        if (maintained > 0) Log.d(TAG, "宠物批量维护：$maintained/${pets.size} 只有更新")

        // 宠物日记自动生成（每天一次；自带开关/今日去重/API 守卫）。
        petDiaryGenerationService.checkAndAutoGenerate(now, zone)
    }

    private companion object {
        const val TAG = "PetMaintenance"
    }
}
