package com.situ.aichat.notification

import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.LocaleList
import io.mockk.spyk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * 性能卷一 · T2-8（E14）：[NotificationChannels.ensureCreated] 应用实例 + 语言双键缓存验证。
 *
 * 验证：
 * ① 同 Application 同语言连续多次调用仅首次执行 11 次系统 `createNotificationChannel`，后续 0 IPC；
 * ② 切换 Configuration locale（zh-CN → en）后立即重建全部 11 个渠道并更新本地化名称；
 * ③ 不同 `applicationContext` 实例互不串台。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class NotificationChannelsCacheTest {

    private lateinit var originalLocale: Locale

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        NotificationChannels.resetCacheForTest()
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
        NotificationChannels.resetCacheForTest()
    }

    private class CountingAppContext(
        base: Context,
        private val notificationManager: NotificationManager,
        private val appIdentity: Context? = null,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = appIdentity ?: this
        override fun getSystemService(name: String): Any? =
            if (name == Context.NOTIFICATION_SERVICE) notificationManager else super.getSystemService(name)
    }

    @Test
    fun `同实例同语言高频调用仅首次建表_切换中英文立即重建更新名称_不同实例互不串台`() {
        val baseApp = RuntimeEnvironment.getApplication()
        val realNm = baseApp.getSystemService(NotificationManager::class.java)
        val nmSpy = spyk(realNm)

        // 1) 同实例同语言（zh-CN）连调 5 次，仅首次建 11 个渠道，后续 0 IPC
        val zhConfig = Configuration(baseApp.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags("zh-CN"))
        }
        val zhBase = baseApp.createConfigurationContext(zhConfig)
        val app1Identity = ContextWrapper(baseApp)
        val zhCtx = CountingAppContext(zhBase, nmSpy, appIdentity = app1Identity)

        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        repeat(5) { NotificationChannels.ensureCreated(zhCtx) }
        verify(exactly = 11) { nmSpy.createNotificationChannel(any()) }
        val zhChannelName = realNm.getNotificationChannel(NotificationChannels.COMPANION)?.name?.toString().orEmpty()
        assertEquals("角色消息", zhChannelName)

        // 2) 切换语言至英文（Configuration + Locale），应立即重建 11 个渠道（总计 22 次）并更新渠道名
        val enConfig = Configuration(baseApp.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags("en"))
        }
        val enBase = baseApp.createConfigurationContext(enConfig)
        val enCtx = CountingAppContext(enBase, nmSpy, appIdentity = app1Identity)

        Locale.setDefault(Locale.ENGLISH)
        NotificationChannels.ensureCreated(enCtx)
        NotificationChannels.ensureCreated(enCtx) // 同英文第二次命中缓存，不再递增
        verify(exactly = 22) { nmSpy.createNotificationChannel(any()) }
        val enChannelName = realNm.getNotificationChannel(NotificationChannels.COMPANION)?.name?.toString().orEmpty()
        assertNotEquals("切换英文后渠道名应更新", zhChannelName, enChannelName)

        // 3) 不同 applicationContext 实例（模拟跨测试独立 Application），即使同语言也独立建表（+11 = 33 次）
        val app2Identity = ContextWrapper(baseApp)
        val otherAppCtx = CountingAppContext(enBase, nmSpy, appIdentity = app2Identity)
        NotificationChannels.ensureCreated(otherAppCtx)
        verify(exactly = 33) { nmSpy.createNotificationChannel(any()) }
    }
}
