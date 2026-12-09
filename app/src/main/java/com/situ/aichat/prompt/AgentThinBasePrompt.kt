package com.situ.aichat.prompt

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.model.CharacterEconomicChatState
import com.situ.aichat.pet.PetNeglectPhase
import com.situ.aichat.pet.PetRecoveryThresholds
import com.situ.aichat.pet.growthStage
import com.situ.aichat.pet.metadata
import com.situ.aichat.pet.neglectPhase
import com.situ.aichat.pet.personalityType
import com.situ.aichat.pet.species

/**
 * 标准 Agent 轻底座纯函数格式化器（卷三 §2.1 / §3.3 / §4 #3-#4 / §9）：
 * - 零 IO、零裸 `System.currentTimeMillis()`、零新增需注册 `DirtyMessageDetector` 的 `【…】` 标题；
 * - 仅在 `thinBaseMode = toolCallingEnabled && agentHistoryRecallEnabled && !isVoiceCallScene` 时生效。
 */
internal object AgentThinBasePrompt {

    private val EARLY_MERGED_REGEX = Regex("""^【早期见面合并】共 (\d+) 次: (.*)$""")
    private val MEETING_HEADER_REGEX = Regex("""^【见面 · \d{4}-(\d{2})-(\d{2}) \d{2}:\d{2} · (.*)】$""")

    /** 宠物轻底座存在感路标（逐字锁定 · §4 #3）。 */
    fun buildPetSignpost(pet: CharacterPetEntity, userName: String, voiceCall: Boolean): String {
        if (pet.neglectPhase == PetNeglectPhase.RAN_AWAY) {
            return buildRunAwayContent(pet.name, pet.species.displayName, pet.metadata.searchAttempts, userName)
        }
        val lines = ArrayList<String>(5)
        lines.add("[宠物状态]")
        lines.add("你和${userName}一起养了一只${pet.species.displayName}「${pet.name}」（性格：${pet.personalityType.displayName}，${pet.growthStage.displayName}）。")
        when (pet.neglectPhase) {
            PetNeglectPhase.SICK -> {
                val count = pet.metadata.treatmentCount
                if (count > 0) {
                    lines.add("${pet.name} 生病了正在治疗中（已完成 $count/${PetRecoveryThresholds.TREATMENTS_TO_HEAL} 次治疗）。鼓励 $userName 坚持把治疗做完。")
                } else {
                    lines.add("${pet.name} 因为被忽视生病了。催 $userName 用治疗按钮给它治病。")
                }
            }
            PetNeglectPhase.UPSET -> {
                lines.add("${pet.name} 最近因疏于照顾有点闹脾气，聊到它时可自然表达担心。")
            }
            else -> {}
        }
        val trust = pet.metadata.trustRecovery
        if (trust > 0 && trust < 1.0) {
            lines.add("${pet.name} 刚找回来不久，信任度正在恢复（${(trust * 100).toInt()}%），请温柔耐心些。")
        }
        if (!voiceCall) {
            lines.add("偶尔可用 [PET:内容] 让 ${pet.name} 简短发声（15 字以内，最多每 4-5 次回复一次，符合物种特点）；如需查看饱食度/清洁度/装扮/近期纸条与散步明细，请调用 get_life_context(topic=\"pet\")。")
        }
        return lines.joinToString("\n")
    }

    /** 经济压力档位轻底座路标（去 7 天流水明细，逐字锁定 · §4 #4）。 */
    fun buildEconomySignpost(state: CharacterEconomicChatState): String = listOf(
        "<economic_state>",
        "压力档位:${state.level.promptLabel}",
        state.level.promptGuidance,
        "</economic_state>",
    ).joinToString("\n")

    /**
     * 见面日记轻底座纯函数折叠（§3.3 #3）：
     * - ≤ 1 篇 `【见面 · …】` 卡片原样返回；
     * - > 1 篇仅保留最新 1 篇完整卡片，更早卡片标题折叠合并进单行 `【早期见面合并】共 N 次: …`，保留 `legacy` 段。
     */
    fun slimMeetingMemoryText(raw: String): String {
        val normalized = if (raw.contains('\r')) raw.replace("\r\n", "\n").replace('\r', '\n') else raw
        val paragraphs = normalized.split("\n\n").filter { it.isNotBlank() }
        val meetingCards = ArrayList<String>()
        val existingMergedList = ArrayList<MatchResult>()
        val otherParas = ArrayList<String>()

        for (p in paragraphs) {
            val trimmed = p.trim()
            when {
                trimmed.startsWith("【见面 · ") -> meetingCards.add(p)
                else -> {
                    val mergedMatch = EARLY_MERGED_REGEX.matchEntire(trimmed)
                    if (mergedMatch != null) existingMergedList.add(mergedMatch)
                    else otherParas.add(p)
                }
            }
        }
        if (meetingCards.size <= 1 && existingMergedList.size <= 1) return raw

        val latestCard = meetingCards.lastOrNull()
        val demotedItems = if (meetingCards.size > 1) meetingCards.dropLast(1).map(::extractCompactMeetingItem) else emptyList()
        val oldCount = existingMergedList.sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
        val allItems = ArrayList<String>()
        for (m in existingMergedList) {
            val list = m.groupValues[2].trim()
            if (list.isNotEmpty()) allItems.add(list)
        }
        if (demotedItems.isNotEmpty()) allItems.add(demotedItems.joinToString("; "))
        val mergedLine = "【早期见面合并】共 ${oldCount + demotedItems.size} 次: ${allItems.joinToString("; ")}"

        val out = ArrayList<String>(otherParas.size + 2)
        out.addAll(otherParas)
        out.add(mergedLine)
        if (latestCard != null) out.add(latestCard)
        return out.joinToString("\n\n")
    }

    private fun extractCompactMeetingItem(card: String): String {
        val firstLine = card.lineSequence().firstOrNull()?.trim().orEmpty()
        val match = MEETING_HEADER_REGEX.matchEntire(firstLine)
        if (match != null) {
            val month = match.groupValues[1].toIntOrNull() ?: 0
            val day = match.groupValues[2].toIntOrNull() ?: 0
            val loc = match.groupValues[3].trim().ifEmpty { "某地" }
            return "$month/$day $loc"
        }
        return firstLine.removePrefix("【见面 · ").substringBefore("】").trim().ifEmpty { "某地" }
    }
}
