package com.situ.aichat.ui.pet.web

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.JavascriptInterface
import com.situ.aichat.pet.PetTouchZone

/**
 * 3D 宠物舞台 JS → 原生回调桥（照 `WorldWebBridge` 范式）：
 * - `@JavascriptInterface` 方法跑在 WebView JS 线程，触摸与状态回调一律 `post` 回主线程；
 * - [onSnapshotsCaptured] 直接走回调交调用方切 `Dispatchers.IO` 写盘，不阻塞主线程与 JS 线程；
 * - [release] 后所有迟到回调静默丢弃；非法 `zone` 与超长快照静默拒绝；[onError] 严禁打印或外传 `msg`。
 */
internal class PetWebBridge(
    private val onReadyCb: () -> Unit,
    private val onFirstFrameCb: () -> Unit,
    private val onErrorCb: () -> Unit,
    private val onTapZoneCb: (PetTouchZone) -> Unit,
    private val onRubPulseCb: () -> Unit,
    private val onRubCompleteCb: () -> Unit,
    private val onSnapshotsCb: (requestId: String, portraitB64: String, fullB64: String) -> Unit,
    private val nowUptimeMs: () -> Long = { SystemClock.uptimeMillis() },
) {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var released = false

    @Volatile
    private var lastRubPulseMs = -RUB_PULSE_THROTTLE_MS

    fun release() {
        released = true
        main.removeCallbacksAndMessages(null)
    }

    private fun post(action: () -> Unit) {
        if (released) return
        main.post { if (!released) action() }
    }

    @JavascriptInterface
    fun onReady() = post(onReadyCb)

    @JavascriptInterface
    fun onFirstFrame() = post(onFirstFrameCb)

    /** 仅作降级信号，严禁记录日志或向用户展示 [msg]。 */
    @JavascriptInterface
    fun onError(@Suppress("UNUSED_PARAMETER") msg: String?) = post(onErrorCb)

    @JavascriptInterface
    fun onTapZone(zone: String?) {
        if (released) return
        val parsed = PetTouchZone.fromTapZone(zone) ?: return
        post { onTapZoneCb(parsed) }
    }

    @JavascriptInterface
    fun onRubPulse() {
        if (released) return
        post {
            val now = nowUptimeMs()
            if (now - lastRubPulseMs >= RUB_PULSE_THROTTLE_MS) {
                lastRubPulseMs = now
                onRubPulseCb()
            }
        }
    }

    @JavascriptInterface
    fun onRubComplete() = post(onRubCompleteCb)

    @JavascriptInterface
    fun onSnapshotsCaptured(requestId: String?, portraitB64: String?, fullB64: String?) {
        if (released) return
        val req = requestId?.takeIf { it.isNotBlank() && it.length <= MAX_REQUEST_ID_CHARS } ?: return
        val portrait = portraitB64?.takeIf { it.isNotBlank() && it.length <= MAX_SNAPSHOT_CHARS } ?: return
        val full = fullB64?.takeIf { it.isNotBlank() && it.length <= MAX_SNAPSHOT_CHARS } ?: return
        onSnapshotsCb(req, portrait, full)
    }

    companion object {
        const val NAME = "AndroidBridge"
        const val JS_NAMESPACE = "petWeb"
        internal const val RUB_PULSE_THROTTLE_MS = 320L
        internal const val MAX_SNAPSHOT_CHARS = 2 * 1024 * 1024
        private const val MAX_REQUEST_ID_CHARS = 128
    }
}
