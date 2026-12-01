package com.situ.aichat.pet

import android.content.Context
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.situ.aichat.R
import com.situ.aichat.data.local.dao.NotificationTemplateDao
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.notification.NotificationAlarmScheduler
import com.situ.aichat.notification.NotificationFallbackText
import com.situ.aichat.notification.NotificationPayload
import com.situ.aichat.notification.Notifier
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 宠物温柔陪伴提醒的精确闹钟调度器（卷三 §3.5 升级）：
 * 覆盖 4 类闹钟（散步归来 / AI 共育纸条 / 饥饿轻拍 / 旧病态清理），严守单角色静音开关与
 * 全局免打扰静默时段顺延；每次重排先撤全部 4 类旧闹钟再排选中项，杜绝悬挂错类闹钟。
 */
@Singleton
class PetReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val petRepository: PetRepository,
    private val characterRepository: CharacterRepository,
    private val templateDao: NotificationTemplateDao,
    private val alarmScheduler: NotificationAlarmScheduler,
) {

    /** 为所有宠物重算重排（读一次 settings；宠物系统关或角色静音时逐只撤销）。 */
    suspend fun rescheduleAll(now: Long = System.currentTimeMillis()) {
        val settings = settingsRepo.getAppSettings()
        val pets = petRepository.getAll()
        Log.d(TAG, "宠物提醒全量重排·共 ${pets.size} 只")
        for (pet in pets) reschedule(pet, settings, now)
    }

    /** 重排单只宠物：先撤 4 类旧闹钟，再校验开关/角色静音/免打扰顺延后排程。 */
    suspend fun reschedule(
        pet: CharacterPetEntity,
        settings: AppSettings,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        cancelForCharacter(pet.characterUuid)
        if (!settings.petSystemEnabled) {
            Log.i(TAG, "宠物提醒跳过·宠物系统未开 char=${pet.characterUuid}")
            return
        }
        if (!settingsRepo.isCharacterNotificationEnabled(pet.characterUuid)) {
            Log.i(TAG, "宠物提醒跳过·角色已静音 char=${pet.characterUuid}")
            return
        }

        val character = characterRepository.get(pet.characterUuid) ?: run {
            Log.i(TAG, "宠物提醒跳过·角色已删 char=${pet.characterUuid}")
            return
        }

        val primaryPlan = PetReminderPredictor.computePlan(pet, settings, now)
        val coParentPlan = PetReminderPredictor.computeCoParentPlan(pet, now)

        val chosenPlan: PetReminderPredictor.Plan
        val body: String
        when {
            primaryPlan?.category == PetReminderPredictor.CATEGORY_WALK_DONE -> {
                chosenPlan = primaryPlan
                body = context.getString(R.string.pet_notif_walk_done, pet.name.ifBlank { character.name })
            }
            coParentPlan != null && (primaryPlan == null || coParentPlan.fireAtMillis < primaryPlan.fireAtMillis) -> {
                chosenPlan = coParentPlan
                body = context.getString(
                    R.string.pet_notif_coparent_note,
                    character.name,
                    pet.name.ifBlank { character.name },
                )
            }
            primaryPlan != null -> {
                chosenPlan = primaryPlan
                body = resolveTemplateOrFallback(pet.characterUuid, primaryPlan.category) ?: return
            }
            else -> {
                Log.d(TAG, "宠物提醒跳过·无需提醒 char=${pet.characterUuid}")
                return
            }
        }

        val fireAt = PetReminderPredictor.deferPastQuietHours(chosenPlan.fireAtMillis, settings, zone)
        val key = requestKey(pet.characterUuid, chosenPlan.category)
        val payload = NotificationPayload(
            notificationId = key.hashCode(),
            title = pet.name.ifBlank { character.name },
            body = body,
            characterId = pet.characterUuid,
            category = Notifier.CATEGORY_PET,
            requestKey = key,
            scheduledAtMillis = fireAt,
        )
        alarmScheduler.scheduleExact(key, fireAt, payload)
    }

    private suspend fun resolveTemplateOrFallback(characterUuid: String, category: String): String? {
        return templateDao.forCategory(characterUuid, category).randomOrNull()?.content
            ?: NotificationFallbackText.pick(context, category).takeIf { it.isNotBlank() }?.also {
                Log.i(TAG, "宠物提醒·无文案模板→保底短句 char=$characterUuid cat=$category")
            }
            ?: run {
                Log.i(TAG, "宠物提醒跳过·无文案模板且无保底 char=$characterUuid cat=$category")
                null
            }
    }

    /** 撤掉某角色宠物的全部 4 类提醒闹钟（删角色前与每次重排前调用）。 */
    fun cancelForCharacter(characterUuid: String) {
        purgeRequestKeys(characterUuid).forEach { alarmScheduler.cancel(it) }
    }

    /** 删角色专用——撤全部 4 类闹钟之外，连已弹宠物通知一并撤下通知栏。 */
    fun purgeForCharacter(characterUuid: String) {
        cancelForCharacter(characterUuid)
        val nm = NotificationManagerCompat.from(context)
        purgeRequestKeys(characterUuid).forEach { nm.cancel(it.hashCode()) }
    }

    companion object {
        private const val TAG = "PetReminderScheduler"

        private fun requestKey(characterUuid: String, category: String): String =
            "aichat_pet_${characterUuid}_$category"

        /** 删角色撤已弹宠物通知的候选 key 闭集（全部 4 类）。纯函数便于单测。 */
        internal fun purgeRequestKeys(characterUuid: String): List<String> = listOf(
            requestKey(characterUuid, PetReminderPredictor.CATEGORY_HUNGRY),
            requestKey(characterUuid, PetReminderPredictor.CATEGORY_SICK),
            requestKey(characterUuid, PetReminderPredictor.CATEGORY_WALK_DONE),
            requestKey(characterUuid, PetReminderPredictor.CATEGORY_CO_PARENT),
        )
    }
}
