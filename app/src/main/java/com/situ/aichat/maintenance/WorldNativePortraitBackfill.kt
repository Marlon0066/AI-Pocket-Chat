package com.situ.aichat.maintenance

import android.util.Log
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.CharacterDao
import com.situ.aichat.data.local.dao.WorldNativeDao
import com.situ.aichat.util.BundledArt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 存量官方原住民肖像冷启一次性补账（水彩资产卷一图纸 §3.4）：
 *
 * 为升级前已招募但 `avatarPath` 为空的官方原住民补写 `asset://world_natives/<slug>.webp`；
 * 采用条件列级 UPDATE（绝不覆盖已有自定义头像），全部条目无异常后再置 DataStore 完成标，
 * 若中途进程死亡或部分写入失败则不打标，下次启动幂等重试。
 */
@Singleton
class WorldNativePortraitBackfill @Inject constructor(
    private val worldNativeDao: WorldNativeDao,
    private val characterDao: CharacterDao,
    private val settingsPreferences: SettingsPreferences,
) {
    private val mutex = Mutex()

    suspend fun runOnceIfNeeded(): Int = mutex.withLock {
        if (settingsPreferences.isNativePortraitsBackfilled()) return 0

        val candidates = worldNativeDao.getAll().mapNotNull { state ->
            val uuid = state.recruitedCharacterUuid ?: return@mapNotNull null
            val uri = BundledArt.nativePortraitUriByNativeId(state.nativeId) ?: return@mapNotNull null
            uuid to uri
        }

        var written = 0
        var anyFailure = false
        for ((uuid, uri) in candidates) {
            runCatching { written += characterDao.fillAvatarPathIfBlank(uuid, uri) }
                .onFailure {
                    anyFailure = true
                    Log.w(TAG, "官方原住民肖像补齐跳过一条失败记录", it)
                }
        }

        if (!anyFailure) {
            settingsPreferences.markNativePortraitsBackfilled()
        }
        Log.i(TAG, "官方原住民存量肖像补齐：扫 ${candidates.size} 位，写回 $written")
        written
    }

    private companion object {
        const val TAG = "NativePortraitBackfill"
    }
}
