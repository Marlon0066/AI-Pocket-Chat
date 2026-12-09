package com.situ.aichat.offline

import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.ScheduleEventEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.world.link.WorldChatContextProvider
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * 余温消息的**间隔行措辞**（相识天数 R1 §7.7·对抗轮 🟡-2）：余温是 TA **主动**发起的消息
 * （见 [OfflineAfterglowService] KDoc「见面结束几小时后，TA 主动发一条回味见面的短消息」），
 * 用户并没有「才回」——所以这条路必须走**中性**间隔行「距离你上条回复：约 X」，
 * 绝不能出现方向化的「…隔了约 X 才回你」（T5 复核🟡④ 立的规矩：系统欠的延迟不许甩锅给用户）。
 *
 * 该缺陷此前无门禁：`OfflineAfterglowServiceTest` / `AfterglowDeferTest` 都把组装器整个 mock 掉，
 * 从没有人验过它真拼出来的提示词。断言从规格独立反推（措辞取自 [com.situ.aichat.prompt.TimeAnchorFormatter]），
 * 而非照抄实现。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class OfflineAfterglowGapLineTest {

    private val now: Instant = Instant.ofEpochMilli(1_750_000_000_000)
    private val threeHoursAgo = now.toEpochMilli() - 3 * 3_600_000L

    private fun assembler(
        nickname: String,
        scheduleDao: ScheduleDao = mockk(relaxed = true),
        worldChatContextProvider: WorldChatContextProvider = mockk(relaxed = true),
        messageRepo: com.situ.aichat.data.repository.MessageRepository? = null,
    ): OfflineAfterglowPromptAssembler {
        val userProfileDao = mockk<com.situ.aichat.data.local.dao.UserProfileDao>()
        coEvery { userProfileDao.get() } returns UserProfileEntity(nickname = nickname)
        val resolvedMsgRepo = messageRepo ?: mockk<com.situ.aichat.data.repository.MessageRepository>().also { repo ->
            coEvery { repo.recentChronological(any(), any()) } returns listOf(
                MessageEntity(
                    messageUUID = "u1", conversationUuid = "conv1", roleRaw = "user",
                    content = "今天见面很开心", timestamp = threeHoursAgo - 60_000,
                ),
                MessageEntity(
                    messageUUID = "a1", conversationUuid = "conv1", roleRaw = "assistant",
                    content = "我也是～", timestamp = threeHoursAgo,
                ),
            )
        }
        return OfflineAfterglowPromptAssembler(
            context = RuntimeEnvironment.getApplication(),
            characterRepo = mockk(relaxed = true),
            offlineMeetingMemoryRepository = mockk(relaxed = true),
            userProfileDao = userProfileDao,
            messageRepo = resolvedMsgRepo,
            vectorMemory = mockk(relaxed = true),
            memoryService = mockk(relaxed = true),
            scheduleDao = scheduleDao,
            calendarReader = mockk(relaxed = true),
            momentChatContextService = mockk(relaxed = true),
            stickerRepo = mockk(relaxed = true),
            economicStateService = mockk(relaxed = true),
            giftDao = mockk(relaxed = true),
            worldBookPromptService = mockk(relaxed = true),
            worldChatContextProvider = worldChatContextProvider,
        )
    }

    private fun assemble(nickname: String): String = runBlocking {
        assembler(nickname).assemble(
            convo = ConversationEntity(uuid = "conv1", title = "会话", characterUuid = "c1", creationDate = 0L),
            character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L),
            settings = AppSettings(vectorSearchThreshold = 0, calendarIntegrationEnabled = false),
            nowInstant = now,
        ).joinToString("\n\n") { it.content.orEmpty() }
    }

    @Test
    fun 余温消息_有昵称_不得出现方向化间隔行() {
        val prompt = assemble("小明")
        assertTrue("时间锚在", prompt.contains("<time_context>"))
        assertFalse("TA 是主动发起方，不能说用户『才回你』", prompt.contains("才回你"))
        assertFalse("更不能指名道姓地说", prompt.contains("小明隔了"))
        assertTrue("须是中性措辞", prompt.contains("距离你上条回复：约 3 小时"))
    }

    @Test
    fun 余温消息_无昵称_同样是中性措辞() {
        val prompt = assemble("")
        assertFalse(prompt.contains("才回你"))
        assertFalse(prompt.contains("对方隔了"))
        assertTrue(prompt.contains("距离你上条回复：约 3 小时"))
    }

    @Test
    fun `T2_5_余温透传worldContext与recentDaysScheduleEvents_小窗超预算回退基准窗`() = runBlocking {
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val worldProvider = mockk<WorldChatContextProvider>()
        val msgRepo = mockk<com.situ.aichat.data.repository.MessageRepository>(relaxed = true)
        val yesterdayTs = now.minusSeconds(24 * 3600).toEpochMilli()
        coEvery { scheduleDao.eventsForCharacterSince("c1", any()) } returns listOf(
            ScheduleEventEntity("ev1", "sch-y", yesterdayTs, yesterdayTs + 3600_000L, "下午", "河畔公园", "去喂了白鸽"),
        )
        coEvery { worldProvider.forTurn(any(), any(), any()) } returns "【世界近况】林雾送了一盆迷迭香。"
        val bigHistory = (1..5).flatMap { i ->
            listOf(
                MessageEntity(messageUUID = "au$i", conversationUuid = "conv1", roleRaw = "user", content = "余温旧轮U$i-" + "汉".repeat(2_000), timestamp = threeHoursAgo - (6 - i) * 60_000L),
                MessageEntity(messageUUID = "aa$i", conversationUuid = "conv1", roleRaw = "assistant", content = "答$i", timestamp = threeHoursAgo - (6 - i) * 60_000L + 10_000L),
            )
        }
        coEvery { msgRepo.recentSinceChronological("conv1", 100L, any()) } returns bigHistory

        val msgs = assembler("小明", scheduleDao, worldProvider, msgRepo).assemble(
            convo = ConversationEntity(uuid = "conv1", title = "会话", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 100L),
            character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L),
            settings = AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 1, vectorSearchThreshold = 0, calendarIntegrationEnabled = false),
            nowInstant = now,
            config = ApiConfigValues(ApiProviderType.OPENAI_COMPATIBLE, "https://api.example.com/v1", "k", "custom-16k"),
        )
        val allText = msgs.joinToString("\n") { it.content.orEmpty() }
        assertTrue("余温须注入 worldContext", allText.contains("林雾送了一盆迷迭香"))
        assertTrue("余温须注入 recentDaysScheduleEvents", allText.contains("去喂了白鸽"))
        val userText = msgs.filter { it.role == "user" }.joinToString("\n") { it.content.orEmpty() }
        assertFalse("16K 小窗超预算应回退基准窗裁掉旧轮 U1", userText.contains("余温旧轮U1-"))
        assertTrue("最新轮 U5 必须保留", userText.contains("余温旧轮U5-"))
    }
}
