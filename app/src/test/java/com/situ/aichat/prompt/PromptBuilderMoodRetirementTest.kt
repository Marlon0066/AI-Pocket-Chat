package com.situ.aichat.prompt

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * T1-2（卷一 §7 · E1）：在线聊天 `[mood:]` 情绪标注提示词彻底退役测试。
 *
 * 断言从图纸规格独立反推：
 * 1. 默认配置下，在线聊天与语音通话装配结果均不含 `【情绪表达】` 与 `[mood:`；
 * 2. 老用户持久化 `promptModulesJSON` 显式保留 `MOOD_EXPRESSION`（`isEnabled = true`、`enabledScenes = {ONLINE_CHAT}`，
 *    甚至含自定义 content）时，运行时 `PromptBuilder.buildMessages` 仍 100% 跳过该模块，绝不注入；
 * 3. 自定义模块内引用受保护旧宏 `PromptMacros.MOOD_FORMAT`（`{{情绪标注格式}}`）时，宏解析为空串且不泄漏 `[mood:`，
 *    周边自定义正文完好保留。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class PromptBuilderMoodRetirementTest {

    private val fixedNow = Instant.ofEpochMilli(1_750_000_000_000)
    private fun strings() = PromptStrings(RuntimeEnvironment.getApplication())
    private fun character() = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)
    private fun history() = listOf(
        MessageEntity(
            messageUUID = "u1",
            conversationUuid = "conv1",
            roleRaw = "user",
            content = "今天怎么样呀",
            timestamp = fixedNow.toEpochMilli() - 60_000L,
        ),
    )

    private fun buildAllText(appSettings: AppSettings, scene: PromptScene = PromptScene.ONLINE_CHAT): String =
        PromptBuilder.buildMessages(
            character = character(),
            sortedMessages = history(),
            userProfile = null,
            appSettings = appSettings,
            strings = strings(),
            now = fixedNow,
            scene = scene,
        ).joinToString("\n") { it.content.orEmpty() }

    @Test
    fun `E1_持久化JSON启用MOOD_EXPRESSION并限定ONLINE_CHAT_运行时仍永不注入`() {
        val persistedModules = PromptModuleService.defaultModules().map { module ->
            if (module.systemModuleType == SystemModuleType.MOOD_EXPRESSION) {
                module.copy(
                    isEnabled = true,
                    enabledScenes = setOf(PromptScene.ONLINE_CHAT),
                    content = "老用户残留的自定义情绪指令 [mood:😊|green|开心]",
                )
            } else {
                module
            }
        }
        val json = PromptModuleService.encodeModules(persistedModules)
        val all = buildAllText(AppSettings(promptModulesJSON = json), PromptScene.ONLINE_CHAT)

        assertFalse("不得注入【情绪表达】标题：$all", all.contains("【情绪表达】"))
        assertFalse("不得注入 [mood: 格式指令：$all", all.contains("[mood:"))
        assertFalse("不得注入老用户残留的 MOOD_EXPRESSION 自定义正文：$all", all.contains("老用户残留的自定义情绪指令"))
        // 正向核验：其他在线规则模块照常注入（防整组被误删导致假绿）
        assertTrue("【聊天格式】应照常注入", all.contains("【聊天格式】"))
        assertTrue("【回复风格】应照常注入", all.contains("【回复风格】"))
    }

    @Test
    fun `E1_默认配置_在线与语音通话均不含情绪表达与mood指令`() {
        for (scene in listOf(PromptScene.ONLINE_CHAT, PromptScene.VOICE_CALL)) {
            val all = buildAllText(AppSettings(), scene)
            assertFalse("$scene 不得含【情绪表达】", all.contains("【情绪表达】"))
            assertFalse("$scene 不得含 [mood:", all.contains("[mood:"))
        }
    }

    @Test
    fun `E1_自定义模块引用MOOD_FORMAT宏_解析为空串且保留周边文案`() {
        val custom = PromptModule(
            id = "CUSTOM-MOOD-MACRO-TEST",
            name = "自定义规则",
            content = "前段标记A|${PromptMacros.MOOD_FORMAT}|后段标记B",
            sortOrder = 999,
            isEnabled = true,
            isSystemGenerated = false,
            systemModuleType = null,
            position = PromptModulePosition.SUFFIX,
            enabledScenes = setOf(PromptScene.ONLINE_CHAT),
        )
        val json = PromptModuleService.encodeModules(PromptModuleService.defaultModules() + custom)
        val all = buildAllText(AppSettings(promptModulesJSON = json), PromptScene.ONLINE_CHAT)

        assertTrue("MOOD_FORMAT 宏必须解析为空串使两侧紧贴：$all", all.contains("前段标记A||后段标记B"))
        assertFalse("不得原样残留未替换宏名", all.contains(PromptMacros.MOOD_FORMAT))
        assertFalse("不得吐出 [mood: 格式文本", all.contains("[mood:"))
        assertFalse("不得吐出【情绪表达】", all.contains("【情绪表达】"))
    }
}
