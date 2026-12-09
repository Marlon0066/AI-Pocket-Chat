package com.situ.aichat.tooling.agent

import com.situ.aichat.tooling.ChatToolContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * T1-1（图纸 §7 / E1 / E2）：全矩阵验证轻量 Agent 工具门控、schema 精确匹配、守卫提示词逐字锁定与参数解析。
 */
class AgentRecallToolsAndGateTest {

    @Test fun gate_matrix_matches_spec_e1_and_e2() {
        // 在线 + 有视觉 + FULL + 开关开 → 两工具全开
        val onlineVision = AgentRecallGate.resolve(
            agentHistoryRecallEnabled = true,
            effectiveToolCallingEnabled = true,
            isVoiceCall = false,
            isOfflineMode = false,
            hasVisionModel = true,
        )
        assertTrue(onlineVision.canUseSearchPastChat)
        assertTrue(onlineVision.canUseViewImage)
        assertTrue(onlineVision.canUseLifeContext)

        // 在线 + 无视觉 → search_past_chat + get_life_context
        val onlineNoVision = AgentRecallGate.resolve(
            agentHistoryRecallEnabled = true,
            effectiveToolCallingEnabled = true,
            isVoiceCall = false,
            isOfflineMode = false,
            hasVisionModel = false,
        )
        assertTrue(onlineNoVision.canUseSearchPastChat)
        assertFalse(onlineNoVision.canUseViewImage)
        assertTrue(onlineNoVision.canUseLifeContext)

        // 线下见面（即使有视觉模型）→ search_past_chat + get_life_context，绝不下发 view_image
        val offlineWithVision = AgentRecallGate.resolve(
            agentHistoryRecallEnabled = true,
            effectiveToolCallingEnabled = true,
            isVoiceCall = false,
            isOfflineMode = true,
            hasVisionModel = true,
        )
        assertTrue(offlineWithVision.canUseSearchPastChat)
        assertFalse(offlineWithVision.canUseViewImage)
        assertTrue(offlineWithVision.canUseLifeContext)

        // 语音通话 → 全关
        val voiceCall = AgentRecallGate.resolve(
            agentHistoryRecallEnabled = true,
            effectiveToolCallingEnabled = true,
            isVoiceCall = true,
            isOfflineMode = false,
            hasVisionModel = true,
        )
        assertFalse(voiceCall.canUseSearchPastChat)
        assertFalse(voiceCall.canUseViewImage)
        assertFalse(voiceCall.canUseLifeContext)

        // 开关关 → 全关
        val toggleOff = AgentRecallGate.resolve(
            agentHistoryRecallEnabled = false,
            effectiveToolCallingEnabled = true,
            isVoiceCall = false,
            isOfflineMode = false,
            hasVisionModel = true,
        )
        assertFalse(toggleOff.canUseSearchPastChat)
        assertFalse(toggleOff.canUseViewImage)
        assertFalse(toggleOff.canUseLifeContext)

        // 非 FULL 模型 → 全关
        val nonFullModel = AgentRecallGate.resolve(
            agentHistoryRecallEnabled = true,
            effectiveToolCallingEnabled = false,
            isVoiceCall = false,
            isOfflineMode = false,
            hasVisionModel = true,
        )
        assertFalse(nonFullModel.canUseSearchPastChat)
        assertFalse(nonFullModel.canUseViewImage)
        assertFalse(nonFullModel.canUseLifeContext)
    }

