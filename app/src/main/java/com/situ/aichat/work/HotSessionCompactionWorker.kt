package com.situ.aichat.work

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.situ.aichat.prompt.memory.HotSessionCompactionCoordinator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * 热聊闲时无损收口后台 Worker（图纸 §3.6）：
 * - [UNIQUE_DELAYED]：App 退后台排入延迟一次性任务（OpenRouter Claude 8min / 其余 20min），回前台即取消防切微信误杀；
 * - [UNIQUE_PERIODIC]：6 小时低频周期兜底（要求网络），无待收口会话直接 0 联网秒退。
 */
@HiltWorker
class HotSessionCompactionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val coordinator: HotSessionCompactionCoordinator,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val hadFailure = coordinator.runBackgroundSweep()
            if (hadFailure && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "热聊闲时收口 Worker 异常: ${e.javaClass.simpleName}")
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val TAG = "HotSessionCompactionWkr"
        private const val MAX_RETRY_ATTEMPTS = 2
        const val UNIQUE_DELAYED = "hot_session_compaction_delayed"
        const val UNIQUE_PERIODIC = "hot_session_compaction_periodic"
    }
}
