package com.situ.aichat.ui.chat

import android.util.Log
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.PromiseEntity
import com.situ.aichat.data.local.entity.PromiseSource
import com.situ.aichat.data.local.entity.PromiseStatus
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.promise.PromiseChatTool
import com.situ.aichat.promise.PromiseLedgerService
import com.situ.aichat.promise.PromiseReconciliation
import com.situ.aichat.promise.PromiseToolAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 聊天内「我们的约定」记账动作的**闸门 + 落库 + 当场提示**（图纸 2026-09-06 约定工具调用化 §3.5）。
 *
 * 分工：解码归 [PromiseChatTool]（工具 / 暗号两路），搬运归引擎，本类只做四件事——
 * ① 见面中短路（见面里说定的走见面回顾便车·E5）；② [screen] 四道闸（模型说的每个字都过闸再落库·宁漏勿错）；
 * ③ 落库只经 [PromiseLedgerService]（`register` / `applyChange` / `resolveManually`，**绝不直碰 DAO**）；
 * ④ 组 [PromiseHint] 并排队显示（等 [blocked] 让位 → 4 秒后自动收）。
 *
 * **两个 scope 有意不同**（§0.②-8）：落库跑在调用方的回合协程（`chatTurnScope`·退出会话不取消 → 账照记），
 * 提示的等待 / 计时跑本类的 [scope]（VM `viewModelScope`·屏没了提示自然作废，账本页仍有）。
 *
 * 日志纪律（REDLINES §3）：只打计数 / 状态，**绝不打约定内容与证据**。
 */
