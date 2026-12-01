package com.situ.aichat.ui.pet.web

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.personalityType
import com.situ.aichat.ui.pet.PetMoodType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * 3D 宠物舞台 Kotlin → JS 协议报文序列化器与纯函数工具（键名与图纸 §3.5 逐字锁定）。
 */
internal object PetWebData {

    private val json = Json { encodeDefaults = true }

    @Serializable
    private data class InitPayload(
        val species: String,
        val stage: String,
        val coatId: String,
        val finish: String,
        val personality: String,
        val head: String,
        val neck: String,
        val back: String,
        val prop: String,
        val aura: Boolean,
        val skin: String,
        val time: String,
        val dark: Boolean,
        val mood: String,
        val napping: Boolean,
        val walking: Boolean,
        val reduceMotion: Boolean,
        val lowPower: Boolean,
    )

    @Serializable
    private data class UpdatePetPayload(
        val species: String,
        val stage: String,
        val coatId: String,
        val finish: String,
        val personality: String,
        val head: String,
        val neck: String,
        val back: String,
        val prop: String,
        val aura: Boolean,
        val mood: String,
        val napping: Boolean,
        val walking: Boolean,
    )

    @Serializable
    private data class EnvironmentPayload(
        val skin: String,
        val time: String,
        val dark: Boolean,
    )

    @Serializable
    private data class FlagsPayload(
        val reduceMotion: Boolean,
        val lowPower: Boolean,
    )

    fun initJson(
        pet: CharacterPetEntity,
        skin: String,
        time: String,
        dark: Boolean,
        mood: PetMoodType,
        napping: Boolean,
        walking: Boolean,
        reduceMotion: Boolean,
        lowPower: Boolean,
    ): String {
        val a = PetAppearanceCatalog.resolve(pet)
        return json.encodeToString(
            InitPayload(
                species = a.speciesRaw,
                stage = a.stageRaw,
                coatId = a.coatId,
                finish = a.finishRaw,
                personality = pet.personalityType.raw,
                head = a.headAccId,
                neck = a.neckAccId,
                back = a.backAccId,
                prop = a.propAccId,
                aura = a.auraActive,
                skin = skin,
                time = time,
                dark = dark,
                mood = moodRaw(mood),
                napping = napping,
                walking = walking,
                reduceMotion = reduceMotion,
                lowPower = lowPower,
            ),
        )
    }

    fun updatePetJson(
        pet: CharacterPetEntity,
        mood: PetMoodType,
        napping: Boolean,
        walking: Boolean,
    ): String {
        val a = PetAppearanceCatalog.resolve(pet)
        return json.encodeToString(
            UpdatePetPayload(
                species = a.speciesRaw,
                stage = a.stageRaw,
                coatId = a.coatId,
                finish = a.finishRaw,
                personality = pet.personalityType.raw,
                head = a.headAccId,
                neck = a.neckAccId,
                back = a.backAccId,
                prop = a.propAccId,
                aura = a.auraActive,
                mood = moodRaw(mood),
                napping = napping,
                walking = walking,
            ),
        )
    }

    fun environmentJson(skin: String, time: String, dark: Boolean): String =
        json.encodeToString(EnvironmentPayload(skin = skin, time = time, dark = dark))

    fun flagsJson(reduceMotion: Boolean, lowPower: Boolean): String =
        json.encodeToString(FlagsPayload(reduceMotion = reduceMotion, lowPower = lowPower))

    /** 4 时段分桶（与 PetMoodBackground 时间感知边界一致）：6..11 晨 / 12..17 午 / 18..21 暮 / 22..5 夜。 */
    fun timeOfDayBucket(hour: Int): String = when {
        hour in 6..11 -> "morning"
        hour in 12..17 -> "afternoon"
        hour in 18..21 -> "sunset"
        else -> "night"
    }

    fun moodRaw(mood: PetMoodType): String = mood.name.lowercase(Locale.ROOT)

    fun formatTiltCall(gx: Float, gy: Float): String = String.format(
        Locale.ROOT,
        "setTilt(%.3f, %.3f)",
        gx.coerceIn(-1f, 1f),
        gy.coerceIn(-1f, 1f),
    )

    fun snapshotRequestId(petUuid: String, appearanceHash: String): String = "$petUuid:$appearanceHash"

    fun parseSnapshotRequestId(requestId: String): Pair<String, String>? {
        val idx = requestId.lastIndexOf(':')
        if (idx <= 0 || idx >= requestId.lastIndex) return null
        val uuid = requestId.substring(0, idx)
        val hash = requestId.substring(idx + 1)
        if (uuid.isBlank() || hash.isBlank()) return null
        return uuid to hash
    }
}
