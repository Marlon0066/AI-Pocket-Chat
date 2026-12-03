package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.CustomStoryPrompts

/**
 * 场景 1–6 共享的 `messages[0]` 绝对静止底座构建器（故事重构卷一 §4.1 · 零依赖纯函数）。
 *
 * 严禁包含任何章号、进度、上一章内容、动态世界书或易变状态；确保第 1 章与第 N 章的 `messages[0]`
 * 逐字节 100% 一致，全量命中 Prompt Cache。
 */
internal object StoryStaticBaseBuilder {

    const val VOICE_PROFILES_HEADER = "## 角色声音档案（角色说话与行为必须贴合以下声音特征）"
    const val STATIC_WORLD_INFO_HEADER = "## 世界观常驻设定（背景底色，仅在剧情自然涉及时融入，不要生硬科普）"

    /** 极简 3 句纯正文输出约定（§4.1 / §9① 逐字锁定，与 [StoryStreamTitleParser] 同包单源互指）。 */
    const val PURE_PROSE_OUTPUT_FORMAT: String =
        "## 输出格式（极简纯正文）\n" +
            "1. 第一行输出本章标题，格式：# 章节标题（不超过 20 字，不带「第X章」前缀）\n" +
            "2. 空一行后直接输出纯小说正文，专注文学质感，不要输出任何 JSON、元数据或解释\n" +
            "3. 禁止输出任何 [tag:value] 方括号标签，不要在结尾强行升华或向读者提问给选项"

    fun build(
        story: StoryEntity,
        sortedRoles: List<StoryCharacterRoleEntity>,
        characterData: Map<String, StoryCharacterSectionData>,
        voiceProfiles: String? = null,
        staticWorldInfo: String? = null,
        globalBannedExpressions: String? = null,
        globalSceneBeats: String? = null,
        globalTasteProfile: String? = null,
    ): String {
        val lines = mutableListOf<String>()

        // 1. 写作身份
        lines.add(StoryPromptSections.resolvedWriterIdentity(story))

        // 2. 故事设定（自定义身份时自动隐藏文风标签行 + 节奏偏好行）
        appendStorySetup(lines, story)

        // 3. 角色与多角色区分度
        StoryPromptSections.appendCharacterSection(lines, sortedRoles, story.narrativePerson, characterData)
        StoryCraftSections.appendCastDistinction(lines, sortedRoles)

        // 4. 角色声音档案（非空才注入）
        voiceProfiles?.trim()?.takeIf { it.isNotEmpty() }?.let { profiles ->
            lines.add("")
            lines.add(VOICE_PROFILES_HEADER)
            lines.add(profiles)
        }

        // 5. 世界观常驻设定（仅蓝灯常驻层，独立 1,200 字预算，永不随剧情抖动）
        staticWorldInfo?.trim()?.takeIf { it.isNotEmpty() }?.let { constantInfo ->
            lines.add("")
            lines.add(STATIC_WORLD_INFO_HEADER)
            lines.add(constantInfo)
        }

        // 6. 写作技法与规则（全部走三态单源，保底座静止）
        val genreTech = StoryPromptSections.resolvedGenreTechniques(story)
        if (genreTech.isNotBlank()) {
            lines.add("")
            lines.add(genreTech)
        }

        val personRule = StoryWritingTechniques.narrativePersonRules(
            person = story.narrativePerson,
            hasUserRole = sortedRoles.any { it.isUserRole },
        )
        if (personRule.isNotBlank()) {
            lines.add("")
            lines.add(personRule)
        }

        val writingRules = StoryPromptSections.resolvedWritingRules(story)
        if (writingRules.isNotBlank()) {
            lines.add("")
            lines.add(writingRules)
        }

        StoryPromptSections.resolvedBannedExpressions(story, globalBannedExpressions)
            ?.takeIf { it.isNotBlank() }
            ?.let { banned ->
                lines.add("")
                lines.add(banned)
            }

        lines.add("")
        StoryCraftSections.appendTasteProfile(lines, story, globalTasteProfile)
        StoryCraftSections.appendSceneBeats(lines, story, globalSceneBeats)

        if (StoryWritingTechniques.continuationRules.isNotBlank()) {
            lines.add(StoryWritingTechniques.continuationRules)
            lines.add("")
        }

        // 7. 极简 3 句纯正文输出约定
        lines.add(PURE_PROSE_OUTPUT_FORMAT)

        return lines.joinToString("\n").trim()
    }

    /** 注入故事基本设定（自已退役 StoryGenerationPromptBuilder 内收·行为逐字节不变）。 */
    internal fun appendStorySetup(lines: MutableList<String>, story: StoryEntity) {
        lines.add("## 故事设定")
        lines.add("类型：${story.genre}")
        val customPrompts = CustomStoryPrompts.decode(story.customPromptsJson)
        if (customPrompts?.effectiveWriterIdentity == null) {
            lines.add("文风：${story.writingStyle}")
        }
        lines.add("世界观：${story.worldSetting ?: "自由发挥"}")
        lines.add("剧情方向：${story.plotDirection ?: "自由发挥"}")
        StoryPromptSections.pacingPreferenceLine(customPrompts)?.let { lines.add(it) }
    }
}
