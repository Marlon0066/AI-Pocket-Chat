package com.situ.aichat.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.situ.aichat.data.local.entity.LogEntryEntity
import com.situ.aichat.diagnostics.CallLogRecord
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogSearchHitRow
import com.situ.aichat.diagnostics.LogShapeRow
import com.situ.aichat.diagnostics.LogToolInfoRow
import kotlinx.coroutines.flow.Flow

/**
 * 上下文日志 DAO（批 D）。写入 + 列表读取 + 容量轮转 + 一键去隐私 + 失败率审计喂数。
 *
 * 轮转用「取分界 timestamp + 批量删」（[oldestTimestampAtOffset] + [deleteOlderThanInclusive]）而非逐条删，1:1 iOS。
 */
@Dao
interface LogDao {

    /** 插入一条记录，返回 rowId。 */
    @Insert
    suspend fun insert(entry: LogEntryEntity): Long

    /**
     * 列表页：最新 [limit] 条倒序（Flow 实时刷新）。**轻投影** [LogListRow]——绝不 SELECT *：
     * 全量记录后正文列单条可达数十万字，整实体进列表 Flow = 每次刷新搬几十 MB（见 [LogListRow] KDoc）。
     */
    @Query("SELECT $LIST_COLUMNS FROM log_entries ORDER BY timestampMillis DESC, id DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<LogListRow>>

    /** 省钱卡命中行（四期·图纸二 §3.5）：某来源最近 [limit] 条**成功**记录，轻投影同 [recent]。 */
    @Query(
        "SELECT $LIST_COLUMNS FROM log_entries WHERE source = :source AND isSuccess = 1 " +
            "ORDER BY timestampMillis DESC, id DESC LIMIT :limit",
    )
    fun recentSuccessBySource(source: String, limit: Int): Flow<List<LogListRow>>

    /** 详情/分段页：按 id 取单条（D-3 UI；不存在返回 null）。 */
    @Query("SELECT * FROM log_entries WHERE id = :id")
    suspend fun getById(id: Long): LogEntryEntity?

    /** 总条数（轮转判断用，避免为计数加载全表）。 */
    @Query("SELECT COUNT(*) FROM log_entries")
    suspend fun count(): Int

    /** 升序第 [offset] 条的 timestamp（轮转分界；越界返回 null）。 */
    @Query("SELECT timestampMillis FROM log_entries ORDER BY timestampMillis ASC, id ASC LIMIT 1 OFFSET :offset")
    suspend fun oldestTimestampAtOffset(offset: Int): Long?

    /** 删除分界（含）之前的旧记录，返回删除条数。 */
    @Query("DELETE FROM log_entries WHERE timestampMillis <= :cutoffMillis")
    suspend fun deleteOlderThanInclusive(cutoffMillis: Long): Int

    /** 删除单条（详情页删除用）。 */
    @Query("DELETE FROM log_entries WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 清空全部（设置页「清空全部日志」）。 */
    @Query("DELETE FROM log_entries")
    suspend fun deleteAll()

    /**
     * 一键去隐私·SQL 步：清既有日志的正文（[LogEntryEntity.fullContext]/[LogEntryEntity.responseContent]/
     * [LogEntryEntity.contextSegmentsJson]/[LogEntryEntity.requestJson]），保留时间/角色/模型/耗时/token 等元数据，返回受影响条数。
     * **不动 toolInfoJson**——其内「名与计数=元数据恒存、参数预览=内容」只能代码级重消毒，
     * 完整入口 = [com.situ.aichat.diagnostics.ContextLogService.purgeSensitiveText]（复核 R1 补）。
     * **不动 shapeJson / sendAdaptationJson**（四期·图纸三：只有指纹 / 计数，不含正文）。
     */
    @Query(
        "UPDATE log_entries SET fullContext = '', responseContent = NULL, contextSegmentsJson = '', requestJson = '' " +
            "WHERE fullContext != '' OR responseContent IS NOT NULL OR contextSegmentsJson != '' OR requestJson != ''",
    )
    suspend fun purgeFullText(): Int

    /** 一键去隐私·遥测子步（复核 R1）：取仍带工具遥测 JSON 的行（id+json 轻投影）。 */
    @Query("SELECT id, toolInfoJson FROM log_entries WHERE toolInfoJson != ''")
    suspend fun toolInfoRows(): List<LogToolInfoRow>

    /** 列级回写单行工具遥测 JSON（去隐私剥参数预览用；列级=不碰其他列）。 */
    @Query("UPDATE log_entries SET toolInfoJson = :encoded WHERE id = :id")
    suspend fun updateToolInfo(id: Long, encoded: String)

    /**
     * 失败率审计喂数（接 [com.situ.aichat.diagnostics.FailureRateAudit]）：取 [sinceMillis] 起的来源/成败/时间投影。
     * 列名对齐 [CallLogRecord] 构造参数，Room 直接映射。
     */
    @Query("SELECT source, isSuccess, timestampMillis FROM log_entries WHERE timestampMillis >= :sinceMillis")
    suspend fun recordsSince(sinceMillis: Long): List<CallLogRecord>

    /** 缓存断点（四期·图纸三 §3.7）：同一对话、同一来源、在它之前的最近一条成功记录的形状与分段。 */
    @Query(
        "SELECT id, timestampMillis, shapeJson, contextSegmentsJson FROM log_entries WHERE conversationUuid = :conversationUuid " +
            "AND source = :source AND isSuccess = 1 AND (timestampMillis < :beforeTimestampMillis OR " +
            "(timestampMillis = :beforeTimestampMillis AND id < :beforeId)) ORDER BY timestampMillis DESC, id DESC LIMIT 1",
    )
    suspend fun previousComparable(conversationUuid: String, source: String, beforeTimestampMillis: Long, beforeId: Long): LogShapeRow?

    /** 全局关键词检索（状态与日志重构·卷一）：调用方须经 `escapeSqlLike` 转义通配符。 */
    @Query(
        "SELECT id, timestampMillis, characterName, characterUuid, modelName, isSuccess, source, durationMillis, " +
            "promptTokens, completionTokens, cacheHitTokens, cacheMissTokens, errorMessage, failureKind, httpStatus, " +
            "fullContext, responseContent, toolInfoJson FROM log_entries " +
            "WHERE fullContext LIKE :escapedLike ESCAPE '\\' " +
            "OR responseContent LIKE :escapedLike ESCAPE '\\' " +
            "OR toolInfoJson LIKE :escapedLike ESCAPE '\\' " +
            "OR errorMessage LIKE :escapedLike ESCAPE '\\' " +
            "OR characterName LIKE :escapedLike ESCAPE '\\' " +
            "OR modelName LIKE :escapedLike ESCAPE '\\' " +
            "ORDER BY timestampMillis DESC, id DESC LIMIT :limit",
    )
    suspend fun searchRecent(escapedLike: String, limit: Int = 60): List<LogSearchHitRow>

    /** 指定时刻起的失败条数（设置主页回显与体检页共用）。 */
    @Query("SELECT COUNT(*) FROM log_entries WHERE isSuccess = 0 AND timestampMillis >= :sinceMillis")
    fun recentFailureCountSince(sinceMillis: Long): Flow<Int>

    companion object {
        /** 列表轻投影 [LogListRow] 的列清单（[recent] / [recentSuccessBySource] 共用·四期·图纸三单源）。 */
        const val LIST_COLUMNS = "id, timestampMillis, characterName, modelName, isSuccess, source, messageCount, " +
            "durationMillis, errorMessage, promptTokens, completionTokens, cacheHitTokens, cacheMissTokens, " +
            "isTokenEstimated, conversationUuid, characterUuid, turnId, anchorMessageUuid, providerType, failureKind, httpStatus, " +
            "reasoningTokens, toolInfoJson, (fullContext != '' OR requestJson != '') AS hasDetailText"
    }
}
