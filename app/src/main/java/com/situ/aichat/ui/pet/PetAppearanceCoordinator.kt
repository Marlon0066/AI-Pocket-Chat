package com.situ.aichat.ui.pet

import android.content.Context
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetFinish
import com.situ.aichat.pet.PetGrowthEventType
import com.situ.aichat.pet.PetGrowthLogEntry
import com.situ.aichat.pet.PetGrowthService
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetSpecies
import com.situ.aichat.pet.PetTouchZone
import com.situ.aichat.pet.PetWalkDuration
import com.situ.aichat.pet.PetWalkService
import com.situ.aichat.pet.growthLog
import com.situ.aichat.pet.metadata
import com.situ.aichat.pet.species
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 宠物 3D 外观、共育手账、摸宠习惯与散步起步协作者（从 `PetDetailViewModel` 抽离，严控 VM 行数 ≤ 590）。
 * 所有写库均走 `PetWriteLock.withPetLock` 内重读最新实体再 `copy`，不覆盖并行进行的护理写入。
 */
@Singleton
class PetAppearanceCoordinator @Inject constructor(
    private val petRepository: PetRepository,
    private val petWriteLock: PetWriteLock,
    @param:ApplicationContext private val appContext: Context,
) {
    /** 切换 3D 物理材质（flocked / porcelain / vinyl）。 */
    suspend fun selectFinish(petUuid: String, finish: PetFinish): Boolean =
        petWriteLock.withPetLock(petUuid) {
            val fresh = petRepository.getByUuid(petUuid) ?: return@withPetLock false
            val md = fresh.metadata
            if (md.finishId == finish.raw) return@withPetLock true
            val updated = md.copy(finishId = finish.raw)
            petRepository.upsert(fresh.copy(petMetadataJson = PetJson.encodeMetadata(updated)))
            true
        }

    /** 切换当前物种手绘毛色（锁内校验属于当前物种合法毛色表，防止脏写）。 */
    suspend fun selectCoat(petUuid: String, coatId: String): Boolean =
        petWriteLock.withPetLock(petUuid) {
            val fresh = petRepository.getByUuid(petUuid) ?: return@withPetLock false
            if (!PetAppearanceCatalog.isValidCoat(fresh.species, coatId)) return@withPetLock false
            val md = fresh.metadata
            if (md.coatId == coatId) return@withPetLock true
            val updated = md.copy(coatId = coatId)
            petRepository.upsert(fresh.copy(petMetadataJson = PetJson.encodeMetadata(updated)))
            true
        }

    /** 切换 SPECIAL 满级星光光环开关。 */
    suspend fun toggleAura(petUuid: String): Boolean =
        petWriteLock.withPetLock(petUuid) {
            val fresh = petRepository.getByUuid(petUuid) ?: return@withPetLock false
            val md = fresh.metadata
            val updated = md.copy(auraEnabled = !md.auraEnabled)
            petRepository.upsert(fresh.copy(petMetadataJson = PetJson.encodeMetadata(updated)))
            true
        }

    /** 历史满级被旧版强制变种的宠物：免费一键恢复原物种并保留满级星光光环（幂等）。 */
    suspend fun restoreLegacyOriginalSpecies(
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): PetSpecies? = petWriteLock.withPetLock(petUuid) {
        val fresh = petRepository.getByUuid(petUuid) ?: return@withPetLock null
        val orig = PetGrowthService.legacyOriginalSpecies(fresh) ?: return@withPetLock null
        val updatedMd = fresh.metadata.copy(
            coatId = "",
            auraEnabled = true,
            unlockSource = "已恢复原物种",
        )
        val entry = PetGrowthLogEntry(
            id = UUID.randomUUID().toString(),
            timestamp = now,
            type = PetGrowthEventType.SPECIAL_EVENT.raw,
            summary = "恢复了原本的${orig.displayName}模样",
        )
        val updatedLog = (fresh.growthLog + entry).let { if (it.size > 50) it.takeLast(50) else it }
        petRepository.upsert(
            fresh.copy(
                speciesRaw = orig.raw,
                isHiddenSpecies = false,
                petMetadataJson = PetJson.encodeMetadata(updatedMd),
                petGrowthLogJson = PetJson.encodeGrowthLog(updatedLog),
            ),
        )
        orig
    }

    /** 将共育手账未读纸条标为已读（推进 `lastReadCoParentAt`）。 */
    suspend fun markCoParentNotesRead(
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): Boolean = petWriteLock.withPetLock(petUuid) {
        val fresh = petRepository.getByUuid(petUuid) ?: return@withPetLock false
        val md = fresh.metadata
        val latestNoteTs = md.coParentNotes.maxOfOrNull { it.timestamp } ?: 0L
        val targetReadAt = maxOf(now, latestNoteTs)
        if ((md.lastReadCoParentAt ?: 0L) >= targetReadAt) return@withPetLock true
        val updated = md.copy(lastReadCoParentAt = targetReadAt)
        petRepository.upsert(fresh.copy(petMetadataJson = PetJson.encodeMetadata(updated)))
        true
    }

    /** 静默记录摸宠偏好区（仅计入 head / cheek / belly / tail 触控区），自动刷新 `favoriteTouchZone`。 */
    suspend fun recordTouchZone(
        petUuid: String,
        zone: PetTouchZone,
    ): Boolean {
        val key = when (zone) {
            PetTouchZone.HEAD, PetTouchZone.CHEEK, PetTouchZone.BELLY, PetTouchZone.TAIL -> zone.raw
            PetTouchZone.RUB_PURR, PetTouchZone.NAP -> return false
        }
        return petWriteLock.withPetLock(petUuid) {
            val fresh = petRepository.getByUuid(petUuid) ?: return@withPetLock false
            val md = fresh.metadata
            val nextCounts = md.touchCounts + (key to ((md.touchCounts[key] ?: 0) + 1))
            val fav = nextCounts.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key })?.key ?: key
            val updated = md.copy(touchCounts = nextCounts, favoriteTouchZone = fav)
            petRepository.upsert(fresh.copy(petMetadataJson = PetJson.encodeMetadata(updated)))
            true
        }
    }

    /** 带选项（15/30分、伴侣同行、原子扣减行囊零食）出发散步。 */
    suspend fun startWalkWithOptions(
        petUuid: String,
        duration: PetWalkDuration = PetWalkDuration.EXPLORE,
        companionName: String? = null,
        snackItemId: String? = null,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean = petWriteLock.withPetLock(petUuid) {
        val fresh = petRepository.getByUuid(petUuid) ?: return@withPetLock false
        val started = PetWalkService.startWalk(
            pet = fresh,
            now = now,
            zone = zone,
            duration = duration,
            companionName = companionName,
            snackItemId = snackItemId,
        ) ?: return@withPetLock false
        petRepository.upsert(started)
        true
    }

    /** 持久化 3D 舞台离屏拍摄的双尺寸证件照。 */
    suspend fun saveSnapshots(
        petUuid: String,
        appearanceHash: String,
        portraitB64: String,
        fullB64: String,
    ): Boolean = PetSnapshotStore.saveSnapshots(
        context = appContext,
        petUuid = petUuid,
        appearanceHash = appearanceHash,
        portraitBase64 = portraitB64,
        fullBase64 = fullB64,
    )
}
