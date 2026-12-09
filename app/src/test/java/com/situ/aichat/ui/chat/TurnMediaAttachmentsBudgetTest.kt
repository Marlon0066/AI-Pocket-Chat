package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.entity.MessageEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-3：`TurnMediaAttachments` 当轮 ≤9 图 + 历史 ≤2 图分池、以及 10MB 整包阶梯安全阀单测（E6）。
 */
class TurnMediaAttachmentsBudgetTest {

    private fun imgMsg(uuid: String, ts: Long) = MessageEntity(
        messageUUID = uuid,
        conversationUuid = "c1",
        roleRaw = "user",
        content = "[图片]",
        timestamp = ts,
        imageRelativePath = "/img/$uuid.jpg",
    )

    @Test
    fun `锁定常量符合图纸规格`() {
        assertEquals(9, TurnMediaAttachments.MAX_CURRENT_TURN_IMAGES)
        assertEquals(2, TurnMediaAttachments.MAX_HISTORY_IMAGES)
        assertEquals(10 * 1024 * 1024, TurnMediaAttachments.MAX_TOTAL_MEDIA_BASE64_BYTES)
        assertEquals(1024, TurnMediaAttachments.FALLBACK_MEDIA_EDGE)
    }

    @Test
    fun `当轮9张全进当轮池且历史池退为0_总计不超9张`() {
        val history = (1..3).map { imgMsg("h$it", it.toLong()) } +
            (1..9).map { imgMsg("c$it", 10L + it) }
        val turnUuids = (1..9).map { "c$it" }.toSet()

        val (current, old) = TurnMediaAttachments.selectPooledImageCandidates(
            history = history,
            turnUserMessageUuids = turnUuids,
            inOfflineMode = false,
            currentOfflineSessionId = null,
        )
        assertEquals(9, current.size)
        assertEquals(0, old.size)
    }

    @Test
    fun `当轮2张加历史5张_当轮全留且历史最多保留最近2张`() {
        val history = (1..5).map { imgMsg("h$it", it.toLong()) } +
            (1..2).map { imgMsg("c$it", 10L + it) }
        val turnUuids = setOf("c1", "c2")

        val (current, old) = TurnMediaAttachments.selectPooledImageCandidates(
            history = history,
            turnUserMessageUuids = turnUuids,
            inOfflineMode = false,
            currentOfflineSessionId = null,
        )
        assertEquals(listOf("c2", "c1"), current.map { it.messageUUID })
        assertEquals(listOf("h5", "h4"), old.map { it.messageUUID })
    }

    @Test
    fun `超10MB安全阀严格按阶梯降载_先退历史语音再退历史图再复压当轮图最后裁旧当轮图`() = runTest {
        val recompressedUuids = mutableListOf<String>()
        // 使用较小预算 100 字节精确验证 4 级顺序
        val bundle1 = TurnMediaAttachments.applyMediaBudget(
            audioOldToNew = listOf("a_old" to "A".repeat(40)),
            historyImagesOldToNew = listOf("h_old" to "H".repeat(40)),
            currentImagesOldToNew = listOf(Triple("c1", "/c1.jpg", "C".repeat(50))),
            turnUserMessageUuids = setOf("c1"),
            maxTotalBytes = 90,
            recompressCurrentImage = { uuid, _ ->
                recompressedUuids += uuid
                "C".repeat(20)
            },
        )
        // 总计 130 > 90 -> 退 a_old(40) 后剩 90 <= 90 -> 历史图与当轮图均保留且未触发复压
        assertTrue(bundle1.audioAttachments.isEmpty())
        assertTrue(bundle1.imageAttachments.containsKey("h_old"))
        assertTrue(bundle1.imageAttachments.containsKey("c1"))
        assertTrue(recompressedUuids.isEmpty())

        // 预算缩至 60：退历史语音 + 退历史图后剩余 50 <= 60 -> 仍不触发复压
        val bundle2 = TurnMediaAttachments.applyMediaBudget(
            audioOldToNew = listOf("a_old" to "A".repeat(40)),
            historyImagesOldToNew = listOf("h_old" to "H".repeat(40)),
            currentImagesOldToNew = listOf(Triple("c1", "/c1.jpg", "C".repeat(50))),
            turnUserMessageUuids = setOf("c1"),
            maxTotalBytes = 60,
            recompressCurrentImage = { uuid, _ ->
                recompressedUuids += uuid
                "C".repeat(20)
            },
        )
        assertFalse(bundle2.imageAttachments.containsKey("h_old"))
        assertEquals("C".repeat(50), bundle2.imageAttachments["c1"])
        assertTrue(recompressedUuids.isEmpty())

        // 预算缩至 45：当轮 2 张各 30（合计 60）> 45 -> 触发临时 1024px 复压各至 20（合计 40 <= 45）全保
        val bundle3 = TurnMediaAttachments.applyMediaBudget(
            audioOldToNew = emptyList(),
            historyImagesOldToNew = emptyList(),
            currentImagesOldToNew = listOf(
                Triple("c1", "/c1.jpg", "C".repeat(30)),
                Triple("c2", "/c2.jpg", "C".repeat(30)),
            ),
            turnUserMessageUuids = setOf("c1", "c2"),
            maxTotalBytes = 45,
            recompressCurrentImage = { uuid, _ ->
                recompressedUuids += uuid
                "S".repeat(20)
            },
        )
        assertEquals(listOf("c1", "c2"), recompressedUuids)
        assertEquals(2, bundle3.imageAttachments.size)
        assertEquals("S".repeat(20), bundle3.imageAttachments["c1"])

        // 预算缩至 25：复压后 20+20=40 仍超 25 -> 丢最旧 c1，保留最新 c2
        val bundle4 = TurnMediaAttachments.applyMediaBudget(
            audioOldToNew = emptyList(),
            historyImagesOldToNew = emptyList(),
            currentImagesOldToNew = listOf(
                Triple("c1", "/c1.jpg", "C".repeat(30)),
                Triple("c2", "/c2.jpg", "C".repeat(30)),
            ),
            turnUserMessageUuids = setOf("c1", "c2"),
            maxTotalBytes = 25,
            recompressCurrentImage = { _, _ -> "S".repeat(20) },
        )
        assertEquals(setOf("c2"), bundle4.imageAttachments.keys)
    }
}
