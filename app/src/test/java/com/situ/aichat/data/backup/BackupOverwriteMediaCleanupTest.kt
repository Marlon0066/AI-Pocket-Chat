package com.situ.aichat.data.backup

import android.app.Application
import androidx.room.Room
import com.situ.aichat.chat.image.ImageDetailCache
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.repository.ConversationMediaCleaner
import com.situ.aichat.data.repository.MessageRepository
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * T2-6：覆盖导入旧角色（旧 JSON 与新 ZIP 两路）清理磁盘旧聊天图片/缩略图/语音并驱逐 `ImageDetailCache`，
 * 以及单删消息 / 删会话同步驱逐 `ImageDetailCache`（E13, E16）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupOverwriteMediaCleanupTest {

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var cache: ImageDetailCache
    private lateinit var importer: BackupImporter
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        cache = ImageDetailCache()
        val collector = BackupOverwriteMediaCollector(db.conversationDao(), db.messageDao(), cache)
        importer = BackupImporter(
            appContext = app,
            appDatabase = db,
            characterDao = db.characterDao(),
            conversationDao = db.conversationDao(),
            messageDao = db.messageDao(),
            milestoneDao = db.milestoneDao(),
            petDao = db.petDao(),
            currencyDao = db.currencyDao(),
            giftDao = db.giftDao(),
            redPacketDao = db.redPacketDao(),
            meetingAppointmentDao = db.meetingAppointmentDao(),
            redeemCodeUsageDao = db.redeemCodeUsageDao(),
            momentDao = db.momentDao(),
            diaryDao = db.diaryDao(),
            scheduleDao = db.scheduleDao(),
            storyDao = db.storyDao(),
            notificationTemplateDao = db.notificationTemplateDao(),
            customStickerDao = db.customStickerDao(),
            userProfileDao = db.userProfileDao(),
            worldBookDao = db.worldBookDao(),
            worldDao = db.worldDao(),
            worldSocialDao = db.worldSocialDao(),
            worldNativeDao = db.worldNativeDao(),
            worldMemoryDao = db.worldMemoryDao(),
            worldUserResidentDao = db.worldUserResidentDao(),
            offlineMeetingMemoryDao = db.offlineMeetingMemoryDao(),
            promiseDao = db.promiseDao(),
            userStoryTemplateDao = db.userStoryTemplateDao(),
            ourDayDao = db.ourDayDao(),
            settingsRepo = mockk(relaxed = true),
            mediaRestorer = BackupMediaRestorer(app),
            archetypeCalibrator = mockk(relaxed = true),
            overwriteMediaCollector = collector,
        )
    }

    @After
    fun tearDown() {
        db.close()
        cache.clear()
    }

    private suspend fun seedExistingCharacterWithMedia(charUuid: String, convUuid: String, msgUuid: String): Triple<File, File, File> {
        val imgDir = File(app.filesDir, "content_images").apply { mkdirs() }
        val audioDir = File(app.filesDir, "tts_audio").apply { mkdirs() }
        val img = File(imgDir, "$msgUuid.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val thumb = File(imgDir, "${msgUuid}_thumb.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val audio = File(audioDir, "$msgUuid.wav").apply { writeBytes(byteArrayOf(7, 8, 9)) }

        db.characterDao().upsert(CharacterEntity(uuid = charUuid, name = "旧角色", creationDate = 1L))
        db.conversationDao().upsert(ConversationEntity(uuid = convUuid, title = "旧聊", characterUuid = charUuid, creationDate = 1L))
        db.messageDao().upsert(
            MessageEntity(
                messageUUID = msgUuid,
                conversationUuid = convUuid,
                roleRaw = "user",
                content = "[图片]",
                timestamp = 1L,
                imageRelativePath = img.absolutePath,
                imageThumbnailRelativePath = thumb.absolutePath,
                audioRelativePath = audio.absolutePath,
            ),
        )
        cache.putSuccess(msgUuid, "旧照片的详细描述")
        return Triple(img, thumb, audio)
    }

    private fun overwritePackage(charUuid: String, version: Int = 1): BackupPackage = BackupPackage(
        manifest = BackupManifest(version = version),
        characters = listOf(
            CharacterBackupData(
                character = CharacterExport(
                    uuid = charUuid,
                    name = "新角色",
                    creationDate = 2L,
                ),
                conversations = emptyList(),
            ),
        ),
    )

    @Test
    fun `旧JSON覆盖导入角色后清理旧聊天磁盘媒体与ImageDetailCache`() = runBlocking {
        val (img, thumb, audio) = seedExistingCharacterWithMedia("char-1", "conv-1", "msg-1")
        assertTrue(img.exists() && thumb.exists() && audio.exists())
        assertNotNull(cache.get("msg-1"))

        val result = importer.import(json.encodeToString(overwritePackage("char-1")))
        assertTrue(result is ImportResult.Success)
        assertFalse("原图应被回收", img.exists())
        assertFalse("缩略图应被回收", thumb.exists())
        assertFalse("语音应被回收", audio.exists())
        assertNull("ImageDetailCache 应同步驱逐", cache.get("msg-1"))
    }

    @Test
    fun `ZIP覆盖导入角色后清理旧聊天磁盘媒体与ImageDetailCache`() = runBlocking {
        val (img, thumb, audio) = seedExistingCharacterWithMedia("char-2", "conv-2", "msg-2")
        val bos = java.io.ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.putNextEntry(ZipEntry(BackupArchive.MANIFEST_ENTRY))
            zos.write(json.encodeToString(overwritePackage("char-2", version = 2)).toByteArray())
            zos.closeEntry()
        }
        val result = importer.importArchive(
            source = BackupByteSource.fromBytes(bos.toByteArray()),
            strategies = mapOf("char-2" to ImportStrategy.OVERWRITE),
        )
        assertTrue(result is ImportResult.Success)
        assertFalse("ZIP 覆盖后原图应被回收", img.exists())
        assertFalse("ZIP 覆盖后缩略图应被回收", thumb.exists())
        assertFalse("ZIP 覆盖后语音应被回收", audio.exists())
        assertNull("ZIP 覆盖后缓存应同步驱逐", cache.get("msg-2"))
    }

    @Test
    fun `单删消息与删会话均同步驱逐ImageDetailCache`() = runBlocking {
        val (img1, _, _) = seedExistingCharacterWithMedia("char-3", "conv-3", "msg-single")
        val msgRepo = MessageRepository(db.messageDao(), cache)
        msgRepo.deleteByUuid("msg-single")
        assertFalse(img1.exists())
        assertNull(cache.get("msg-single"))

        val (img2, _, _) = seedExistingCharacterWithMedia("char-4", "conv-4", "msg-conv")
        val cleaner = ConversationMediaCleaner(db.messageDao(), cache)
        cleaner.cleanup("conv-4")
        assertFalse(img2.exists())
        assertNull(cache.get("msg-conv"))
    }
}
