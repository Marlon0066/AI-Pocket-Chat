package com.situ.aichat.ui.pet.web

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetTouchZone
import com.situ.aichat.ui.pet.PetAnimationView
import com.situ.aichat.ui.pet.PetMoodBackground
import com.situ.aichat.ui.pet.PetMoodType
import com.situ.aichat.ui.pet.PetSnapshotStore
import com.situ.aichat.ui.world.web.allowFileToFileAccess
import com.situ.aichat.ui.world.web.callJs
import com.situ.aichat.ui.world.web.jsArg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal interface Pet3DStageController {
    fun resetCamera()
}

internal const val PET_STAGE_FALLBACK_TAG = "pet_3d_stage_fallback"
private const val REVEAL_TIMEOUT_MS = 8_000L
private const val SNAPSHOT_DEBOUNCE_MS = 400L

/**
 * 全屏离线 3D 宠物潮玩舞台宿主（照 `PlanetWebSceneView` 范式）：
 * - `blockNetworkLoads = true` + `allowFileAccess = true` + `allowFileToFileAccess()` + `LOAD_NO_CACHE`；
 * - 建视图抛异常、主帧加载出错、`onRenderProcessGone`、JS `onError` 或 8s 无首帧 → 自动切至 [PetStageFallbackView]；
 * - 全部回调走 `SideEffect` 刷新活引用 `PetWebHost`，防 Compose 闭包过期；
 * - 首帧后与外观切换 400ms 防抖自动触发离屏双尺寸证件照拍摄（已有缓存则跳过）。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun Pet3DStageView(
    pet: CharacterPetEntity,
    skin: String,
    timeBucket: String,
    isDark: Boolean,
    mood: PetMoodType,
    isNapping: Boolean,
    isWalking: Boolean,
    cameraLocked: Boolean,
    actionToken: Int,
    actionName: String?,
    reduceMotion: Boolean,
    lowPower: Boolean,
    onTapZone: (PetTouchZone) -> Unit,
    onRubPulse: () -> Unit,
    onRubComplete: () -> Unit,
    onSnapshotsCaptured: (petUuid: String, appearanceHash: String, portraitB64: String, fullB64: String) -> Unit,
    modifier: Modifier = Modifier,
    onControllerReady: (Pet3DStageController) -> Unit = {},
    jsSink: ((String) -> Unit)? = null,
    onBridgeCreatedForTest: ((PetWebBridge) -> Unit)? = null,
    captureSnapshotsEnabled: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val host = remember { PetWebHost() }

    var pageReady by remember { mutableStateOf(false) }
    var inited by remember { mutableStateOf(false) }
    var firstFrameSeen by remember { mutableStateOf(false) }
    var webFailed by remember { mutableStateOf(false) }
    var webDestroyed by remember { mutableStateOf(false) }
    var lastPushedPetJson by remember { mutableStateOf<String?>(null) }
    var lastPushedEnvJson by remember { mutableStateOf<String?>(null) }
    var seenActionToken by remember { mutableIntStateOf(actionToken) }

    val appearanceHash = remember(pet.speciesRaw, pet.growthStageRaw, pet.petMetadataJson) {
        PetAppearanceCatalog.appearanceHash(PetAppearanceCatalog.resolve(pet))
    }

    SideEffect {
        host.reduceMotion = reduceMotion
        host.lowPower = lowPower
        host.onFirstFrame = { firstFrameSeen = true }
        host.onError = { webFailed = true }
        host.onTapZone = onTapZone
        host.onRubPulse = onRubPulse
        host.onRubComplete = onRubComplete
        host.onSnapshots = { reqId, portrait, full ->
            PetWebData.parseSnapshotRequestId(reqId)?.let { (uuid, hash) ->
                onSnapshotsCaptured(uuid, hash, portrait, full)
            }
        }
    }

    val bridge: PetWebBridge = remember {
        val instance = PetWebBridge(
            onReadyCb = {},
            onFirstFrameCb = { host.onFirstFrame() },
            onErrorCb = { host.onError() },
            onTapZoneCb = { host.onTapZone(it) },
            onRubPulseCb = { host.onRubPulse() },
            onRubCompleteCb = { host.onRubComplete() },
            onSnapshotsCb = { reqId, p, f -> host.onSnapshots(reqId, p, f) },
        )
        onBridgeCreatedForTest?.invoke(instance)
        instance
    }

    val initialUrl = remember {
        "file:///android_asset/pet_web/index.html?skin=$skin&dark=${if (isDark) 1 else 0}"
    }
    val initialBgArgb = remember { initialStageBgColor(skin, isDark).toArgb() }

    val webView = remember {
        runCatching {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                settings.allowFileToFileAccess()
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.blockNetworkLoads = true
                setBackgroundColor(initialBgArgb)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                attachPetBridge(bridge)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        pageReady = true
                    }

                    override fun onReceivedError(
                        view: WebView,
                        req: WebResourceRequest,
                        err: WebResourceError,
                    ) {
                        if (req.isForMainFrame) host.onError()
                    }

                    override fun onRenderProcessGone(
                        view: WebView,
                        detail: RenderProcessGoneDetail,
                    ): Boolean {
                        host.onError()
                        return true
                    }
                }
            }
        }.getOrNull()
    }

    if (webView == null || webFailed) {
        PetStageFallbackView(pet = pet, mood = mood, modifier = modifier.fillMaxSize())
        return
    }

    SideEffect {
        host.send = jsSink ?: { call -> webView.callJs(PetWebBridge.JS_NAMESPACE, call) }
    }

    LaunchedEffect(webView) {
        onControllerReady(host)
        webView.loadUrl(initialUrl)
    }

    LaunchedEffect(webView) {
        delay(REVEAL_TIMEOUT_MS)
        if (!firstFrameSeen) webFailed = true
    }

    // 锁定首帧装载序：init → setFlags → setCameraLock
    LaunchedEffect(webView, pageReady) {
        if (!pageReady) return@LaunchedEffect
        val initJson = PetWebData.initJson(
            pet = pet, skin = skin, time = timeBucket, dark = isDark, mood = mood,
            napping = isNapping, walking = isWalking, reduceMotion = reduceMotion, lowPower = lowPower,
        )
        lastPushedPetJson = PetWebData.updatePetJson(pet = pet, mood = mood, napping = isNapping, walking = isWalking)
        lastPushedEnvJson = PetWebData.environmentJson(skin, timeBucket, isDark)
        host.send("init(${jsArg(initJson)})")
        host.send("setFlags(${jsArg(PetWebData.flagsJson(reduceMotion, lowPower))})")
        host.send("setCameraLock($cameraLocked)")
        inited = true
    }

    LaunchedEffect(inited, pet.uuid, pet.speciesRaw, pet.growthStageRaw, pet.petMetadataJson, pet.personalityTypeRaw, mood, isNapping, isWalking) {
        if (!inited) return@LaunchedEffect
        val json = PetWebData.updatePetJson(pet = pet, mood = mood, napping = isNapping, walking = isWalking)
        if (json == lastPushedPetJson) return@LaunchedEffect
        lastPushedPetJson = json
        host.send("updatePet(${jsArg(json)})")
    }

    LaunchedEffect(inited, skin, timeBucket, isDark) {
        if (!inited) return@LaunchedEffect
        val json = PetWebData.environmentJson(skin, timeBucket, isDark)
        if (json == lastPushedEnvJson) return@LaunchedEffect
        lastPushedEnvJson = json
        host.send("setEnvironment(${jsArg(json)})")
    }

    LaunchedEffect(inited, reduceMotion, lowPower) {
        if (!inited) return@LaunchedEffect
        host.send("setFlags(${jsArg(PetWebData.flagsJson(reduceMotion, lowPower))})")
    }

    LaunchedEffect(inited, cameraLocked) {
        if (!inited) return@LaunchedEffect
        host.send("setCameraLock($cameraLocked)")
    }

    LaunchedEffect(inited, actionToken) {
        if (!inited) return@LaunchedEffect
        val name = actionName ?: return@LaunchedEffect
        if (actionToken > seenActionToken) {
            seenActionToken = actionToken
            host.send("triggerAction(${jsArg(name)})")
        }
    }

    // 400ms 防抖离屏证件照拍摄（试穿/领养预览传 captureSnapshotsEnabled = false 禁用，防覆盖真实证件照）
    LaunchedEffect(inited, firstFrameSeen, pet.uuid, appearanceHash, captureSnapshotsEnabled) {
        if (!captureSnapshotsEnabled || !inited || !firstFrameSeen) return@LaunchedEffect
        delay(SNAPSHOT_DEBOUNCE_MS)
        val exists = withContext(Dispatchers.IO) {
            PetSnapshotStore.hasSnapshot(context, pet.uuid, appearanceHash)
        }
        if (!exists) {
            val reqId = PetWebData.snapshotRequestId(pet.uuid, appearanceHash)
            host.send("captureSnapshots(${jsArg(reqId)})")
        }
    }

    PetTiltSensorEffect(enabled = inited && firstFrameSeen && !reduceMotion) { gx, gy ->
        if (inited) host.send(PetWebData.formatTiltCall(gx, gy))
    }

    // AndroidView 须先于 DisposableEffect 声明，使退出时先 onPause/pauseTimers 再 onRelease.destroy()（同 PlanetWebSceneView）
    AndroidView(
        factory = { webView },
        modifier = modifier.fillMaxSize(),
        onRelease = {
            webDestroyed = true
            bridge.release()
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        },
    )

    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            if (webDestroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    webView.onResume()
                    webView.resumeTimers()
                    if (inited) {
                        host.send("setFlags(${jsArg(PetWebData.flagsJson(host.reduceMotion, host.lowPower))})")
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    webView.pauseTimers()
                    webView.onPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!webDestroyed) {
                webView.pauseTimers()
                webView.onPause()
            }
        }
    }
}

@Composable
internal fun PetStageFallbackView(
    pet: CharacterPetEntity,
    mood: PetMoodType,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fullSnapshot by produceState<ImageBitmap?>(null, pet.uuid, pet.speciesRaw, pet.growthStageRaw, pet.petMetadataJson) {
        value = PetSnapshotStore.loadFull(context, pet)
    }
    Box(modifier.testTag(PET_STAGE_FALLBACK_TAG), contentAlignment = Alignment.Center) {
        PetMoodBackground(mood = mood, modifier = Modifier.fillMaxSize())
        val snap = fullSnapshot
        if (snap != null) {
            Image(
                bitmap = snap,
                contentDescription = null,
                modifier = Modifier.size(260.dp),
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
            )
        } else {
            PetAnimationView(pet = pet, size = 220.dp)
        }
    }
}

internal fun initialStageBgColor(skin: String, isDark: Boolean): Color = when {
    skin == "liuli" && isDark -> Color(0xFF101628)
    skin == "liuli" -> Color(0xFFE1EBF8)
    isDark -> Color(0xFF191516)
    else -> Color(0xFFEFE1CE)
}

private class PetWebHost : Pet3DStageController {
    var send: (String) -> Unit = {}
    var reduceMotion: Boolean = false
    var lowPower: Boolean = false
    var onFirstFrame: () -> Unit = {}
    var onError: () -> Unit = {}
    var onTapZone: (PetTouchZone) -> Unit = {}
    var onRubPulse: () -> Unit = {}
    var onRubComplete: () -> Unit = {}
    var onSnapshots: (String, String, String) -> Unit = { _, _, _ -> }

    override fun resetCamera() {
        send("resetCamera()")
    }
}

/** 独立具名形参令 Android Lint K2 UAST 解析到具体类型 [PetWebBridge]（绕开 `remember<T>` 泛型回退）。 */
private fun WebView.attachPetBridge(bridge: PetWebBridge) {
    addJavascriptInterface(bridge, PetWebBridge.NAME)
}
