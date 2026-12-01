package com.situ.aichat.pet

import com.situ.aichat.data.local.dao.PetDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetWriteLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 宠物温情高光朋友圈触发决策服务（卷三 §3.4 · 零碰 [PetShopMomentQueueService]）：
 * 在礼物 / 贵价商店分支均未命中时作为第 3 顺位候补触发，覆盖 4 类里程碑事件（迎新 / 成长升阶 /
 * 学会新才艺 / 散步带回新纪念品），每宠 48 小时硬冷却，严控防刷屏。
 */
@Singleton
class PetWarmMomentQueueService @Inject constructor(
    private val petDao: PetDao,
    private val petWriteLock: PetWriteLock,
) {

    enum class WarmEventKind {
        ADOPTED,
        EVOLVED,
        TRICK_LEARNED,
        WALK_SOUVENIR,
    }

    data class WarmMomentBranch(
        val petUuid: String,
        val kind: WarmEventKind,
        val promptHint: String,
    )

    suspend fun resolveWarmBranch(character: CharacterEntity, now: Long): WarmMomentBranch? {
        val pet = petDao.getForCharacter(character.uuid) ?: return null
        return resolveWarmBranch(pet, now)
    }

    suspend fun markPosted(petUuid: String, now: Long) {
        petWriteLock.withPetLock(petUuid) {
            val fresh = petDao.getByUuid(petUuid) ?: return@withPetLock
            val updatedJson = PetJson.encodeMetadata(fresh.metadata.copy(lastWarmMomentAt = now))
            petDao.upsert(fresh.copy(petMetadataJson = updatedJson))
        }
    }

    companion object {
        /** 每宠温情晒宠硬冷却：48 小时。 */
        const val COOLDOWN_MS: Long = 48L * 3_600_000L

        /** 事件有效窗口：仅认近 48 小时内发生的新事件。 */
        const val EVENT_WINDOW_MS: Long = 48L * 3_600_000L

        internal fun resolveWarmBranch(pet: CharacterPetEntity, now: Long): WarmMomentBranch? {
            if (pet.neglectPhase == PetNeglectPhase.RAN_AWAY) return null
            val md = pet.metadata
            if (md.lastWarmMomentAt?.let { now - it < COOLDOWN_MS } == true) return null

            val since = maxOf(now - EVENT_WINDOW_MS, md.lastWarmMomentAt ?: Long.MIN_VALUE)
            val name = pet.name.ifBlank { "the pet" }
            val speciesName = pet.species.displayName

            // 优先级 1：迎新领养
            if (pet.adoptedDate > since && pet.adoptedDate <= now) {
                return WarmMomentBranch(
                    petUuid = pet.uuid,
                    kind = WarmEventKind.ADOPTED,
                    promptHint = buildPromptHint(
                        petName = name,
                        milestoneFact = "You and your friend just welcomed a new $speciesName named $name home.",
                    ),
                )
            }

            // 优先级 2：成长升阶
            val evolved = pet.growthLog.lastOrNull {
                it.type == PetGrowthEventType.EVOLVED.raw && it.timestamp > since && it.timestamp <= now
            }
            if (evolved != null) {
                return WarmMomentBranch(
                    petUuid = pet.uuid,
                    kind = WarmEventKind.EVOLVED,
                    promptHint = buildPromptHint(
                        petName = name,
                        milestoneFact = "$name just grew into a new stage (${pet.growthStage.displayName}): ${evolved.summary}.",
                    ),
                )
            }

            // 优先级 3：学会新才艺
            val trick = pet.growthLog.lastOrNull {
                it.type == PetGrowthEventType.TRICK_LEARNED.raw && it.timestamp > since && it.timestamp <= now
            }
            if (trick != null) {
                return WarmMomentBranch(
                    petUuid = pet.uuid,
                    kind = WarmEventKind.TRICK_LEARNED,
                    promptHint = buildPromptHint(
                        petName = name,
                        milestoneFact = "$name just learned a new little trick: ${trick.summary}.",
                    ),
                )
            }

            // 优先级 4：散步带回新纪念品
            val souvenir = md.souvenirs.lastOrNull { it.obtainedDate > since && it.obtainedDate <= now }
            if (souvenir != null) {
                val detail = souvenir.eventDescription.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                return WarmMomentBranch(
                    petUuid = pet.uuid,
                    kind = WarmEventKind.WALK_SOUVENIR,
                    promptHint = buildPromptHint(
                        petName = name,
                        milestoneFact = "$name came back from a walk with a cute keepsake: ${souvenir.emoji}${souvenir.name}$detail.",
                    ),
                )
            }

            return null
        }

        private fun buildPromptHint(petName: String, milestoneFact: String): String = listOf(
            "[Pet Milestone Moment Inspiration]",
            milestoneFact,
            "Write a short, relaxed moment post (~30-80 chars in Chinese) sharing this little joy about $petName.",
            "- Keep it casual and grounded in everyday life — like casually posting a cute pet moment to friends.",
            "- Avoid overly sentimental clichés, preaching, or sounding repetitive.",
        ).joinToString("\n")
    }
}
