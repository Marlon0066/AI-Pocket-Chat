package com.situ.aichat.story

import com.situ.aichat.data.repository.StoryRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 「删除故事」共用协作者（级联删库收口点，书页 / 书架长按 / 档案全览长按共用）。
 * 原追更解锁闹钟已随故事重构彻底退役，删除入口仅执行级联删库并原样上抛异常供调用方处理。
 */
@Singleton
class StoryDeleter @Inject constructor(
    private val repository: StoryRepository,
) {

    /**
     * 删除一本故事（级联删章节/角色）。
     * @throws Exception 删库失败时原样上抛。
     */
    suspend fun delete(storyId: String) {
        repository.deleteStory(storyId)
    }
}
