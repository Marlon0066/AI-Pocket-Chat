package com.situ.aichat.ui.pet.web

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.situ.aichat.ui.components.rememberReduceMotion

/**
 * 重力倾斜视差纯数学滤波器（与 SensorManager 解耦，便于 JVM 精度单测）。
 * 归一化至 `[-1, 1]`，低通平滑系数 [ALPHA] 避免抖动，零重力输入稳态收敛至 `(0, 0)`。
 */
internal object PetTiltMath {
    const val ALPHA = 0.18f
    const val GRAVITY_NORM = 9.81f
    const val MIN_EMIT_INTERVAL_NS = 50_000_000L // 20Hz 上限

    fun normalizeAxis(rawAccel: Float): Float =
        if (rawAccel.isFinite()) (rawAccel / GRAVITY_NORM).coerceIn(-1f, 1f) else 0f

    fun lowPass(previous: Float, target: Float, alpha: Float = ALPHA): Float {
        val a = alpha.coerceIn(0f, 1f)
        val prev = if (previous.isFinite()) previous else 0f
        val tgt = if (target.isFinite()) target.coerceIn(-1f, 1f) else 0f
        return (prev + a * (tgt - prev)).coerceIn(-1f, 1f)
    }

    fun stepTilt(
        prevGx: Float,
        prevGy: Float,
        accelX: Float,
        accelY: Float,
        alpha: Float = ALPHA,
    ): Pair<Float, Float> {
        val nextX = lowPass(prevGx, normalizeAxis(-accelX), alpha)
        val nextY = lowPass(prevGy, normalizeAxis(accelY), alpha)
        return nextX to nextY
    }
}

/**
 * 生命周期感知重力传感器桥：优先 `TYPE_GRAVITY`，缺失时回退 `TYPE_ACCELEROMETER`；
 * 无传感器设备（模拟器）或开启系统「减弱动效」时静默输出 `(0f, 0f)` 且零监听注册。
 */
@Composable
internal fun PetTiltSensorEffect(
    enabled: Boolean,
    onTilt: (gx: Float, gy: Float) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val reduceMotion = rememberReduceMotion()
    val latestOnTilt by rememberUpdatedState(onTilt)
    val active = enabled && !reduceMotion

    DisposableEffect(context, lifecycleOwner, active) {
        if (!active) {
            latestOnTilt(0f, 0f)
            return@DisposableEffect onDispose {}
        }
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || sensor == null) {
            latestOnTilt(0f, 0f)
            return@DisposableEffect onDispose {}
        }

        var gx = 0f
        var gy = 0f
        var lastEmitNs = 0L
        var registered = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 2) return
                val now = event.timestamp
                if (lastEmitNs != 0L && now - lastEmitNs < PetTiltMath.MIN_EMIT_INTERVAL_NS) return
                lastEmitNs = now
                val (nx, ny) = PetTiltMath.stepTilt(gx, gy, event.values[0], event.values[1])
                gx = nx
                gy = ny
                latestOnTilt(gx, gy)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun register() {
            if (!registered) {
                registered = runCatching {
                    manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
                }.getOrDefault(false)
            }
        }

        fun unregister() {
            if (registered) {
                runCatching { manager.unregisterListener(listener) }
                registered = false
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> register()
                Lifecycle.Event.ON_PAUSE -> unregister()
                else -> Unit
            }
        }
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) register()
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }
}
