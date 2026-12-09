package com.situ.aichat.data.local.entity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * T1-5（覆盖 E10）：验证 `StoryChapterEntity` 与 `WorldBookEntryEntity` 的全字段值语义
 * `equals` / `hashCode`（含 `embedding.contentEquals`）与反射字段数守卫（防止将来加列漏更新 equals）。
 */
class EntityStabilityEqualsTest {

    private fun instanceFieldCount(clazz: Class<*>): Int =
        clazz.declaredFields.count { !it.isSynthetic && !Modifier.isStatic(it.modifiers) }

    @Test
    fun storyChapterEntity_fieldCountGuard_andFullFieldEqualsHashCode() {
        assertEquals(
            "StoryChapterEntity 新增或删除列时，必须同步更新 equals/hashCode 与本守卫",
            21,
            instanceFieldCount(StoryChapterEntity::class.java),
        )

        val base = StoryChapterEntity(
            id = "ch-1",
            storyId = "st-1",
            chapterNumber = 1,
            title = "第一章",
            teaser = "引子",
            createdAt = 1_000L,
            content = "正文",
            mood = "warm",
            scenes = "海边",
            hasChoice = true,
            choicePrompt = "选一个",
            choiceOptions = """["A","B"]""",
            userChoice = "A",
            aiSuggestedEnding = false,
            choiceMadeAt = 2_000L,
            chapterSummary = "摘要",
            unlockAt = 3_000L,
            userRating = 3,
            previousDraftJson = "{}",
            sentUserPrompt = "继续",
            embedding = byteArrayOf(1, 2, 3, 4),
        )
        // 同内容但不同 ByteArray 实例 -> 必须相等且 hashCode 一致
        val sameContent = base.copy(embedding = byteArrayOf(1, 2, 3, 4))
        assertEquals(base, sameContent)
        assertEquals(base.hashCode(), sameContent.hashCode())

        // 覆盖全部 21 个字段逐一突变，均必须判定不等
        val mutations = listOf(
            base.copy(id = "ch-2"),
            base.copy(storyId = "st-2"),
            base.copy(chapterNumber = 2),
            base.copy(title = "第二章"),
            base.copy(teaser = "新引子"),
            base.copy(createdAt = 1_001L),
            base.copy(content = "改正文"),
            base.copy(mood = "sad"),
            base.copy(scenes = "山顶"),
            base.copy(hasChoice = false),
            base.copy(choicePrompt = "换问"),
            base.copy(choiceOptions = """["C"]"""),
            base.copy(userChoice = "B"),
            base.copy(aiSuggestedEnding = true),
            base.copy(choiceMadeAt = 2_001L),
            base.copy(chapterSummary = "新摘要"),
            base.copy(unlockAt = 3_001L),
            base.copy(userRating = 2),
            base.copy(previousDraftJson = """{"v":1}"""),
            base.copy(sentUserPrompt = "改尾针"),
            base.copy(embedding = byteArrayOf(1, 2, 3, 9)),
            base.copy(embedding = null),
        )
        mutations.forEachIndexed { idx, mutated ->
            assertNotEquals("StoryChapterEntity 突变 #$idx 必须判不等", base, mutated)
        }
    }

    @Test
    fun worldBookEntryEntity_fieldCountGuard_andFullFieldEqualsHashCode() {
        assertEquals(
            "WorldBookEntryEntity 新增或删除列时，必须同步更新 equals/hashCode 与本守卫",
            36,
            instanceFieldCount(WorldBookEntryEntity::class.java),
        )

        val base = WorldBookEntryEntity(
            uuid = "wb-e1",
            bookUuid = "wb-1",
            uid = 1,
            displayIndex = 2,
            keysJson = """["云野"]""",
            secondaryKeysJson = """["港口"]""",
            selective = true,
            selectiveLogic = 1,
            constant = false,
            vectorized = true,
            comment = "地点",
            content = "云野港在南岸",
            enabled = true,
            insertionOrder = 120,
            position = 2,
            depth = 3,
            role = 1,
            ignoreBudget = false,
            probability = 90,
            useProbability = true,
            scanDepth = 5,
            caseSensitive = false,
            matchWholeWords = true,
            excludeRecursion = false,
            preventRecursion = false,
            delayUntilRecursion = 1,
            groupName = "g1",
            groupOverride = false,
            groupWeight = 80,
            useGroupScoring = true,
            sticky = 2,
            cooldown = 3,
            delay = 1,
            extraJson = """{"k":1}""",
            embedding = byteArrayOf(9, 8, 7, 6),
            embeddingSignature = "bge-v1",
        )
        val sameContent = base.copy(embedding = byteArrayOf(9, 8, 7, 6))
        assertEquals(base, sameContent)
        assertEquals(base.hashCode(), sameContent.hashCode())

        val mutations = listOf(
            base.copy(uuid = "wb-e2"),
            base.copy(bookUuid = "wb-2"),
            base.copy(uid = 2),
            base.copy(displayIndex = 3),
            base.copy(keysJson = """["别处"]"""),
            base.copy(secondaryKeysJson = """[]"""),
            base.copy(selective = false),
            base.copy(selectiveLogic = 2),
            base.copy(constant = true),
            base.copy(vectorized = false),
            base.copy(comment = "改标题"),
            base.copy(content = "改设定"),
            base.copy(enabled = false),
            base.copy(insertionOrder = 200),
            base.copy(position = 4),
            base.copy(depth = 6),
            base.copy(role = 2),
            base.copy(ignoreBudget = true),
            base.copy(probability = 50),
            base.copy(useProbability = false),
            base.copy(scanDepth = 8),
            base.copy(caseSensitive = true),
            base.copy(matchWholeWords = false),
            base.copy(excludeRecursion = true),
            base.copy(preventRecursion = true),
            base.copy(delayUntilRecursion = 2),
            base.copy(groupName = "g2"),
            base.copy(groupOverride = true),
            base.copy(groupWeight = 50),
            base.copy(useGroupScoring = false),
            base.copy(sticky = 4),
            base.copy(cooldown = 5),
            base.copy(delay = 2),
            base.copy(extraJson = ""),
            base.copy(embedding = byteArrayOf(9, 8, 7, 0)),
            base.copy(embedding = null),
            base.copy(embeddingSignature = "bge-v2"),
        )
        mutations.forEachIndexed { idx, mutated ->
            assertNotEquals("WorldBookEntryEntity 突变 #$idx 必须判不等", base, mutated)
        }
    }
}
