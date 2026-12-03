package com.situ.aichat.ui.story

import android.util.Log
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.story.StoryGenerationTaskManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 写好了、等用户点「翻开」的那一章（暖陶与琉璃双脸统一）。 */
data class StoryReadyChapter(val chapterId: String, val chapterNumber: Int)

/**
 * 阅读器「生成完成后无缝交接 / 礼貌提示翻开」协作者（故事重构卷二 §2.2 / §3.2）。
 *
 * - [isViewingLiveStream] 返回 `true`（读者正在看当前流式直播正文）：写完落库那刻直接无缝切换
 *   [currentChapterId] 至最新章，并先发布 [handedOffLiveChapterId] 让 [StoryReaderScrollPersistence]
 *   跳过 `scrollToItem(0, 0)`，保持读者眼前阅读位置纹丝不动；
 * - [isViewingLiveStream] 返回 `false`（读者在翻旧章）：绝不强切页面，最新章章号等于刚才所写章号时
 *   发布 [ready]，由底部「第 N 章写好了 · 翻开 ›」胶囊等用户主动点击；
 * - 生成失败回落（无新章或最新章号不等于所写章号）：不切章、不出 [ready]。
 */
internal class StoryReaderGenerationWatcher(
    private val scope: CoroutineScope,
    private val activeGeneration: StateFlow<StoryGenerationTaskManager.GenerationProgress?>,
    private val storyId: StateFlow<String?>,
    private val latestChapterMeta: suspend (String) -> StoryChapterEntity?,
    private val currentChapterId: MutableStateFlow<String>,
    private val isViewingLiveStream: () -> Boolean,
) {
    private val _ready = MutableStateFlow<StoryReadyChapter?>(null)
    val ready: StateFlow<StoryReadyChapter?> = _ready.asStateFlow()

    private val _handedOffLiveChapterId = MutableStateFlow<String?>(null)
    val handedOffLiveChapterId: StateFlow<String?> = _handedOffLiveChapterId.asStateFlow()

    fun start() {
        scope.launch {
            var wasGenerating = false
            var writingNumber: Int? = null
            activeGeneration.collect { gen ->
                val nowGenerating = gen != null
                if (gen != null) {
                    writingNumber = gen.chapterNumber
                    _ready.value = null
                }
                if (wasGenerating && !nowGenerating) {
                    val sid = storyId.value
                    if (sid != null) {
                        val latest = latestChapterMeta(sid)
                        if (latest != null && latest.id != currentChapterId.value && latest.chapterNumber == writingNumber) {
                            if (isViewingLiveStream()) {
                                _handedOffLiveChapterId.value = latest.id
                                currentChapterId.value = latest.id
                                Log.i(TAG, "直播写完无缝交接 #${latest.chapterNumber}")
                            } else {
                                _ready.value = StoryReadyChapter(latest.id, latest.chapterNumber)
                            }
                        }
                    }
                }
                wasGenerating = nowGenerating
            }
        }
        // 用户自己翻到了写好的那一章 → 胶囊已无意义。
        scope.launch {
            currentChapterId.collect { id -> if (_ready.value?.chapterId == id) _ready.value = null }
        }
    }

    /** 消费一次性直播无缝交接标记（由 [StoryReaderScrollPersistence] 跳过回顶后调用）。 */
    fun consumeLiveHandoff() {
        _handedOffLiveChapterId.value = null
    }

    /** 点「翻开」：翻到写好的那章并清胶囊（没有就不动）。 */
    fun openReady() {
        val ready = _ready.value ?: return
        currentChapterId.value = ready.chapterId
        _ready.value = null
    }

    private companion object {
        const val TAG = "StoryReader"
    }
}
