package com.situ.aichat.data.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Android 17+（API 37）`ACCESS_LOCAL_NETWORK` 运行时权限状态查询单源助手。
 *
 * 仅做只读查询，绝不主动弹系统窗或持有 Activity 引用。
 * 在 Android 16 及以下设备上恒返回已授权，确保公网用户与旧系统零感知。
 */
object LocalNetworkPermission {
    // 编译期字符串常量内联，实际运行时检查与申请均严格由 isRequiredOnDevice (SDK_INT >= 37) 守卫。
    @SuppressLint("InlinedApi")
    const val PERMISSION: String = Manifest.permission.ACCESS_LOCAL_NETWORK
    const val MIN_SDK: Int = Build.VERSION_CODES.CINNAMON_BUN // 37

    fun isRequiredOnDevice(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= MIN_SDK

    fun isGranted(context: Context, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        if (!isRequiredOnDevice(sdkInt)) return true
        return ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED
    }

    fun needsRequestForUrl(
        context: Context,
        rawUrl: String,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean = isRequiredOnDevice(sdkInt) &&
        LocalNetworkPolicy.requiresLocalNetworkPermission(rawUrl) &&
        !isGranted(context, sdkInt)
}
