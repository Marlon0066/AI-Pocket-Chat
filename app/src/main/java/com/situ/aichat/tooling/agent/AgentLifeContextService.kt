package com.situ.aichat.tooling.agent

import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.OfflineMeetingMemoryRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.gift.GiftHistoryPromptService
import com.situ.aichat.moments.MomentChatContextService
import com.situ.aichat.offline.OfflineMeetingMemoryRenderer
import com.situ.aichat.pet.OtherPetInfo
import com.situ.aichat.pet.PetInventoryPromptService
import com.situ.aichat.pet.growthStage
import com.situ.aichat.pet.species
import com.situ.aichat.prompt.renderPetDetail
import com.situ.aichat.prompt.renderScheduleSummary
import com.situ.aichat.util.StringListJson
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `get_life_context(topic)` 六域只读按需查阅执行器（卷三 §2.1 / §3.2 / §9）：
 * 严格按当前会话 `characterUuid` 隔离（仅 `pet` 域附带既有「其他角色宠物」社交摘要）；
 * 纯只读零写库、零导入 `ui.*`、`gifts`/`economy` 绝不输出余额/月薪/价格/好感/本地路径。
 */
@Singleton
class AgentLifeContextService @Inject constructor(
    private val characterRepository: CharacterRepository,
    private val settingsRepository: SettingsRepository,
    private val scheduleDao: ScheduleDao,
    private val momentChatContextService: MomentChatContextService,
    private val petRepository: PetRepository,
    private val petInventoryPromptService: PetInventoryPromptService,
    private val giftDao: GiftDao,
    private val economicStateService: CharacterEconomicStateService,
    private val offlineMeetingMemoryRepository: OfflineMeetingMemoryRepository,
) {
    internal suspend fun query(
        characterUuid: String,
        userName: String,
        characterName: String,
        args: GetLifeContextArgs,
        inOfflineMode: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val raw = when (args.topic) {
            AgentLifeTopic.SCHEDULE -> querySchedule(characterUuid, inOfflineMode, nowMillis, zone)
            AgentLifeTopic.MOMENTS -> queryMoments(characterUuid, userName, characterName, args, nowMillis, zone)
            AgentLifeTopic.PET -> queryPet(characterUuid, userName, nowMillis, zone)
            AgentLifeTopic.GIFTS -> queryGifts(characterUuid, userName, args, nowMillis, zone)
            AgentLifeTopic.ECONOMY -> queryEconomy(characterUuid, args, nowMillis, zone)
            AgentLifeTopic.MEETING_DIARY -> queryMeetingDiary(characterUuid, args, zone)
        }
        return formatWithCap(raw)
    }

    private suspend fun querySchedule(characterUuid: String, inOfflineMode: Boolean, nowMillis: Long, zone: ZoneId): String {
        if (!settingsRepository.getAppSettings().scheduleSystemEnabled) return "当前未开启角色日程系统。"
        val todayDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val todayStartMillis = todayDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val todaySchedule = scheduleDao.scheduleFor(characterUuid, todayStartMillis)
        val todayEvents = todaySchedule?.let { scheduleDao.eventsForSchedule(it.uuid) } ?: emptyList()
        val recentDaysStartMillis = todayDate.minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()
        val recentEvents = scheduleDao.eventsForCharacterSince(characterUuid, recentDaysStartMillis)
        val rendered = renderScheduleSummary(todaySchedule, todayEvents, recentEvents, Instant.ofEpochMilli(nowMillis), defaultZone = zone)
        if (rendered.isBlank()) return "最近几天和今天暂无详细日程记录，可根据角色作息自然回应。"
        return if (inOfflineMode) "（当前正处于线下见面中，以下日程仅作生活背景参考，不要演成此刻正在做日程里的事。）\n$rendered" else rendered
    }

    private suspend fun queryMoments(
        characterUuid: String, userName: String, characterName: String,
        args: GetLifeContextArgs, nowMillis: Long, zone: ZoneId,
    ): String {
        val settings = settingsRepository.getAppSettings()
        val character = characterRepository.get(characterUuid) ?: return "未找到角色信息。"
        val ctx = momentChatContextService.buildMomentContext(character, userName, settings.scheduleSystemEnabled, nowMillis, zone, stableTimeLabels = false)
        if (ctx == null || ctx.isEmpty) return "最近 7 天你和${userName}在朋友圈暂无新动态或互动记录。"
        val charLines = splitMomentEntries(ctx.characterPostsSummary, "你发了动态：")
        val userLines = splitMomentEntries(ctx.userPostsSummary, "${userName}发了动态")
        val q = args.query ?: return renderMomentsSections(characterName, userName, charLines, userLines, args.limit)
        val matchedChar = charLines.filter { it.contains(q, ignoreCase = true) }
        val matchedUser = userLines.filter { it.contains(q, ignoreCase = true) }
        return if (matchedChar.isNotEmpty() || matchedUser.isNotEmpty()) {
            renderMomentsSections(characterName, userName, matchedChar, matchedUser, args.limit)
        } else {
            "未找到包含「$q」的动态，以下是最近 7 天全部朋友圈互动：\n" +
                renderMomentsSections(characterName, userName, charLines, userLines, args.limit)
        }
    }

    private fun splitMomentEntries(raw: String, entryMarker: String): List<String> {
        val nonBlank = raw.lines().filter { it.isNotBlank() }
        if (nonBlank.isEmpty() || nonBlank.none { it.contains(entryMarker) }) return nonBlank
        val entries = ArrayList<String>()
        for (line in nonBlank) {
            if (entries.isEmpty() || line.contains(entryMarker)) entries.add(line)
            else entries[entries.lastIndex] = entries.last() + "\n" + line
        }
        return entries
    }

    private fun renderMomentsSections(
        characterName: String, userName: String, charLines: List<String>, userLines: List<String>, limit: Int,
    ): String {
        val cap = limit.coerceAtLeast(1)
        val (shownChar, shownUser) = if (charLines.isEmpty() || userLines.isEmpty() || cap == 1) {
            val c = charLines.take(cap)
            c to userLines.take((cap - c.size).coerceAtLeast(0))
        } else {
            val targetChar = (cap + 1) / 2
            val targetUser = cap - targetChar
            val cCount = minOf(charLines.size, targetChar + (targetUser - userLines.size).coerceAtLeast(0))
            val uCount = minOf(userLines.size, cap - cCount)
            charLines.take(cCount) to userLines.take(uCount)
        }
        val parts = ArrayList<String>(2)
        if (shownChar.isNotEmpty()) parts.add("[你（$characterName）发的朋友圈动态]：\n" + shownChar.joinToString("\n"))
        if (shownUser.isNotEmpty()) parts.add("[${userName}发的朋友圈动态（你有互动的）]：\n" + shownUser.joinToString("\n"))
        return parts.joinToString("\n\n")
    }

    private suspend fun queryPet(characterUuid: String, userName: String, nowMillis: Long, zone: ZoneId): String {
        if (!settingsRepository.getAppSettings().petSystemEnabled) return "当前未开启宠物系统。"
        val pet = petRepository.getForCharacter(characterUuid) ?: return "你和${userName}目前还没有共同养宠物。"
        val otherPets = ArrayList<OtherPetInfo>()
        for (other in petRepository.getAll()) {
            if (other.characterUuid == characterUuid) continue
            val ownerName = characterRepository.get(other.characterUuid)?.name ?: continue
            otherPets.add(OtherPetInfo(ownerName, other.name, other.species, other.growthStage))
            if (otherPets.size >= OTHER_PETS_CAP) break
        }
        val recentPurchases = petInventoryPromptService.recentPetShopItemNames(nowMillis, zone, alignToCalendarDay = false)
        return renderPetDetail(pet, userName, otherPets, recentPurchases, nowMillis, alignToCalendarDay = false, voiceCall = false, zone = zone)
    }

    private suspend fun queryGifts(
        characterUuid: String, userName: String, args: GetLifeContextArgs, nowMillis: Long, zone: ZoneId,
    ): String {
        val userToChar = giftDao.userGiftsToCharacterDesc(characterUuid)
        val charToUser = giftDao.characterGiftsToUserDesc(characterUuid)
        if (userToChar.isEmpty() && charToUser.isEmpty()) return "目前你和${userName}还没有互送过礼物。"
        return GiftHistoryPromptService.renderForAgentTool(userToChar, charToUser, nowMillis, userName, args.query, args.limit, zone)
    }

    private suspend fun queryEconomy(characterUuid: String, args: GetLifeContextArgs, nowMillis: Long, zone: ZoneId): String {
        val state = economicStateService.resolveChatState(characterUuid, nowMillis, zone, alignToCalendarDay = false)
            ?: return "当前没有记录角色经济状况或近期花销。"
        val q = args.query
        val fetchLimit = if (q != null) ECONOMY_QUERY_POOL_LIMIT else args.limit
        val recent = economicStateService.recentEventSummaries(characterUuid, nowMillis, limit = fetchLimit, zone = zone, alignToCalendarDay = false)
        val lines = mutableListOf("<economic_state>", "压力档位:${state.level.promptLabel}", state.level.promptGuidance)
        val matched = if (q != null) recent.filter { it.contains(q, ignoreCase = true) } else recent
        when {
            recent.isEmpty() -> lines.add("最近 7 天暂无额外花销记录。")
            q != null && matched.isEmpty() -> {
                lines.add("未找到包含「$q」的花销记录，以下是近期花销摘要:")
                recent.take(args.limit).forEach { lines.add("- $it") }
            }
            else -> {
                lines.add("最近花销:")
                matched.take(args.limit).forEach { lines.add("- $it") }
            }
        }
        lines.add("</economic_state>")
        return lines.joinToString("\n")
    }

    private suspend fun queryMeetingDiary(characterUuid: String, args: GetLifeContextArgs, zone: ZoneId): String {
        offlineMeetingMemoryRepository.ensureSeeded(characterUuid)
        val allRows = offlineMeetingMemoryRepository.byCharacter(characterUuid)
        if (allRows.isEmpty()) {
            return characterRepository.get(characterUuid)?.offlineMeetingMemorySummary?.takeIf { it.isNotBlank() }
                ?: "你们目前还没有线下见面回忆记录。"
        }
        val sortedDesc = allRows.sortedByDescending { it.startedAtMillis }
        val meetings = sortedDesc.filter { it.kindRaw == "meeting" }
        val legacies = sortedDesc.filter { it.kindRaw == "legacy" && it.summary.isNotBlank() }
        val q = args.query
        if (meetings.isEmpty()) {
            if (legacies.isEmpty()) return "你们目前还没有线下见面回忆记录。"
            if (q == null) return legacies.take(args.limit).joinToString("\n\n") { it.summary.trim() }
            val matchedLegacies = legacies.filter { it.summary.contains(q, true) }
            return if (matchedLegacies.isNotEmpty()) {
                matchedLegacies.take(args.limit).joinToString("\n\n") { it.summary.trim() }
            } else {
                "未找到包含「$q」的见面日记，以下是过往见面回忆：\n" +
                    legacies.take(args.limit).joinToString("\n\n") { it.summary.trim() }
            }
        }
        if (q != null) {
            val matchedMeetings = meetings.filter {
                it.location.contains(q, true) || it.activity.contains(q, true) ||
                    it.summary.contains(q, true) || StringListJson.decode(it.highlightsJson).any { h -> h.contains(q, true) }
            }
            val matchedLegacies = legacies.filter { it.summary.contains(q, true) }
            if (matchedMeetings.isNotEmpty() || matchedLegacies.isNotEmpty()) {
                val blocks = matchedMeetings.take(args.limit).map { OfflineMeetingMemoryRenderer.renderMeeting(it, zone) }.toMutableList()
                val rem = args.limit - blocks.size
                if (rem > 0) matchedLegacies.take(rem).forEach { blocks.add(it.summary.trim()) }
                return blocks.joinToString("\n\n") + "\n\n（共 ${meetings.size} 次见面记录）"
            }
            val shown = meetings.take(args.limit)
            val body = shown.joinToString("\n\n") { OfflineMeetingMemoryRenderer.renderMeeting(it, zone) }
            return "未找到包含「$q」的见面日记，以下是最近 ${shown.size} 次完整见面回忆：\n$body\n\n（共 ${meetings.size} 次见面记录）"
        }
        val shown = meetings.take(args.limit)
        val blocks = shown.map { OfflineMeetingMemoryRenderer.renderMeeting(it, zone) }.toMutableList()
        val remaining = args.limit - shown.size
        if (remaining > 0 && legacies.isNotEmpty()) legacies.take(remaining).forEach { blocks.add(it.summary.trim()) }
        return blocks.joinToString("\n\n") + "\n\n（共 ${meetings.size} 次见面记录）"
    }

    private fun formatWithCap(raw: String): String {
        if (raw.length <= MAX_OUTPUT_CHARS) return raw
        val suffix = "\n…（已截断，可传更具体关键词或更小 limit 再查）"
        return raw.take((MAX_OUTPUT_CHARS - suffix.length).coerceAtLeast(0)).trimEnd() + suffix
    }

    companion object {
        private const val OTHER_PETS_CAP = 5
        private const val ECONOMY_QUERY_POOL_LIMIT = 50
        const val MAX_OUTPUT_CHARS = 3_500
        const val LIFE_CONTEXT_TIMEOUT_MS = 3_000L
        const val TIMEOUT_FALLBACK = "查阅生活近况超时，请先根据已有印象自然回应，不要编造细节。"
        const val UNAVAILABLE_FALLBACK = "生活近况暂时不可用，请先根据已有印象自然回应，不要编造细节。"
    }
}
