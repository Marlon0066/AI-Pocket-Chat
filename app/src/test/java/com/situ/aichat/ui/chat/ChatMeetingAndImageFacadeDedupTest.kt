package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.dao.MeetingAppointmentDao
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.local.entity.ChatVisionMode
import com.situ.aichat.data.local.entity.MeetingAppointmentEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ApiFunctionRouter
import com.situ.aichat.notification.NotificationNavigator
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2-10（卷一 §3.2 #2/#3 / E10）：
 * 1. 同时订阅 `ChatMeetingController.nextCountdownAppointment` 与 `arrivalAppointment` 时，
 *    `meetingAppointmentDao.observeActiveForConversation` 仅调 1 次；
 * 2. 订阅 `ChatImageFacade.visionMode`/`hasVision` 时，仅调 `apiConfigRepo.observeAll()`，0 次调 `observeActive()`。
 */
class ChatMeetingAndImageFacadeDedupTest {

    @Test
    fun meetingController_sharesSingleActiveAppointmentsQueryAcrossCountdownAndArrival() = runBlocking {
        val convUuid = "conv-meet-dedup"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val dao: MeetingAppointmentDao = mockk(relaxed = true)
        val listFlow = MutableStateFlow<List<MeetingAppointmentEntity>>(emptyList())
        every { dao.observeActiveForConversation(convUuid) } returns listFlow
        val nav: NotificationNavigator = mockk(relaxed = true)
        every { nav.pendingMeetupArrival } returns MutableStateFlow(null)

        val controller = ChatMeetingController(
            scope = scope,
            conversationUuid = convUuid,
            conversationRepo = mockk(relaxed = true),
            messageRepo = mockk(relaxed = true),
            meetingProposalCoordinator = mockk(relaxed = true),
            meetingAppointmentDao = dao,
            meetingAppointmentStore = mockk(relaxed = true),
            meetupNotificationService = mockk(relaxed = true),
            notificationNavigator = nav,
            contextLog = mockk(relaxed = true),
            arriveOffline = {},
        )

        val j1 = launch(Dispatchers.Unconfined) { controller.nextCountdownAppointment.collect {} }
        val j2 = launch(Dispatchers.Unconfined) { controller.arrivalAppointment.collect {} }
        try {
            verify(exactly = 1) { dao.observeActiveForConversation(convUuid) }
        } finally {
            j1.cancel()
            j2.cancel()
            scope.cancel()
        }
    }

    @Test
    fun chatImageFacade_derivesActiveFromObserveAllWithoutCallingObserveActive() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val apiConfigRepo: ApiConfigRepository = mockk(relaxed = true)
        val activeVisionConfig = ApiConfigEntity(
            uuid = "cfg-1",
            providerName = "OpenAI",
            apiKeyId = "key-1",
            baseURL = "https://example.com/v1",
            modelName = "gpt-4o",
            isActive = true,
            creationDate = 1L,
            visionModeRaw = "enabled",
        )
        every { apiConfigRepo.observeAll() } returns MutableStateFlow(listOf(activeVisionConfig))
        val router: ApiFunctionRouter = mockk(relaxed = true)
        every { router.assignments } returns MutableStateFlow(emptyMap<ApiFunction, String>())

        val facade = ChatImageFacade(
            scope = scope,
            appContext = mockk(relaxed = true),
            apiConfigRepo = apiConfigRepo,
            functionRouter = router,
        )

        val job = launch(Dispatchers.Unconfined) { facade.hasVision.collect {} }
        try {
            val mode = withTimeout(2_000L) { facade.visionMode.first { it == ChatVisionMode.NATIVE_VISION } }
            assertEquals(ChatVisionMode.NATIVE_VISION, mode)
            assertTrue(facade.hasVision.value)
            verify(exactly = 1) { apiConfigRepo.observeAll() }
            verify(exactly = 0) { apiConfigRepo.observeActive() }
        } finally {
            job.cancel()
            scope.cancel()
        }
    }
}
