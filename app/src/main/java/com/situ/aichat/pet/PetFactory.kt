package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import java.util.UUID
import kotlin.random.Random

/**
 * 领养建宠（卷二版）：随机分配性格、严格保留用户所选物种与合法手绘毛色（取消 3% 盲盒覆盖），
 * 并在传入 [characterName] 时写入首条共同领养纪念纸条（已读态，不弹未读红点）。
 */
object PetFactory {

    fun createAdoptedPet(
        name: String,
        selectedSpecies: PetSpecies,
        characterUuid: String,
        now: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
        selectedCoatId: String = "",
        characterName: String = "",
    ): CharacterPetEntity {
        val personality = PetPersonalityType.entries.random(random)
        val finalSpecies = selectedSpecies
        val validCoatId = if (selectedCoatId.isNotBlank() && PetAppearanceCatalog.isValidCoat(finalSpecies, selectedCoatId)) {
            selectedCoatId
        } else {
            ""
        }
        val initialNotes = if (characterName.isNotBlank()) {
            listOf(
                PetCoParentNote(
                    id = UUID.randomUUID().toString(),
                    timestamp = now,
                    characterName = characterName,
                    actionKind = "adopt",
                    summary = "你和${characterName}一起迎接了${name}回家",
                ),
            )
        } else {
            emptyList()
        }
        val metadata = PetMetadata(
            coatId = validCoatId,
            finishId = PetFinish.FLOCKED.raw,
            coParentNotes = initialNotes,
            lastReadCoParentAt = if (initialNotes.isNotEmpty()) now else null,
        )
        val log = listOf(
            PetGrowthLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = now,
                type = PetGrowthEventType.ADOPTED.raw,
                summary = "${name}被领养了！",
            ),
        )
        return CharacterPetEntity(
            uuid = UUID.randomUUID().toString(),
            name = name,
            speciesRaw = finalSpecies.raw,
            isHiddenSpecies = finalSpecies.isHidden,
            personalityTypeRaw = personality.raw,
            adoptedDate = now,
            characterUuid = characterUuid,
            petMetadataJson = PetJson.encodeMetadata(metadata),
            petGrowthLogJson = PetJson.encodeGrowthLog(log),
        )
    }
}
