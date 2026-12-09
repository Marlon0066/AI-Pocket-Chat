package com.situ.aichat.tooling.agent

import com.situ.aichat.chat.image.ImageShortId
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.dao.MomentDao
import com.situ.aichat.data.local.dao.OfflineMeetingMemoryDao
import com.situ.aichat.data.local.dao.OurDayDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.OurDayEntity
import com.situ.aichat.data.model.GiftCardData
import com.situ.aichat.data.model.GiftCardJson
import com.situ.aichat.data.model.GiftSender
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.data.model.RedPacketData
import com.situ.aichat.data.model.RedPacketJson
import com.situ.aichat.prompt.memory.VectorMemoryService
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * T1-3（图纸 §7 / E4）：脱敏与过滤铁律验证——
 * - 礼物卡 / 未拆红包卡强经 `messageLlmSafeText` 脱敏，绝不露金币数字 / 原始金额 / JSON；
 * - 用户名与角色名严格按命名参数位置映射，绝不反串；
 * - 脏消息、系统耳语、暂扣消息、`activeWindowUuids` 全部跳过；
 * - 图片行自动附带 `#img_<6位>` 永久短编号；
 * - `our_days` 的 `hiddenFromMemory` / `deleted` 行绝不返回。
 */
class AgentChatSearchSanitizationTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test fun sanitizes_gift_and_red_packet_filters_dirty_and_active_window_and_tags_images() = runTest {
        val messageDao = mockk<MessageDao>()
        val meetingDao = mockk<OfflineMeetingMemoryDao>()
        val momentDao = mockk<MomentDao>()
        val ourDayDao = mockk<OurDayDao>()
        val vectorService = mockk<VectorMemoryService>()

        val hitMsg = MessageEntity(
            messageUUID = "hit-uuid-001",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = "你还记得那条蓝色围巾和海边小店吗",
            timestamp = 1_765_000_050_000L,
        )
        val activeWindowMsg = MessageEntity(
            messageUUID = "active-win-002",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = "蓝色围巾当前窗口已有消息",
            timestamp = 1_765_000_060_000L,
        )
        val giftNeighbor = MessageEntity(
            messageUUID = "gift-uuid-003",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = GiftCardJson.encode(
                GiftCardData(
                    type = "gift_card",
                    giftItemId = "scarf_blue",
                    giftRecordId = "rec-1",
                    cost = 888,
                    giftName = "羊绒围巾",
                    isHandmade = true,
                    senderType = GiftSender.USER,
                ),
            ),
            timestamp = 1_765_000_040_000L,
            messageKindRaw = MessageKind.GIFT_CARD.raw,
        )
        val redPacketNeighbor = MessageEntity(
            messageUUID = "rp-uuid-004",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = RedPacketJson.encode(
                RedPacketData(
                    type = "red_packet",
                    recordUUID = "rp-rec-1",
                    amount = 1314,
                    blessingText = "冬天快乐",
                ),
            ),
            timestamp = 1_765_000_045_000L,
            messageKindRaw = MessageKind.RED_PACKET.raw,
        )
        val dirtyNeighbor = MessageEntity(
            messageUUID = "dirty-uuid-005",
            conversationUuid = "conv-1",
            roleRaw = "assistant",
            content = "【长期事实】泄露脏消息【近期经历】",
            timestamp = 1_765_000_055_000L,
        )
        val imageNeighbor = MessageEntity(
            messageUUID = "a1b2c3d4-9999-4000-8000-000000000001",
            conversationUuid = "conv-1",
            roleRaw = "user",
            content = "[图片]",
            timestamp = 1_765_000_058_000L,
            imageRelativePath = "images/scarf.jpg",
            mediaMemorySummary = "一只戴着蓝色围巾的橘猫坐在窗台",
        )
        val hiddenOurDay = OurDayEntity(
            uuid = "day-hidden",
            characterUuid = "char-1",
            dayKey = "2026-12-01",
            factLine = "蓝色围巾隐藏日记不应出现",
            hiddenFromMemory = true,
            createdAtMillis = 1L,
            updatedAtMillis = 1L,
        )
        val deletedOurDay = OurDayEntity(
            uuid = "day-deleted",
            characterUuid = "char-1",
            dayKey = "2026-12-02",
            factLine = "蓝色围巾已删日记不应出现",
            deleted = true,
            createdAtMillis = 1L,
            updatedAtMillis = 1L,
        )

        coEvery { vectorService.generateEmbedding(any()) } returns null
        coEvery { messageDao.recentForCharacterAnalysis("char-1", any()) } returns listOf(activeWindowMsg, hitMsg)
        coEvery { messageDao.contextBefore("conv-1", hitMsg.timestamp, 4) } returns listOf(redPacketNeighbor, giftNeighbor)
        coEvery { messageDao.contextAfter("conv-1", hitMsg.timestamp, 4) } returns listOf(dirtyNeighbor, imageNeighbor, activeWindowMsg)
        coEvery { meetingDao.byCharacter("char-1") } returns emptyList()
        coEvery { momentDao.searchablePostsForCharacter("char-1", any(), any(), any()) } returns emptyList()
        coEvery { ourDayDao.daysInRange("char-1", any(), any()) } returns listOf(hiddenOurDay, deletedOurDay)

        val service = AgentChatSearchService(messageDao, meetingDao, momentDao, ourDayDao, vectorService)
        val out = service.search(
            characterUuid = "char-1",
            userName = "小满",
            characterName = "阿川",
            args = SearchPastChatArgs("蓝色围巾", AgentSearchScope.ALL, null, null, 5),
            activeWindowUuids = setOf(activeWindowMsg.messageUUID),
            zone = zone,
        )

