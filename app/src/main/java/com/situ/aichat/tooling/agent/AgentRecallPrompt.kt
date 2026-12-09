package com.situ.aichat.tooling.agent

/**
 * 卷三轻量陪伴型 Agent 自主只读查阅的 step5 守卫提示词（逐字锁定 · 图纸 §3.5 / §9）。
 *
 * 仅含纯自然语言与工具名指引，绝不引入任何新文本暗号标记，不与既有解析器或检测器耦合。
 */
internal object AgentRecallPrompt {

    /** 在线聊天且具备视觉模型时下发（`search_past_chat` + `view_image` + `get_life_context`）。 */
    const val ONLINE_WITH_VISION_GUARD: String =
        "【自主翻查记忆、旧照与生活近况】\n" +
            "你有三个只读工具：`search_past_chat`（翻看历史聊天、见面回忆、朋友圈和「我们的日子」）、`view_image`（重新细看历史发过的原图）与 `get_life_context`（按需查阅今日与近几天完整日程 `schedule`、近 7 天朋友圈 `moments`、宠物详细状态与装扮 `pet`、完整礼物记录 `gifts`、近期花销记录 `economy`、过往完整见面日记 `meeting_diary`）。\n" +
            "- 日常闲聊、靠眼前上下文就能自然接住的话，不要多此一举调用工具。\n" +
            "- 当对方问起或聊到你的日程全貌、朋友圈动态、宠物明细、互送过的礼物、近期花销、更早的见面细节，或提到以前聊过的事与旧照细节而当前上下文里看不全时，主动先调用对应工具查证再回答。\n" +
            "- 查历史原图时，优先把上下文或检索结果里的图片编号（如 #img_a1b2c3）传给 `view_image` 并写清想看什么细节。\n" +
            "- 查不到时自然地说记不太清或没有新记录，绝不要编造；查到了就用你自己的语气自然接话，绝不要提「工具」「数据库」「检索结果」。"

    /** 线下见面或无视觉模型时下发（`search_past_chat` + `get_life_context`）。 */
    const val TEXT_ONLY_GUARD: String =
        "【自主翻查回忆与生活近况】\n" +
            "你有两个只读工具：`search_past_chat`（翻看以前聊过的细节、过往见面回忆、朋友圈和「我们的日子」）与 `get_life_context`（按需查阅完整日程 `schedule`、近 7 天朋友圈 `moments`、宠物明细 `pet`、礼物记录 `gifts`、近期花销 `economy`、过往完整见面日记 `meeting_diary`）。\n" +
            "- 当下自然聊天能接住的话不要调用；只有聊到上述生活细节或具体往事、当前上下文里看不全时，主动先查证再自然接话。\n" +
            "- 查不到时自然表示记不太清或没有记录，绝不要编造，也绝不要提及「工具」「检索」「数据库」。"

    fun guardPrompt(includeViewImage: Boolean): String =
        if (includeViewImage) ONLINE_WITH_VISION_GUARD else TEXT_ONLY_GUARD
}
