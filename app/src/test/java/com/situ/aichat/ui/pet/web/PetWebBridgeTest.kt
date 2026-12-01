package com.situ.aichat.ui.pet.web

import com.situ.aichat.pet.PetTouchZone
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * T2-4：验证 PetWebBridge 合法 zone 转发、非法 zone 丢弃、揉毛 320ms 节流、release() 后全丢弃与超长快照拦截。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PetWebBridgeTest {

    @Test
    fun `valid zones forward, invalid zones drop, rub pulse throttles, and oversized snapshot drops`() {
        val zones = mutableListOf<PetTouchZone>()
        var rubPulses = 0
        var rubCompletes = 0
        var snapshots = 0
        var clockMs = 1000L

        val bridge = PetWebBridge(
            onReadyCb = {},
            onFirstFrameCb = {},
            onErrorCb = {},
            onTapZoneCb = { zones += it },
            onRubPulseCb = { rubPulses++ },
            onRubCompleteCb = { rubCompletes++ },
            onSnapshotsCb = { _, _, _ -> snapshots++ },
            nowUptimeMs = { clockMs },
        )

        bridge.onTapZone("head")
        bridge.onTapZone("cheek")
        bridge.onTapZone("belly")
        bridge.onTapZone("tail")
        bridge.onTapZone("nap")
        bridge.onTapZone("invalid_zone")
        bridge.onTapZone(null)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(PetTouchZone.HEAD, PetTouchZone.CHEEK, PetTouchZone.BELLY, PetTouchZone.TAIL), zones)

        // Rub pulse throttling (>= 320ms)
        bridge.onRubPulse()
        ShadowLooper.idleMainLooper()
        clockMs += 200L
        bridge.onRubPulse()
        ShadowLooper.idleMainLooper()
        clockMs += 150L
        bridge.onRubPulse()
        ShadowLooper.idleMainLooper()
        assertEquals(2, rubPulses)

        bridge.onRubComplete()
        ShadowLooper.idleMainLooper()
        assertEquals(1, rubCompletes)

        // Snapshots: oversized or blank rejected, valid accepted
        val huge = "A".repeat(PetWebBridge.MAX_SNAPSHOT_CHARS + 1)
        bridge.onSnapshotsCaptured("pet:hash", huge, "ok")
        bridge.onSnapshotsCaptured("pet:hash", "", "ok")
        bridge.onSnapshotsCaptured("", "ok", "ok")
        assertEquals(0, snapshots)

        bridge.onSnapshotsCaptured("pet:hash", "portraitB64", "fullB64")
        assertEquals(1, snapshots)
    }

    @Test
    fun `release silently drops all subsequent and in-flight callbacks`() {
        var hits = 0
        val bridge = PetWebBridge(
            onReadyCb = { hits++ },
            onFirstFrameCb = { hits++ },
            onErrorCb = { hits++ },
            onTapZoneCb = { hits++ },
            onRubPulseCb = { hits++ },
            onRubCompleteCb = { hits++ },
            onSnapshotsCb = { _, _, _ -> hits++ },
        )

        bridge.onReady()
        bridge.release()
        bridge.onFirstFrame()
        bridge.onError("boom")
        bridge.onTapZone("head")
        bridge.onRubPulse()
        bridge.onRubComplete()
        bridge.onSnapshotsCaptured("pet:hash", "p", "f")
        ShadowLooper.idleMainLooper()

        assertEquals(0, hits)
    }
}