    @Test fun chatTool_definitions_and_guard_prompt_enforce_scene_matrix() {
        // 在线有视觉
        val onlineVisionCtx = ChatToolContext(
            toolCallingEnabled = true,
            includeCalendarTool = false,
            canInitiateOffline = false,
            offlineMeeting = false,
            voiceCall = false,
            agentHistoryRecallEnabled = true,
            agentCanViewImage = true,
        )
        assertEquals(
            listOf("search_past_chat", "view_image", "get_life_context"),
            AgentRecallChatTool.toolDefinitions(onlineVisionCtx).map { it.function.name },
        )
        assertEquals(
            AgentRecallPrompt.ONLINE_WITH_VISION_GUARD,
            AgentRecallChatTool.stepFiveGuardPrompt(onlineVisionCtx),
        )

        // 在线无视觉
        val onlineNoVisionCtx = onlineVisionCtx.copy(agentCanViewImage = false)
        assertEquals(
            listOf("search_past_chat", "get_life_context"),
            AgentRecallChatTool.toolDefinitions(onlineNoVisionCtx).map { it.function.name },
        )
        assertEquals(
            AgentRecallPrompt.TEXT_ONLY_GUARD,
            AgentRecallChatTool.stepFiveGuardPrompt(onlineNoVisionCtx),
        )

        // 线下见面（即使误传 agentCanViewImage = true，仍强拦截 view_image）
        val offlineCtx = onlineVisionCtx.copy(offlineMeeting = true, agentCanViewImage = true)
        assertEquals(
            listOf("search_past_chat", "get_life_context"),
            AgentRecallChatTool.toolDefinitions(offlineCtx).map { it.function.name },
        )
        assertEquals(
            AgentRecallPrompt.TEXT_ONLY_GUARD,
            AgentRecallChatTool.stepFiveGuardPrompt(offlineCtx),
        )

        // 语音通话
        val voiceCtx = onlineVisionCtx.copy(voiceCall = true)
        assertTrue(AgentRecallChatTool.toolDefinitions(voiceCtx).isEmpty())
        assertNull(AgentRecallChatTool.stepFiveGuardPrompt(voiceCtx))

        // 开关关 / 非 FULL
        assertTrue(AgentRecallChatTool.toolDefinitions(onlineVisionCtx.copy(agentHistoryRecallEnabled = false)).isEmpty())
        assertNull(AgentRecallChatTool.stepFiveGuardPrompt(onlineVisionCtx.copy(agentHistoryRecallEnabled = false)))
        assertTrue(AgentRecallChatTool.toolDefinitions(onlineVisionCtx.copy(toolCallingEnabled = false)).isEmpty())
        assertNull(AgentRecallChatTool.stepFiveGuardPrompt(onlineVisionCtx.copy(toolCallingEnabled = false)))
    }

    @Test fun tool_schemas_match_locked_spec_verbatim() {
        val searchFn = AgentRecallTools.searchPastChatDefinition.function
        assertEquals("search_past_chat", searchFn.name)
        assertEquals(
            "Search this character's past chat history, offline meeting memories, moments, and 'our days' notes by keyword, topic, or date range. Use when the user mentions past conversations, dates, promises, or details not visible in recent messages.",
            searchFn.description,
        )
        assertEquals(listOf("query", "scope", "date_from", "date_to", "limit"), searchFn.parameters.properties.keys.toList())
        assertEquals(listOf("query"), searchFn.parameters.required)
        assertEquals(
            listOf("all", "chat", "meeting", "moments", "our_days"),
            searchFn.parameters.properties["scope"]?.enumValues,
        )

        val viewFn = AgentRecallTools.viewImageDefinition.function
        assertEquals("view_image", viewFn.name)
        assertEquals(
            "Inspect an earlier shared photo in high detail to answer a specific visual question (such as reading text, checking colors, objects, or facial details). Provide image_id (like #img_a1b2c3) if visible in context, or a keyword query to locate the photo.",
            viewFn.description,
        )
        assertEquals(listOf("image_id", "query", "question"), viewFn.parameters.properties.keys.toList())
        assertEquals(listOf("question"), viewFn.parameters.required)

        val lifeFn = AgentRecallTools.getLifeContextDefinition.function
        assertEquals("get_life_context", lifeFn.name)
        assertEquals(
            "Read this character's live personal life details on demand: today's & recent 3-day schedule ('schedule'), recent 7-day Moments posts & interactions ('moments'), full co-raised pet status/gear/habits/other pets ('pet'), full gift history ('gifts'), recent 7-day spending notes without raw balances ('economy'), or full past offline meeting diary entries ('meeting_diary'). Call only when the conversation naturally touches that topic.",
            lifeFn.description,
        )
        assertEquals(listOf("topic", "query", "limit"), lifeFn.parameters.properties.keys.toList())
        assertEquals(listOf("topic"), lifeFn.parameters.required)
        assertEquals(
            listOf("schedule", "moments", "pet", "gifts", "economy", "meeting_diary"),
            lifeFn.parameters.properties["topic"]?.enumValues,
        )
        assertEquals("Which life context domain to inspect", lifeFn.parameters.properties["topic"]?.description)
        assertEquals(
            "Optional keyword to filter or narrow results (useful for meeting_diary, moments, or gifts)",
            lifeFn.parameters.properties["query"]?.description,
        )
        assertEquals(
            "Optional max items to return for list domains (1 to 10, default 5)",
            lifeFn.parameters.properties["limit"]?.description,
        )

        assertTrue(AgentRecallTools.isReadOnlyAgentTool("search_past_chat"))
        assertTrue(AgentRecallTools.isReadOnlyAgentTool("view_image"))
        assertTrue(AgentRecallTools.isReadOnlyAgentTool("get_life_context"))
        assertFalse(AgentRecallTools.isReadOnlyAgentTool("record_promise"))
        assertFalse(AgentRecallTools.isReadOnlyAgentTool("calendar_action"))
    }

