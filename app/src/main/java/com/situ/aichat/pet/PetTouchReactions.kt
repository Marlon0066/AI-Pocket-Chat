package com.situ.aichat.pet

import kotlin.random.Random

/**
 * 3D 潮玩互动触控区与状态反应类型（6 区 × 5 性格 × 3 条 = 90 条本地文案）。
 */
enum class PetTouchZone(val raw: String) {
    HEAD("head"),
    CHEEK("cheek"),
    BELLY("belly"),
    TAIL("tail"),
    RUB_PURR("rub_purr"),
    NAP("nap");

    companion object {
        private val tapZones = mapOf(
            HEAD.raw to HEAD,
            CHEEK.raw to CHEEK,
            BELLY.raw to BELLY,
            TAIL.raw to TAIL,
        )

        /** 仅接受 JS `onTapZone` 白名单 4 区（head/cheek/belly/tail），其余返回 null。 */
        fun fromTapZone(raw: String?): PetTouchZone? = if (raw == null) null else tapZones[raw]
    }
}

/**
 * 3D 分区摸宠 / 揉毛呼噜 / 小憩本地反应文案库（不碰 `PetReactionTexts`、不调 LLM）。
 */
object PetTouchReactions {

    fun randomReaction(
        personality: PetPersonalityType,
        zone: PetTouchZone,
        random: Random = Random.Default,
    ): String {
        val list = reactions[personality]?.get(zone)
        return list?.randomOrNull(random) ?: "…"
    }

    internal val reactions: Map<PetPersonalityType, Map<PetTouchZone, List<String>>> = mapOf(
        PetPersonalityType.LIVELY to mapOf(
            PetTouchZone.HEAD to listOf("嘿嘿，再多摸两下头顶！", "耳朵都要开心得翘起来啦！", "哇，头顶暖呼呼的！"),
            PetTouchZone.CHEEK to listOf("腮帮子被捏软啦～", "蹭蹭你的手指！", "哈哈好痒，不要停！"),
            PetTouchZone.BELLY to listOf("哎呀戳到小肚皮了！", "弹起来啦！再戳一下！", "肚肚软绵绵的吧～"),
            PetTouchZone.TAIL to listOf("尾巴甩给你看！呼呼～", "抓不到我的小尾巴！", "尾巴摇得像小风扇啦！"),
            PetTouchZone.RUB_PURR to listOf("呼噜呼噜～毛都被揉蓬松啦！", "哇好舒服，整只都要化掉啦！", "再来一轮揉毛大作战！"),
            PetTouchZone.NAP to listOf("盖好小毯子充五分钟电！", "先眯一小会儿，醒了继续玩～", "钻进被窝啦，晚安一分钟！"),
        ),
        PetPersonalityType.LAZY to mapOf(
            PetTouchZone.HEAD to listOf("嗯…摸头好催眠…", "手暖暖的…有点困了…", "顺着毛摸…舒服…"),
            PetTouchZone.CHEEK to listOf("脸颊贴贴…不想动…", "软乎乎的给你靠一会儿…", "嗯呜…别捏太用力…"),
            PetTouchZone.BELLY to listOf("肚皮露给你了…轻点戳…", "哎哟…把瞌睡虫戳醒了…", "圆滚滚的，好摸吧…"),
            PetTouchZone.TAIL to listOf("尾巴慢慢摆一下…算回应你…", "别扯尾巴呀…我在省电…", "尾巴尖晃呀晃…"),
            PetTouchZone.RUB_PURR to listOf("呼噜…快被揉睡着了…", "这手法…可以申请一直揉吗…", "暖烘烘的…像晒太阳…"),
            PetTouchZone.NAP to listOf("终于盖上小毯子啦…zzz", "今天最期待的时刻就是小憩…", "毯子软软的…别叫醒我哦…"),
        ),
        PetPersonalityType.CLINGY to mapOf(
            PetTouchZone.HEAD to listOf("最喜欢你摸摸我的头了！", "手不要拿开好不好～", "被你摸头觉得好安心呀"),
            PetTouchZone.CHEEK to listOf("用脸蛋贴贴你的掌心～", "只给你一个人捏脸哦", "靠近一点点嘛～"),
            PetTouchZone.BELLY to listOf("软肚皮只给最信任的你戳！", "嘿嘿，被你挠痒痒也开心", "抱抱我再戳一下好不好"),
            PetTouchZone.TAIL to listOf("尾巴偷偷勾住你的手指～", "尾巴也在说好喜欢你呢", "你看，一见到你尾巴就停不下来"),
            PetTouchZone.RUB_PURR to listOf("呼噜呼噜…想一直赖在你手心里", "被揉得心都化啦，最喜欢你！", "再多陪我揉一会儿嘛～"),
            PetTouchZone.NAP to listOf("我盖毯子眯一会儿，你要在旁边哦", "闭眼也能听见你的声音就好安心", "小憩完第一时间要抱抱你～"),
        ),
        PetPersonalityType.INDEPENDENT to mapOf(
            PetTouchZone.HEAD to listOf("嗯，手法还算过关。", "…只许摸头顶三秒。", "行吧，勉强让你顺一下毛。"),
            PetTouchZone.CHEEK to listOf("别老捏脸，会变圆的。", "…也就给你碰一下。", "哼，手还挺暖。"),
            PetTouchZone.BELLY to listOf("喂，肚皮可是重要防线。", "…这次就不计较了。", "少戳两下，我很有威严的。"),
            PetTouchZone.TAIL to listOf("尾巴尖轻点碰。", "甩一下表示我知道你在。", "…别跟尾巴较劲。"),
            PetTouchZone.RUB_PURR to listOf("…呼噜声只是喉咙太放松了。", "嗯…勉强算五星按摩。", "别得意，我只是今天心情不错。"),
            PetTouchZone.NAP to listOf("我先小憩片刻，有事轻声叫我。", "毯子还挺合身，谢了。", "休息也是正经日程。"),
        ),
        PetPersonalityType.TIMID to mapOf(
            PetTouchZone.HEAD to listOf("轻、轻一点…嗯，好温柔…", "你的手心好暖，我不怕了…", "偷偷把头顶往你手边凑了凑…"),
            PetTouchZone.CHEEK to listOf("脸颊被你碰得热热的…", "有点害羞…但挺喜欢的…", "轻轻贴一下你的指尖…"),
            PetTouchZone.BELLY to listOf("呀！吓一跳…原来是你在逗我…", "肚皮好痒…嘿嘿（小声）", "轻点戳的话…我可以忍住笑…"),
            PetTouchZone.TAIL to listOf("尾巴缩了一下又慢慢晃开了…", "别吓到我的小尾巴呀…", "小心翼翼用尾巴碰碰你…"),
            PetTouchZone.RUB_PURR to listOf("呼噜…好像一点也不紧张了…", "这样轻轻揉着好踏实呀…", "耳朵都放松下来了…谢谢你…"),
            PetTouchZone.NAP to listOf("躲进小毯子里好有安全感…", "悄悄眯一会儿，你别走远哦…", "毯子香香的…晚安一小会儿…"),
        ),
    )
}
