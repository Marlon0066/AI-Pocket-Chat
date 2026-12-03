package com.situ.aichat.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.repository.ApiFunctionRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 卷二 T1-6（E6）：验证 [ApiFunctionGroup] 3 大类分区覆盖全部 15 项 [ApiFunction]（无重无漏）、
 * [resolveGroupSelection] 四态（全默认 / 全同配置 / 混合 / 悬空已删配置归一）与 [ApiFunctionRouter.setAssignments] 原子批写。
 */
class ApiFunctionGroupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var router: ApiFunctionRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tmp.root, "api_group.preferences_pb") },
        )
        router = ApiFunctionRouter(store)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun groupsPartition_exactlyCoversAll14ApiFunctionsWithoutDuplicates() {
        val flattened = ApiFunctionGroup.entries.flatMap { it.functions }
        assertEquals(14, ApiFunction.entries.size)
        assertEquals(14, flattened.size)
        assertEquals(ApiFunction.entries.toSet(), flattened.toSet())
        assertEquals(4, ApiFunctionGroup.CONVERSATION_AND_STORY.functions.size)
        assertEquals(9, ApiFunctionGroup.BACKGROUND_AND_DAILY.functions.size)
        assertEquals(1, ApiFunctionGroup.VISION.functions.size)
        assertEquals(null, ApiFunction.fromRaw("storyStructuring"))
    }

    @Test
    fun resolveGroupSelection_handlesDefaultUniformMixedAndDanglingUuids() {
        val valid = setOf("cfg-a", "cfg-b")

        // 1. 全默认
        assertEquals(
            GroupAssignmentState.Uniform(null),
            resolveGroupSelection(ApiFunctionGroup.CONVERSATION_AND_STORY, emptyMap(), valid),
        )

        // 2. 全同配置
        val allA = ApiFunctionGroup.CONVERSATION_AND_STORY.functions.associateWith { "cfg-a" }
        assertEquals(
            GroupAssignmentState.Uniform("cfg-a"),
            resolveGroupSelection(ApiFunctionGroup.CONVERSATION_AND_STORY, allA, valid),
        )

        // 3. 混合态（同组内单项不同，或部分指定部分默认）
        val mixed = mapOf(
            ApiFunction.CHAT to "cfg-a",
            ApiFunction.VOICE_CALL to "cfg-b",
        )
        assertEquals(
            GroupAssignmentState.Mixed,
            resolveGroupSelection(ApiFunctionGroup.CONVERSATION_AND_STORY, mixed, valid),
        )

        // 4. 含已删配置：悬空 uuid 自动归一为 null（跟随主力）
        val allDeleted = ApiFunctionGroup.CONVERSATION_AND_STORY.functions.associateWith { "deleted-cfg" }
        assertEquals(
            GroupAssignmentState.Uniform(null),
            resolveGroupSelection(ApiFunctionGroup.CONVERSATION_AND_STORY, allDeleted, valid),
        )
        // 部分是 deleted（→ null），其余本身未分配（null）→ 仍为 Uniform(null)
        val partialDeleted = mapOf(ApiFunction.MEMORY_SUMMARY to "deleted-cfg")
        assertEquals(
            GroupAssignmentState.Uniform(null),
            resolveGroupSelection(ApiFunctionGroup.BACKGROUND_AND_DAILY, partialDeleted, valid),
        )
    }

    @Test
    fun routerSetAssignments_writesAndClearsGroupAtomically() = runBlocking {
        val group = ApiFunctionGroup.BACKGROUND_AND_DAILY
        router.setAssignments(group.functions, "cfg-light")
        val afterSet = router.assignments.first()
        assertEquals(9, afterSet.size)
        assertTrue(group.functions.all { afterSet[it] == "cfg-light" })

        // 清回跟随主力
        router.setAssignments(group.functions, null)
        val afterClear = router.assignments.first()
        assertTrue(afterClear.isEmpty())
    }
}