    @Test fun locked_guard_prompts_verbatim_pin() {
        val expectedOnline =
            "【自主翻查记忆、旧照与生活近况】\n" +
                "你有三个只读工具：`search_past_chat`（翻看历史聊天、见面回忆、朋友圈和「我们的日子」）、`view_image`（重新细看历史发过的原图）与 `get_life_context`（按需查阅今日与近几天完整日程 `schedule`、近 7 天朋友圈 `moments`、宠物详细状态与装扮 `pet`、完整礼物记录 `gifts`、近期花销记录 `economy`、过往完整见面日记 `meeting_diary`）。\n" +
                "- 日常闲聊、靠眼前上下文就能自然接住的话，不要多此一举调用工具。\n" +
                "- 当对方问起或聊到你的日程全貌、朋友圈动态、宠物明细、互送过的礼物、近期花销、更早的见面细节，或提到以前聊过的事与旧照细节而当前上下文里看不全时，主动先调用对应工具查证再回答。\n" +
                "- 查历史原图时，优先把上下文或检索结果里的图片编号（如 #img_a1b2c3）传给 `view_image` 并写清想看什么细节。\n" +
                "- 查不到时自然地说记不太清或没有新记录，绝不要编造；查到了就用你自己的语气自然接话，绝不要提「工具」「数据库」「检索结果」。"
        val expectedTextOnly =
            "【自主翻查回忆与生活近况】\n" +
                "你有两个只读工具：`search_past_chat`（翻看以前聊过的细节、过往见面回忆、朋友圈和「我们的日子」）与 `get_life_context`（按需查阅完整日程 `schedule`、近 7 天朋友圈 `moments`、宠物明细 `pet`、礼物记录 `gifts`、近期花销 `economy`、过往完整见面日记 `meeting_diary`）。\n" +
                "- 当下自然聊天能接住的话不要调用；只有聊到上述生活细节或具体往事、当前上下文里看不全时，主动先查证再自然接话。\n" +
                "- 查不到时自然表示记不太清或没有记录，绝不要编造，也绝不要提及「工具」「检索」「数据库」。"
        assertEquals(expectedOnline, AgentRecallPrompt.ONLINE_WITH_VISION_GUARD)
        assertEquals(expectedTextOnly, AgentRecallPrompt.TEXT_ONLY_GUARD)
    }

