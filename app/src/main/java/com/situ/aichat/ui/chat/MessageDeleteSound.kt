package com.situ.aichat.ui.chat

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.situ.aichat.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 删除消息的「轻一声」音效（契约批准·短促柔和的下滑 pop，资源 `res/raw/message_delete.wav` 由脚本合成 110ms）。
 *
 * - 进程级懒加载单例（图纸 2026-11-29 L2）：首次进聊天页在 [Dispatchers.IO] 幂等预热一次 [SoundPool]，
 *   不阻塞进页首帧主线程、不随聊天页离屏反复销毁重建。
 * - 礼貌降噪：仅在响铃档（[AudioManager.RINGER_MODE_NORMAL]）出声；静音/振动档不出声（触觉仍给反馈）。
 * - 纯系统 API（SoundPool/AudioManager），无 GMS 依赖（铁律#4 不沾边）。
 *
 * @return 「播放一次」的函数；未加载完成或非响铃档时静默跳过（绝不抛异常、不阻塞）。
 */
@Composable
fun rememberMessageDeleteSound(): () -> Unit {
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(appContext) {
        withContext(Dispatchers.IO) {
            MessageDeleteSoundEngine.warmUp(appContext)
        }
    }
    return MessageDeleteSoundEngine::play
}

private object MessageDeleteSoundEngine {
    private const val VOLUME = 0.42f // 克制音量

    private val initialized = AtomicBoolean(false)
    @Volatile private var audioManager: AudioManager? = null
    @Volatile private var soundPool: SoundPool? = null
    @Volatile private var soundId: Int = 0
    @Volatile private var loaded: Boolean = false

    fun warmUp(appContext: Context) {
        if (!initialized.compareAndSet(false, true)) return
        runCatching {
            audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val pool = SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .build()
            soundPool = pool
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0 && sampleId != 0) {
                    soundId = sampleId
                    loaded = true
                }
            }
            val id = pool.load(appContext, R.raw.message_delete, 1)
            if (id != 0) soundId = id
        }
    }

    fun play() {
        if (!loaded) return
        // 静音 / 振动档不出声（仅触觉反馈），= 多数精致 App 的礼貌做法。
        if (audioManager?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        runCatching { soundPool?.play(soundId, VOLUME, VOLUME, 1, 0, 1f) }
    }
}
