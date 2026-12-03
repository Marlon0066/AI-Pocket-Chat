package com.situ.aichat.story

/**
 * 老故事旧叙事记录无损合并为初始《故事总档》（故事重构卷一 §3.1 / E2 / E3）。
 *
 * `MIGRATION_52_53` 与 `BackupImportMappers` 共用此单源纯函数，保证本地升级与老备份导入产出完全一致：
 * 仅收录非空段，按总档四段口径排列；四项全空时返回 `null`。
 */
internal object StoryLegacyArchiveMerger {

    fun merge(
        storySummary: String?,
        storyBible: String?,
        intimacyLedger: String?,
        sceneLedger: String?,
    ): String? {
        val sections = mutableListOf<String>()

        storySummary?.trim()?.takeIf { it.isNotEmpty() }?.let { summary ->
            sections += "【剧情脉络】\n$summary"
        }

        storyBible?.trim()?.takeIf { it.isNotEmpty() }?.let { bible ->
            sections += "【人物状态档案】\n$bible"
        }

        val ledgers = listOfNotNull(
            intimacyLedger?.trim()?.takeIf { it.isNotEmpty() },
            sceneLedger?.trim()?.takeIf { it.isNotEmpty() },
        )
        if (ledgers.isNotEmpty()) {
            sections += "【关系与场景台账】\n${ledgers.joinToString("\n\n")}"
        }

        return sections.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }
}