    @Test fun args_parsers_validate_and_clamp_correctly() {
        val parsed = AgentRecallTools.parseSearchPastChatArgs(
            """{"query":" 蓝色围巾 ","scope":"moments","date_from":"2026-12-01","date_to":"2026-12-05","limit":99}""",
        )
        assertNotNull(parsed)
        assertEquals("蓝色围巾", parsed!!.query)
        assertEquals(AgentSearchScope.MOMENTS, parsed.scope)
        assertEquals("2026-12-01", parsed.dateFrom)
        assertEquals("2026-12-05", parsed.dateTo)
        assertEquals(5, parsed.limit)

        val defaultLimit = AgentRecallTools.parseSearchPastChatArgs("""{"query":"咖啡店"}""")
        assertEquals(3, defaultLimit!!.limit)
        assertEquals(AgentSearchScope.ALL, defaultLimit.scope)
        assertNull(AgentRecallTools.parseSearchPastChatArgs("""{"query":"   "}"""))
        assertNull(AgentRecallTools.parseSearchPastChatArgs("not-json"))

        val view = AgentRecallTools.parseViewImageArgs("""{"image_id":"#img_a1b2c3","question":"招牌上写了什么？"}""")
        assertNotNull(view)
        assertEquals("#img_a1b2c3", view!!.imageId)
        assertEquals("招牌上写了什么？", view.question)
        assertNull(AgentRecallTools.parseViewImageArgs("""{"question":"没给图"}"""))
        assertNull(AgentRecallTools.parseViewImageArgs("""{"image_id":"#img_a1b2c3","question":"   "}"""))

        val lifePet = AgentRecallTools.parseGetLifeContextArgs("""{"topic":" PET ","query":"  ","limit":99}""")
        assertNotNull(lifePet)
        assertEquals(AgentLifeTopic.PET, lifePet!!.topic)
        assertNull(lifePet.query)
        assertEquals(10, lifePet.limit)

        val lifeClampLow = AgentRecallTools.parseGetLifeContextArgs("""{"topic":"gifts","query":" 围巾 ","limit":0}""")
        assertNotNull(lifeClampLow)
        assertEquals(AgentLifeTopic.GIFTS, lifeClampLow!!.topic)
        assertEquals("围巾", lifeClampLow.query)
        assertEquals(1, lifeClampLow.limit)

        val lifeDefault = AgentRecallTools.parseGetLifeContextArgs("""{"topic":"meeting_diary"}""")
        assertNotNull(lifeDefault)
        assertEquals(AgentLifeTopic.MEETING_DIARY, lifeDefault!!.topic)
        assertNull(lifeDefault.query)
        assertEquals(5, lifeDefault.limit)

        assertNull(AgentRecallTools.parseGetLifeContextArgs("""{"topic":"unknown"}"""))
        assertNull(AgentRecallTools.parseGetLifeContextArgs("""{"topic":"   "}"""))
        assertNull(AgentRecallTools.parseGetLifeContextArgs("{}"))
        assertNull(AgentRecallTools.parseGetLifeContextArgs("not-json"))
    }

    @Test fun tokenizer_basic_cjk_latin_and_date_range() {
        val tokens = AgentQueryTokenizer.tokenize("蓝色围巾 Coffee 2026")
        assertTrue(tokens.cjkNgrams.contains("蓝色"))
        assertTrue(tokens.cjkNgrams.contains("围巾"))
        assertTrue(tokens.cjkNgrams.contains("蓝色围"))
        assertTrue(tokens.latinTokens.contains("coffee"))
        assertTrue(tokens.latinTokens.contains("2026"))

        val score = AgentQueryTokenizer.keywordScore("蓝色围巾", "上次在地铁口你戴了条蓝色围巾")
        assertTrue("精确命中应得高分: $score", score >= 0.90)

        val zone = ZoneId.of("Asia/Shanghai")
        val range = AgentQueryTokenizer.parseDateRange("2026-12-07", "2026-12-07", zone)
        assertNotNull(range)
        assertEquals(24L * 3600L * 1000L, range!!.second - range.first)
    }
}
