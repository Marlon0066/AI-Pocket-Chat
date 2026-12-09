package com.situ.aichat.data.local.dao

/**
 * 角色 3 列瘦投影：供桌面小组件、动态快捷方式与多宠名称查询等仅需身份基础信息的消费方使用，
 * 绕开 `characters` 表的三份长记忆摘要与 12+ 大 JSON 列。
 */
data class CharacterIdentity(
    val uuid: String,
    val name: String,
    val avatarPath: String?,
)

/**
 * 角色 5 列列表瘦投影：供聊天列表页（含壁纸预热）与双脸新建对话选择器（含人设单行副标题）使用，
 * 绕开其余 30+ 重列并保持全部列表展示与壁纸预热行为 100% 不变。
 */
data class CharacterListItem(
    val uuid: String,
    val name: String,
    val avatarPath: String?,
    val personalityDescription: String,
    val chatWallpaperPath: String?,
)
