package com.situ.aichat.data.backup

import com.situ.aichat.chat.image.ImageDetailCache
import com.situ.aichat.data.local.dao.ConversationDao
import com.situ.aichat.data.local.dao.ConversationMediaPaths
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.util.AudioStore
import com.situ.aichat.util.AvatarStore
import com.situ.aichat.util.ContentImageStore
import com.situ.aichat.util.WallpaperStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 覆盖导入旧角色前的磁盘媒体（旧头像 / 旧壁纸 / 聊天图片缩略图与语音）收集与提交后清理（绝不碰任何钱包/交易表）。
 *
 * 事务内：在 `characterDao.deleteByUuid(uuid)` 级联清空会话与消息行之前调用 [collectForCharacter]，
 * 捕获该角色的头像、壁纸与所有会话的聊天媒体路径及消息 uuid；
 * 事务提交后：调用 [deleteCollected] 回收磁盘旧文件并同步清空 [ImageDetailCache]，
 * 若事务回滚则绝不删旧文件、原数据毫发无损。
 */
@Singleton
class BackupOverwriteMediaCollector @Inject constructor(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val imageDetailCache: ImageDetailCache,
) {

    data class CollectedMedia(
        val paths: List<ConversationMediaPaths>,
        val messageUuids: List<String>,
        val avatarPath: String? = null,
        val wallpaperPath: String? = null,
    )

    suspend fun collectForCharacter(character: CharacterEntity): CollectedMedia =
        collectForCharacter(character.uuid).copy(
            avatarPath = character.avatarPath,
            wallpaperPath = character.chatWallpaperPath,
        )

    suspend fun collectForCharacter(characterUuid: String): CollectedMedia {
        val conversations = conversationDao.getByCharacter(characterUuid)
        if (conversations.isEmpty()) return CollectedMedia(emptyList(), emptyList())
        val paths = ArrayList<ConversationMediaPaths>()
        val uuids = ArrayList<String>()
        for (conv in conversations) {
            val media = messageDao.mediaPathsForConversation(conv.uuid)
            for (m in media) {
                paths.add(m)
                if (m.messageUUID.isNotBlank()) uuids.add(m.messageUUID)
            }
        }
        return CollectedMedia(paths = paths, messageUuids = uuids)
    }

    suspend fun deleteCollected(collected: List<CollectedMedia>) {
        if (collected.isEmpty()) return
        val allUuids = ArrayList<String>()
        withContext(Dispatchers.IO) {
            for (item in collected) {
                item.avatarPath?.let { AvatarStore.delete(it) }
                item.wallpaperPath?.let { WallpaperStore.delete(it) }
                allUuids.addAll(item.messageUuids)
                for (m in item.paths) {
                    AudioStore.delete(m.audioRelativePath)
                    ContentImageStore.delete(m.imageRelativePath)
                    ContentImageStore.delete(m.imageThumbnailRelativePath)
                }
            }
        }
        imageDetailCache.evictAll(allUuids)
    }
}
