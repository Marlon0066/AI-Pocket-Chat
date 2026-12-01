package com.situ.aichat.pet

import kotlin.random.Random

/**
 * 宠物散步目的地目录：关联世界系统 12 处真实地标（云野镇 / 陶丘 / 汐屿 / 世界奇观）与明信片游记拼句。
 */
object PetWalkLandmarks {

    data class WalkLandmark(
        val id: String,
        val name: String,
        val region: String,
        val sceneNote: String,
    )

    /** 锁定恰 12 处关联世界系统真实地标。 */
    val ALL: List<WalkLandmark> = listOf(
        WalkLandmark("yunye_cafe", "拾光咖啡馆", "云野镇", "暖黄露台飘着烘焙咖啡香"),
        WalkLandmark("yunye_book", "青苔书店", "云野镇", "木窗边洒满午后斜阳与旧书味"),
        WalkLandmark("yunye_park", "河畔公园", "云野镇", "柳荫微风拂过青石小径"),
        WalkLandmark("yunye_dock", "渡口码头", "云野镇", "木栈桥轻轻晃着细碎水光"),
        WalkLandmark("yunye_eat", "巷尾食铺", "云野镇", "晚风裹着刚出炉的暖甜香气"),
        WalkLandmark("yunye_square", "老槐树广场", "云野镇", "枝叶沙沙响，长椅暖烘烘的"),
        WalkLandmark("taoqiu_market", "釉色市集", "陶丘", "彩色釉陶小摊叮当作响"),
        WalkLandmark("taoqiu_view", "望原台", "陶丘", "登高远眺，云朵像软绵绵的棉花糖"),
        WalkLandmark("xiyu_beach", "落汐滩", "汐屿", "细白沙滩上留下一串小小的爪印"),
        WalkLandmark("xiyu_cove", "星沙湾", "汐屿", "潮水轻拍浅湾，贝壳闪着微光"),
        WalkLandmark("wonder_mirrorlake", "镜湖", "云泽奇观", "澄澈湖面映出云影与好奇的小脑袋"),
        WalkLandmark("wonder_firefly", "萤川萤火林", "萤川奇观", "点点微光穿梭在草叶间像落了星辰"),
    )

    fun pick(random: Random = Random.Default): WalkLandmark = ALL.random(random)

    fun find(id: String): WalkLandmark? = ALL.firstOrNull { it.id == id }

    /** 组合明信片游记文案（融汇地标、伴侣同行与行囊零食细节）。 */
    fun formatPostcardBody(
        landmark: WalkLandmark,
        eventDescription: String,
        companionName: String?,
        snackName: String?,
    ): String {
        val parts = ArrayList<String>(3)
        val lead = if (!companionName.isNullOrBlank()) {
            "和${companionName}在${landmark.name}漫步，${eventDescription}"
        } else {
            "在${landmark.name}闲逛时，${eventDescription}"
        }
        parts.add(lead)
        if (!snackName.isNullOrBlank()) {
            parts.add("途中开心分享了「${snackName}」")
        }
        return parts.joinToString("；")
    }
}
