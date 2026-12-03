package com.situ.aichat.diagnostics

/**
 * 全文检索轻投影（状态与日志重构·卷一）：[com.situ.aichat.data.local.dao.LogDao.searchRecent] 的返回行。
 *
 * 仅携带列表摘要、匹配摘录生成所需的正文/错误/工具列，避免 SELECT * 搬运 shapeJson / requestJson 等大字段。
 */
data class LogSearchHitRow(
    val id: Long,
    val timestampMillis: Long,
    val characterName: String = "",
    val characterUuid: String? = null,
    val modelName: String = "",
    val isSuccess: Boolean = true,
    val source: String = LogSource.CHAT,
    val durationMillis: Long? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cacheHitTokens: Int = 0,
    val cacheMissTokens: Int = 0,
    val errorMessage: String? = null,
    val failureKind: String? = null,
    val httpStatus: Int? = null,
    val fullContext: String = "",
    val responseContent: String? = null,
    val toolInfoJson: String = "",
)

/** SQL LIKE 模糊查询转义：把 `\`, `%`, `_` 转为字面量并首尾包 `%`，配合 `ESCAPE '\'` 使用。 */
fun escapeSqlLike(rawQuery: String): String {
    val sb = StringBuilder(rawQuery.length + 8)
    sb.append('%')
    for (ch in rawQuery) {
        when (ch) {
            '\\', '%', '_' -> {
                sb.append('\\')
                sb.append(ch)
            }
            else -> sb.append(ch)
        }
    }
    sb.append('%')
    return sb.toString()
}

/** 排队中的 JobScheduler 任务条目（体检页专业排班明细用）。 */
data class BgPendingJobItem(val jobId: Int, val reasonLabel: String)

/** 近期被系统中途停止过的 WorkManager Worker 条目（体检页专业排班明细用）。 */
data class BgStoppedWorkerItem(
    val workerName: String,
    val stateName: String,
    val stopReasonLabel: String,
    val runAttemptCount: Int,
)

/** 后台任务健康实时快照（[BackgroundWorkDiagnostics.inspectSnapshot] 返回）。 */
data class BgWorkHealthSnapshot(
    val pendingJobs: List<BgPendingJobItem> = emptyList(),
    val stoppedWorkers: List<BgStoppedWorkerItem> = emptyList(),
    val apiLevel: Int = 0,
    val failedToInspect: Boolean = false,
)