internal class ChatPromiseToolHandler(
    private val scope: CoroutineScope,
    private val ledger: PromiseLedgerService,
    private val conversationRepo: ConversationRepository,
    private val blocked: StateFlow<Boolean>,
    private val conversationUuid: String,
) {

    private val _hint = MutableStateFlow<PromiseHint?>(null)
    val hint: StateFlow<PromiseHint?> = _hint.asStateFlow()

    private var hintJob: Job? = null
    private var counter = 0L

    /** Agent 循环内单条约定同步过闸与落库（先确定性闸、最后证据闸；仅缺证据且 ≥6 字时返 `DEFERRED_EVIDENCE` 终步二次过闸）。 */
    internal suspend fun executeSingleInLoop(
        action: PromiseToolAction,
        numberedOpen: List<PromiseEntity>,
        normHaystack: String,
        characterUuid: String,
        now: Long,
        usedRecords: Int,
        usedResolves: Int,
        seenResolveNos: MutableSet<Int>,
    ): PromiseExecResult {
        fun reject(reason: String) = PromiseExecResult(PromiseExecStatus.REJECTED, reason = reason)
        fun evidenceTooShort(ev: String) = PromiseLedgerService.normalize(ev).let { it.codePointCount(0, it.length) < PromiseReconciliation.EVIDENCE_MIN_LEN }
        return try {
            if (conversationRepo.get(conversationUuid)?.isInOfflineMode == true) {
                return reject("当前在线下见面中，见面期间说定的事会在散场回忆中统一整理，无需调用约定工具。")
            }
            when (action) {
                is PromiseToolAction.Record -> {
                    val content = action.content.trim()
                    when {
                        usedRecords >= PromiseChatTool.RECORD_CAP -> reject("本轮新约定已达上限（最多 2 条），本条未再写入。")
                        content.isEmpty() || content.codePointCount(0, content.length) > PromiseReconciliation.NEW_CONTENT_MAX_LEN ->
                            reject("约定内容为空或超过 60 字，本次未记入。")
                        PromiseLedgerService.AMOUNT_GUARD.containsMatchIn(content) -> reject("涉及红包、转账或金额的事项不记作约定，本次未记入。")
                        evidenceTooShort(action.evidence) -> reject("evidence 原话过短（不足 6 字），需摘抄对话中明确说定该事的原话。")
                        !PromiseReconciliation.evidenceOk(action.evidence, normHaystack) ->
                            PromiseExecResult(PromiseExecStatus.DEFERRED_EVIDENCE, deferredAction = action.copy(content = content))
                        else -> ledger.register(characterUuid, conversationUuid, content, action.dueAtMillis, PromiseSource.CHAT, "", now)
                            ?.let { PromiseExecResult(PromiseExecStatus.RECORDED, entity = it) }
                            ?: reject("账本里已有相同约定，无需重复记录。")
                    }
                }
                is PromiseToolAction.Resolve -> when {
                    usedResolves >= PromiseChatTool.RESOLVE_CAP -> reject("本轮了结约定已达上限（最多 3 条），本条未再处理。")
                    action.no !in 1..numberedOpen.size -> reject("编号 #${action.no} 超出当前【我们的约定】清单范围（共 ${numberedOpen.size} 条），本次未修改。")
                    action.status != PromiseStatus.FULFILLED && action.status != PromiseStatus.CANCELLED ->
                        reject("status 参数须为 fulfilled 或 cancelled，本次未修改。")
                    action.no in seenResolveNos -> reject("编号 #${action.no} 本轮已处理过，无需重复标记。")
                    evidenceTooShort(action.evidence) -> reject("evidence 原话过短（不足 6 字），需摘抄对话中能证明结果的原话。")
                    !PromiseReconciliation.evidenceOk(action.evidence, normHaystack) ->
                        PromiseExecResult(PromiseExecStatus.DEFERRED_EVIDENCE, deferredAction = action)
                    else -> {
                        val target = numberedOpen[action.no - 1]
                        if (ledger.applyChange(PromiseReconciliation.VerifiedChange(target.uuid, action.status, action.evidence), now)) {
                            seenResolveNos.add(action.no)
                            PromiseExecResult(PromiseExecStatus.RESOLVED, entity = target, resolvedStatus = action.status)
                        } else {
                            reject("编号 #${action.no} 对应的约定已了结或不存在，无需重复标记。")
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "约定工具循环内落库失败 type=${e::class.java.simpleName}")
            reject("约定账本暂时写入失败，请先自然继续聊天。")
        }
    }

    /** 展示给定落库结果对应的单条柔和横幅（全空不弹）。 */
    internal fun showOutcomeHint(outcome: PromiseApplyOutcome) {
        hintFor(outcome, ++counter)?.let(::show)
    }

    /** 回合尾收口：合并循环内已落库项与终步暂挂/文本暗号项，共享单轮 `RECORD_CAP` / `RESOLVE_CAP` 配额并合发唯一一条提示。 */
    internal suspend fun applyDeferredAndShowMerged(
        inLoopOutcome: PromiseApplyOutcome,
        deferredActions: List<PromiseToolAction>,
        numberedOpen: List<PromiseEntity>,
        characterUuid: String,
        haystack: String,
        now: Long,
    ) {
        val hasInLoop = inLoopOutcome.recorded.isNotEmpty() || inLoopOutcome.fulfilled.isNotEmpty() || inLoopOutcome.cancelled.isNotEmpty()
        if (!hasInLoop && deferredActions.isEmpty()) return
        if (!hasInLoop) {
            applyAndShow(deferredActions, numberedOpen, characterUuid, haystack, now)
            return
        }
        val recorded = ArrayList(inLoopOutcome.recorded)
        val fulfilled = ArrayList(inLoopOutcome.fulfilled)
        val cancelled = ArrayList(inLoopOutcome.cancelled)
        try {
            if (deferredActions.isNotEmpty() && conversationRepo.get(conversationUuid)?.isInOfflineMode != true) {
                val alreadyResolved = (fulfilled + cancelled).mapTo(HashSet()) { it.uuid }
                persistScreened(
                    screen(deferredActions, numberedOpen, haystack),
                    (PromiseChatTool.RECORD_CAP - recorded.size).coerceAtLeast(0),
                    (PromiseChatTool.RESOLVE_CAP - alreadyResolved.size).coerceAtLeast(0),
                    alreadyResolved, characterUuid, now, recorded, fulfilled, cancelled,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "约定终步补录失败 count=${deferredActions.size} type=${e::class.java.simpleName}")
        }
        showOutcomeHint(PromiseApplyOutcome(recorded, fulfilled, cancelled))
    }

    /** 过闸 → 落库 → 出提示（图纸 §3.5 锁定顺序）。全程异常兜底不炸回合。 */
    suspend fun applyAndShow(
        actions: List<PromiseToolAction>,
        numberedOpen: List<PromiseEntity>,
        characterUuid: String,
        haystack: String,
        now: Long,
    ) {
        try {
            if (conversationRepo.get(conversationUuid)?.isInOfflineMode == true) return
            val screened = screen(actions, numberedOpen, haystack)
            if (screened.isEmpty()) return
            val recorded = ArrayList<PromiseEntity>()
            val fulfilled = ArrayList<PromiseEntity>()
            val cancelled = ArrayList<PromiseEntity>()
            persistScreened(
                screened, PromiseChatTool.RECORD_CAP, PromiseChatTool.RESOLVE_CAP, emptySet(),
                characterUuid, now, recorded, fulfilled, cancelled,
            )
            showOutcomeHint(PromiseApplyOutcome(recorded, fulfilled, cancelled))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "约定工具落库失败 count=${actions.size}", e)
        }
    }

    private suspend fun persistScreened(
        screened: Screened, remRecord: Int, remResolve: Int, alreadyResolvedUuids: Set<String>,
        characterUuid: String, now: Long,
        recorded: MutableList<PromiseEntity>, fulfilled: MutableList<PromiseEntity>, cancelled: MutableList<PromiseEntity>,
    ) {
        for (r in screened.records.take(remRecord)) {
            ledger.register(characterUuid, conversationUuid, r.content, r.dueAtMillis, PromiseSource.CHAT, "", now)?.let(recorded::add)
        }
        for ((target, change) in screened.resolves.filter { (t, _) -> t.uuid !in alreadyResolvedUuids }.take(remResolve)) {
            if (ledger.applyChange(change, now)) {
                if (change.status == PromiseStatus.FULFILLED) fulfilled.add(target) else cancelled.add(target)
            }
        }
    }

    /**
     * 撤销刚记下的那条（「不是约定」·D-2 点了直接生效不二次确认）。走 [PromiseLedgerService.resolveManually]
     * → `resolutionEvidence` 恒空，「证据空 = 手动标记」不变量继续成立。
     * 目标已被别处了结（返 false）→ 直接收提示，不报错（E11）。
     */
    fun undoRecorded(uuid: String) {
        hintJob?.cancel()
        hintJob = scope.launch {
            val ok = try {
                ledger.resolveManually(uuid, PromiseStatus.CANCELLED, System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "约定撤销失败", e) // 只打异常类型，绝不打内容
                false
            }
            if (ok) show(PromiseHint(PromiseHint.Kind.UNDONE, "", null, 0, 0, 0, ++counter)) else dismiss()
        }
    }

    fun dismiss() {
        hintJob?.cancel()
        _hint.value = null
    }

    /**
     * 排队显示（§3.5 锁定）：等 [blocked] 变 false 才出现（日历 toast / 断网条 / 网络恢复条 / 赴约钮在场时让它们先）；
     * 等超 [BLOCKED_WAIT_CAP_MILLIS] **放弃显示**（账已记，账本页看得到），绝不叠着显示。
     */
    private fun show(hint: PromiseHint) {
        hintJob?.cancel()
        hintJob = scope.launch {
            if (withTimeoutOrNull(BLOCKED_WAIT_CAP_MILLIS) { blocked.first { !it } } == null) {
                // 等超上限 → 放弃显示（账已记）。顺手清掉可能还挂着的上一条：它的计时 Job 已被本次 cancel，
                // 不清就会永远停在屏上，「记下了」那条只剩「不是约定」可点 → 误撤真约定（复核 R1 🟡-2）。
                _hint.value = null
                return@launch
            }
            _hint.value = hint
            delay(if (hint.kind == PromiseHint.Kind.UNDONE) UNDONE_MILLIS else HINT_MILLIS)
            if (_hint.value?.seq == hint.seq) _hint.value = null // 期间被别的提示接管 → 不越权清
        }
    }

    companion object {
        private const val TAG = "ChatPromiseTool"

        /** 提示停留时长（图纸 §9② 锁定·与日历 toast 同档）。 */
        const val HINT_MILLIS = 4000L

        /** 「好，当我没记」停留时长（图纸 §9② 锁定）。 */
        const val UNDONE_MILLIS = 1500L

        /** 等同槽其它横幅让位的上限；超时放弃显示（图纸 §9② 锁定）。 */
        const val BLOCKED_WAIT_CAP_MILLIS = 8000L

        /** 证据海：窗口内全部消息正文 + 本轮原始回复，去全部空白（[PromiseLedgerService.normalize] 单源）。 */
        fun haystack(messages: List<MessageEntity>, replyText: String): String =
            PromiseLedgerService.normalize(messages.joinToString("\n") { it.content } + "\n" + replyText)

        /**
         * 纯函数闸门（不碰 DB）。Record：非空 → ≤[PromiseReconciliation.NEW_CONTENT_MAX_LEN] 码点 → 证据闸；
         * Resolve：同 `no` 只取首条 → 编号在清单范围内 → status 白名单 → 证据闸。各取前
         * [PromiseChatTool.RECORD_CAP] / [PromiseChatTool.RESOLVE_CAP] 条。
         * 证据闸复用 [PromiseReconciliation.evidenceOk]（= 对账闸二平移到工具路·单源）。金额 / 去重由 `register` 挡。
         */
        fun screen(
            actions: List<PromiseToolAction>,
            numberedOpen: List<PromiseEntity>,
            normHaystack: String,
        ): Screened {
            val records = ArrayList<PromiseToolAction.Record>()
            val resolves = ArrayList<Pair<PromiseEntity, PromiseReconciliation.VerifiedChange>>()
            val seenNos = HashSet<Int>()
            for (action in actions) {
                when (action) {
                    is PromiseToolAction.Record -> {
                        if (records.size >= PromiseChatTool.RECORD_CAP) continue
                        val content = action.content.trim()
                        if (content.isEmpty()) continue
                        if (content.codePointCount(0, content.length) > PromiseReconciliation.NEW_CONTENT_MAX_LEN) continue
                        if (!PromiseReconciliation.evidenceOk(action.evidence, normHaystack)) continue
                        records.add(action.copy(content = content))
                    }
                    is PromiseToolAction.Resolve -> {
                        if (resolves.size >= PromiseChatTool.RESOLVE_CAP) continue
                        if (!seenNos.add(action.no)) continue // 同 no 重复只取首条
                        if (action.no !in 1..numberedOpen.size) continue // 编号越界（含清单为空）
                        if (action.status != PromiseStatus.FULFILLED && action.status != PromiseStatus.CANCELLED) continue
                        if (!PromiseReconciliation.evidenceOk(action.evidence, normHaystack)) continue
                        val target = numberedOpen[action.no - 1]
                        resolves.add(target to PromiseReconciliation.VerifiedChange(target.uuid, action.status, action.evidence))
                    }
                }
            }
            return Screened(records, resolves)
        }

        /**
         * 纯函数：落库结果 → 提示（图纸 §3.5 / D-4 锁定）。单记 / 单兑现 / 单取消各自成条（撤销键只在单记那条上）；
         * 其余组合（含同轮既记又了结）合并成一条计数提示；全空 → null。
         */
        fun hintFor(outcome: PromiseApplyOutcome, seq: Long): PromiseHint? {
            val r = outcome.recorded.size
            val f = outcome.fulfilled.size
            val c = outcome.cancelled.size
            return when {
                r + f + c == 0 -> null
                r == 1 && f + c == 0 ->
                    PromiseHint(PromiseHint.Kind.RECORDED, outcome.recorded[0].content, outcome.recorded[0].uuid, r, f, c, seq)
                f == 1 && r + c == 0 ->
                    PromiseHint(PromiseHint.Kind.FULFILLED, outcome.fulfilled[0].content, null, r, f, c, seq)
                c == 1 && r + f == 0 ->
                    PromiseHint(PromiseHint.Kind.CANCELLED, outcome.cancelled[0].content, null, r, f, c, seq)
                else -> PromiseHint(PromiseHint.Kind.MERGED, "", null, r, f, c, seq)
            }
        }
    }

    /** 过闸后的待落库动作（Resolve 已完成 no→uuid 映射）。 */
    internal data class Screened(
        val records: List<PromiseToolAction.Record>,
        val resolves: List<Pair<PromiseEntity, PromiseReconciliation.VerifiedChange>>,
    ) {
        fun isEmpty(): Boolean = records.isEmpty() && resolves.isEmpty()
    }
}

/** 循环内单条约定执行状态（严禁用 sealed interface，首项 RECORDED 兼容 relaxed mock）。 */
internal enum class PromiseExecStatus { RECORDED, RESOLVED, DEFERRED_EVIDENCE, REJECTED }

internal data class PromiseExecResult(
    val status: PromiseExecStatus = PromiseExecStatus.REJECTED,
    val entity: PromiseEntity? = null,
    val resolvedStatus: String = "",
    val deferredAction: PromiseToolAction? = null,
    val reason: String = "",
)

/** 本轮实际落库成功的三组（被守卫 / 陈旧防护拦下的不在内）。 */
internal data class PromiseApplyOutcome(
    val recorded: List<PromiseEntity>,
    val fulfilled: List<PromiseEntity>,
    val cancelled: List<PromiseEntity>,
)

/**
 * 当场提示的瞬态 UI 态（**不落库、不进消息表**）。两张脸共用此类型与 `promiseHintText` 纯函数。
 * [undoUuid] 仅 [Kind.RECORDED] 非空（撤的就是刚记下的那一条）；[recorded]/[fulfilled]/[cancelled] 供
 * [Kind.MERGED] 组「记下 N 条 · 兑现 M 条」；[seq] 让计时只清自己那一条。
 */
internal data class PromiseHint(
    val kind: Kind,
    val content: String,
    val undoUuid: String?,
    val recorded: Int,
    val fulfilled: Int,
    val cancelled: Int,
    val seq: Long,
) {
    enum class Kind { RECORDED, FULFILLED, CANCELLED, MERGED, UNDONE }
}
