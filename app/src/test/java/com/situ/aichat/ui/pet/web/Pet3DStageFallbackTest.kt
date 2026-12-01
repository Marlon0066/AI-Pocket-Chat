package com.situ.aichat.ui.pet.web

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.ui.pet.PetMoodType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * T2-3：验证 Pet3DStageView 装载序锁定为 init → setFlags，ON_RESUME 推送最新 flags，
 * 且 JS onError 后平滑切至兜底视图不崩。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class Pet3DStageFallbackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun findWebView(v: View): WebView? = when (v) {
        is WebView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { findWebView(v.getChildAt(it)) }
        else -> null
    }

    private val pet = CharacterPetEntity(uuid = "pet-stage-1", name = "布丁", speciesRaw = "cat", growthStageRaw = "adult")

    @Test
    fun `init precedes setFlags, resume pushes live flags, and onError switches to fallback without crashing`() {
        val sent = mutableListOf<String>()
        var capturedBridge: PetWebBridge? = null
        var reduceMotion by mutableStateOf(false)
        val owner = TestLifecycleOwner()
        owner.registry.currentState = Lifecycle.State.RESUMED

        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                Box(Modifier.fillMaxSize()) {
                    Pet3DStageView(
                        pet = pet,
                        skin = "warm",
                        timeBucket = "afternoon",
                        isDark = false,
                        mood = PetMoodType.HAPPY,
                        isNapping = false,
                        isWalking = false,
                        cameraLocked = false,
                        actionToken = 0,
                        actionName = null,
                        reduceMotion = reduceMotion,
                        lowPower = false,
                        onTapZone = {},
                        onRubPulse = {},
                        onRubComplete = {},
                        onSnapshotsCaptured = { _, _, _, _ -> },
                        jsSink = { sent += it },
                        onBridgeCreatedForTest = { capturedBridge = it },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.runOnUiThread {
            val wv = findWebView(compose.activity.window.decorView)
            assertNotNull("WebView should be attached before error", wv)
            wv!!.webViewClient.onPageFinished(wv, "file:///android_asset/pet_web/index.html")
        }
        compose.waitForIdle()

        val initIdx = sent.indexOfFirst { it.startsWith("init(") }
        val flagsIdx = sent.indexOfFirst { it.startsWith("setFlags(") }
        assertTrue("init must be emitted", initIdx >= 0)
        assertTrue("setFlags must follow init", flagsIdx > initIdx)

        // Flip reduceMotion -> ON_PAUSE -> ON_RESUME must send current true (not frozen false)
        reduceMotion = true
        compose.waitForIdle()
        sent.clear()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        compose.waitForIdle()
        val resumedFlags = sent.lastOrNull { it.startsWith("setFlags(") }
        assertNotNull("ON_RESUME must re-push setFlags", resumedFlags)
        assertTrue("ON_RESUME setFlags must reflect live reduceMotion=true", resumedFlags!!.contains("\\\"reduceMotion\\\":true"))

        // Trigger JS onError -> switches cleanly to PetStageFallbackView
        assertNotNull(capturedBridge)
        capturedBridge!!.onError("simulated_webgl_context_lost")
        ShadowLooper.idleMainLooper()
        compose.waitForIdle()

        compose.onNodeWithTag(PET_STAGE_FALLBACK_TAG).assertIsDisplayed()
        compose.runOnUiThread {
            assertEquals(null, findWebView(compose.activity.window.decorView))
        }
    }
}