        // 礼物脱敏（无 888 金币、无原始 JSON，且 userName="小满" 没和 charName="阿川" 传反）
        assertTrue("应包含脱敏后礼物名与正确送礼人", out.contains("小满送出礼物") && out.contains("羊绒围巾"))
        assertFalse("绝不可暴露礼物金币数字", out.contains("888"))
        assertFalse("绝不可暴露原始 JSON", out.contains("gift_card"))

        // 红包脱敏（无 1314 金额、无原始 JSON）
        assertTrue("应包含脱敏后红包祝福", out.contains("冬天快乐"))
        assertFalse("绝不可暴露未拆红包金额", out.contains("1314"))
        assertFalse("绝不可暴露红包原始 JSON", out.contains("red_packet"))

        // 脏消息、当前窗口消息与隐藏/删除的 our_days 全部剔除
        assertFalse(out.contains("泄露脏消息"))
        assertFalse(out.contains("当前窗口已有消息"))
        assertFalse(out.contains("隐藏日记不应出现"))
        assertFalse(out.contains("已删日记不应出现"))

        // 图片行带 #img_<6位> 永久短编号
        val expectedShortId = ImageShortId.of(imageNeighbor.messageUUID)
        assertTrue("图片行必须附带短编号 $expectedShortId，实际输出：\n$out", out.contains(expectedShortId))
        assertTrue(out.contains("橘猫"))
    }

    @Test fun strips_offline_theater_tags_merges_transitively_overlapping_windows_and_rejects_empty_invalid_date() = runTest {
        // 1) 空 query + 非法日期参数绝不放行成全表盲返
        assertTrue(
            "空 query + 非法日期应被 parseSearchPastChatArgs 拦截",
            AgentRecallTools.parseSearchPastChatArgs("""{"query":" ","date_from":"last week"}""") == null,
        )

        val messageDao = mockk<MessageDao>()
        val meetingDao = mockk<OfflineMeetingMemoryDao>()
        val momentDao = mockk<MomentDao>()
        val ourDayDao = mockk<OurDayDao>()
        val vectorService = mockk<VectorMemoryService>()
        coEvery { vectorService.generateEmbedding(any()) } returns null
        coEvery { meetingDao.byCharacter(any()) } returns emptyList()
        coEvery { momentDao.searchablePostsForCharacter(any(), any(), any(), any()) } returns emptyList()
        coEvery { ourDayDao.daysInRange(any(), any(), any()) } returns emptyList()

        val service = AgentChatSearchService(messageDao, meetingDao, momentDao, ourDayDao, vectorService)
        val badDateOut = service.search(
            characterUuid = "char-1", userName = "小满", characterName = "阿川",
            args = SearchPastChatArgs("", AgentSearchScope.ALL, "last week", null, 3),
            zone = zone,
        )
        assertTrue(badDateOut == AgentChatSearchService.NO_MATCH_GUIDANCE)

        // 2) 线下历史消息剥离 9 类标签 + 打「· 线下见面」标 + 三窗口传递闭包去重合并
        val m1 = MessageEntity("m-1", "conv-1", "assistant", "[环境]晚风吹过[/环境][动作]她笑了[/动作][对话]一起戴蓝色围巾去海边吧[/对话]", 1_765_000_010_000L, isOfflineMode = true)
        val m2 = MessageEntity("m-2", "conv-1", "user", "桥接中间消息", 1_765_000_020_000L, isOfflineMode = true)
        val m3 = MessageEntity("m-3", "conv-1", "assistant", "[对话]海边蓝色围巾真的很好看[/对话]", 1_765_000_030_000L, isOfflineMode = true)
        val m4 = MessageEntity("m-4", "conv-1", "user", "最末一条蓝色围巾", 1_765_000_040_000L, isOfflineMode = true)

        coEvery { messageDao.recentForCharacterAnalysis("char-1", any()) } returns listOf(m1, m4, m3)
        // 故意先处理 m1([m1])、再处理 m4([m4])、最后处理 m3([m1,m2,m3,m4]) 触发三片段传递合并
        coEvery { messageDao.contextBefore("conv-1", m1.timestamp, 4) } returns emptyList()
        coEvery { messageDao.contextAfter("conv-1", m1.timestamp, 4) } returns emptyList()
        coEvery { messageDao.contextBefore("conv-1", m4.timestamp, 4) } returns emptyList()
        coEvery { messageDao.contextAfter("conv-1", m4.timestamp, 4) } returns emptyList()
        coEvery { messageDao.contextBefore("conv-1", m3.timestamp, 4) } returns listOf(m2, m1)
        coEvery { messageDao.contextAfter("conv-1", m3.timestamp, 4) } returns listOf(m4)

        val out = service.search(
            characterUuid = "char-1", userName = "小满", characterName = "阿川",
            args = SearchPastChatArgs("蓝色围巾", AgentSearchScope.CHAT, null, null, 3),
            zone = zone,
        )
        assertFalse("不得泄露线下标签 [环境]", out.contains("[环境]"))
        assertFalse("不得泄露线下标签 [动作]", out.contains("[动作]"))
        assertFalse("不得泄露线下标签 [对话]", out.contains("[对话]"))
        assertTrue("线下历史消息须保留内容并标明来源", out.contains("· 线下见面") && out.contains("一起戴蓝色围巾去海边吧"))
        assertTrue("传递合并后只应输出 1 个 [聊天片段]，避免重复消息：\n$out", out.split("[聊天片段]").size - 1 == 1)
    }
}
